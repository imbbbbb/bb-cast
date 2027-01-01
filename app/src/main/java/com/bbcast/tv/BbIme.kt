package com.bbcast.tv

import android.content.Context
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputMethod
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import java.util.concurrent.Executors

/**
 * BB Cast 输入法：电视键盘（Keyboard）+ 手机远程输入 + 通道 B（sendKeyEvent）。
 * 输入框的状态（有没有、是不是密码框、回车键是什么、里面的文字）随 TvState.input 推给网页。
 */
class BbIme : InputMethodService() {
    // 小屏触屏设备上键盘等比缩小（Ui.fit）
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(Ui.fit(base))

    /**
     * session：每次输入框开始或结束时加一。网页看到它变了就清空自己的输入框——
     * 手机上还没“发送”的字在电视上是未确认文字，输入框结束时系统会把它确认下来；
     * 网页不清空的话，下次再同步就会重复一遍。
     */
    data class Input(val active: Boolean, val password: Boolean, val action: Msg, val text: String, val session: Int)

    @Volatile var input = Input(false, false, NO_ACTION, "", 0)
        private set

    private lateinit var keyboard: Keyboard
    private val main = Handler(Looper.getMainLooper())
    /** 推送状态要读系统设置等，放到后台线程，不卡键盘 */
    private val pusher = Executors.newSingleThreadExecutor()
    /** 电视输入框里有手机同步过来的未确认文字 */
    private var phoneComposing = false
    /** OK 键长按（长按退格 = 清空）时，松开不再算一次单击 */
    private var longPressed = false
    /** 由按确定键兜底拉起键盘时，吞掉紧随其后的同一次 OK 松手事件，防止误输入默认选中的字母 */
    private var swallowNextCenterUp = false

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    // super.onDestroy 会触发 onFinishInput，往 pusher 里提交“输入框结束”的推送，所以要先调它、再关 pusher。
    // 原来顺序反了：键盘开着时切换输入法或升级 BB Cast，提交到已关闭的线程池，整个进程崩溃（索尼真机诊断里的崩溃记录，模拟器可稳定复现）
    override fun onDestroy() {
        super.onDestroy()
        instance = null
        pusher.shutdown()
    }

    // 横屏时系统默认把输入框放大成全屏编辑，挡住应用界面；设计稿是键盘浮在应用下方
    override fun onEvaluateFullscreenMode() = false

    // 默认“按确定后弹出”：拦截方向键路过输入框时的隐式请求，仅放行显式 SHOW_EXPLICIT（或由 onKeyDown OK 键兜底调出）
    override fun onShowInputRequested(flags: Int, configChange: Boolean): Boolean {
        if (!shouldShowInputView(flags, explicitShowOnly(this))) return false
        return super.onShowInputRequested(flags, configChange)
    }

    override fun onCreateInputView(): View {
        keyboard = Keyboard(this) { onKey(it) }
        return FrameLayout(this).apply {
            addView(keyboard, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
                setMargins(Ui.dp(context, 48f), 0, Ui.dp(context, 48f), Ui.dp(context, 20f))
            })
        }
    }

    override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
        if (attribute.inputType == InputType.TYPE_NULL) return
        val password = when (attribute.inputType and EditorInfo.TYPE_MASK_VARIATION) {
            EditorInfo.TYPE_TEXT_VARIATION_PASSWORD,
            EditorInfo.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            EditorInfo.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD -> true
            else -> attribute.inputType and EditorInfo.TYPE_MASK_CLASS == EditorInfo.TYPE_CLASS_NUMBER &&
                attribute.inputType and EditorInfo.TYPE_MASK_VARIATION == EditorInfo.TYPE_NUMBER_VARIATION_PASSWORD
        }
        phoneComposing = false
        // 输入框内容不写日志（含密码框保护）
        Diag.log("输入框获得焦点：${attribute.packageName} inputType=0x${attribute.inputType.toString(16)}${if (password) "，密码框" else ""}")
        update(Input(true, password, enterLabel(attribute), "", input.session + 1))
        refreshText()
    }

    override fun onFinishInput() {
        if (input.active) update(Input(false, false, NO_ACTION, "", input.session + 1))
        phoneComposing = false
        // 输入框关了，没选完的拼音不再上屏
        if (Pinyin.spelling.isNotEmpty()) {
            Pinyin.reset()
            showCandidates()
        }
    }

    private fun englishOnly(info: EditorInfo): Boolean {
        if (info.inputType and EditorInfo.TYPE_MASK_CLASS != EditorInfo.TYPE_CLASS_TEXT) return true
        return when (info.inputType and EditorInfo.TYPE_MASK_VARIATION) {
            EditorInfo.TYPE_TEXT_VARIATION_PASSWORD, EditorInfo.TYPE_TEXT_VARIATION_WEB_PASSWORD, EditorInfo.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            EditorInfo.TYPE_TEXT_VARIATION_URI, EditorInfo.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, EditorInfo.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS -> true
            else -> false
        }
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        val lang = Lang.app(this)
        if (lang != lastLang) {
            val first = lastLang.isEmpty()
            lastLang = lang
            // 简体中文界面默认拼音，其他语言默认英文
            chinesePreferred = lang == "zh-CN"
            if (!first) setInputView(onCreateInputView())
        }
        keyboard.enterLabel = enterLabel(info).text(this)
        keyboard.reset()
        Pinyin.reset()
        pages = mutableListOf(0)
        // 密码、网址、邮箱、数字这类输入框直接用英文；普通文字框沿用用户上次选的中 / 英
        keyboard.chinese = chinesePreferred && !englishOnly(info)
        showCandidates()
        // 强杀后由系统仅拉起输入法时，先在进程内按需恢复 6688（不调 startForeground 避开定制 ROM 拦截），再展示真实状态或二维码
        ensureServerAndRefreshQr(force = false)
    }

    /** 检查 6688 网页引擎并在未运行时按需进程内恢复；未运行/无网络时不画死二维码，展示原因与重试按钮 */
    private fun ensureServerAndRefreshQr(force: Boolean) {
        if (!force && ServerService.running) {
            refreshQrPanel()
            return
        }
        keyboard.setQrStarting()
        if (pusher.isShutdown) return
        pusher.execute {
            ServerService.ensureRunning(this, tryForeground = false)
            if (ServerService.running) Clients.broadcast()
            main.post { if (isInputViewShown) refreshQrPanel() }
        }
    }

    private fun refreshQrPanel() {
        val ip = Net.ip()
        when {
            ip.isEmpty() -> keyboard.setQrError(getString(R.string.kb_server_no_net))
            ServerService.running -> keyboard.setQr("http://$ip:${Net.port}/?k=${Auth.pairingKey()}&p=input")
            else -> {
                val err = ServerService.startError.orEmpty()
                val portBusy = err.contains("Address already in use") || err.contains("BindException")
                keyboard.setQrError(getString(if (portBusy) R.string.kb_server_port_busy else R.string.kb_server_failed))
            }
        }
    }

    /** 回车键的文字跟着输入框类型变；应用自己指定的文字原样用 */
    private fun enterLabel(info: EditorInfo): Msg {
        info.actionLabel?.let { return Msg(R.string.raw, it.toString()) }
        if (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return Msg(R.string.enter_newline)
        return Msg(when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_SEARCH -> R.string.enter_search
            EditorInfo.IME_ACTION_GO -> R.string.enter_go
            EditorInfo.IME_ACTION_NEXT -> R.string.enter_next
            EditorInfo.IME_ACTION_SEND -> R.string.enter_send
            EditorInfo.IME_ACTION_PREVIOUS -> R.string.enter_previous
            else -> if (info.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0) R.string.enter_newline else R.string.enter_done
        })
    }

    // 输入框内容有变化（电视键盘、手机、应用自己改的都算）时，把最新文字推给网页
    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        refreshText()
    }

    /** 读输入框全文，200 ms 内的多次变化合并成一次 */
    private fun refreshText() {
        main.removeCallbacks(readText)
        main.postDelayed(readText, 200)
    }

    private val readText = Runnable {
        if (!input.active || input.password) return@Runnable
        val text = currentInputConnection?.getExtractedText(ExtractedTextRequest(), 0)?.text?.toString() ?: ""
        if (text != input.text) update(input.copy(text = text))
    }

    private fun update(new: Input) {
        input = new
        pusher.execute { Clients.broadcast() }
    }

    // ---------- 电视键盘 ----------

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!isInputViewShown) {
            // “按确定后弹出”模式下，若焦点在输入框内且键盘未显示，按 OK 键兜底显式调出键盘
            // （兼容少数老旧/侧载应用点击输入框只传 SHOW_IMPLICIT 而不传 SHOW_EXPLICIT 的情况）
            if (explicitShowOnly(this) && input.active &&
                (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) &&
                event.repeatCount == 0
            ) {
                swallowNextCenterUp = true
                // requestShowSelf(0) 表示非 SHOW_IMPLICIT 的显式请求，系统会以 InputMethod.SHOW_EXPLICIT 回调 onShowInputRequested
                requestShowSelf(0)
                return true
            }
            return super.onKeyDown(keyCode, event)
        }
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> keyboard.move(0, -1)
            KeyEvent.KEYCODE_DPAD_DOWN -> keyboard.move(0, 1)
            KeyEvent.KEYCODE_DPAD_LEFT -> keyboard.move(-1, 0)
            KeyEvent.KEYCODE_DPAD_RIGHT -> keyboard.move(1, 0)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (event.repeatCount == 0) {
                    longPressed = false
                    event.startTracking()
                }
            }
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    override fun onKeyLongPress(keyCode: Int, event: KeyEvent): Boolean {
        // 长按退格 = 清空（设计稿：“清空”移到长按退格）
        if (isInputViewShown && keyboard.selected() == Keyboard.Key.Delete) {
            longPressed = true
            onKey(Keyboard.Key.Clear)
            return true
        }
        return super.onKeyLongPress(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            if (swallowNextCenterUp) {
                swallowNextCenterUp = false
                return true
            }
            if (isInputViewShown) {
                if (!longPressed && !event.isCanceled) keyboard.press()
                return true
            }
        }
        if (isInputViewShown && keyCode in DPAD) return true
        return super.onKeyUp(keyCode, event)
    }

    private fun onKey(key: Keyboard.Key) {
        if (key == Keyboard.Key.RetryServer) {
            ensureServerAndRefreshQr(force = true)
            return
        }
        val ic = currentInputConnection ?: return
        val composing = Pinyin.spelling.isNotEmpty()
        when (key) {
            is Keyboard.Key.Text -> {
                val c = key.text.single()
                // 中文状态下小写字母进拼音；拼音中间可以加 ' 分隔（如 xi'an）。大写字母、数字、符号直接上屏
                if (keyboard.chinese && !keyboard.caps && (c in 'a'..'z' || (c == '\'' && composing))) {
                    takeOverFromPhone()
                    Pinyin.type(this, c)
                    pages = mutableListOf(0)
                    showCandidates()
                } else {
                    if (composing) commitBest()
                    takeOverFromPhone()
                    ic.commitText(key.text, 1)
                }
            }
            is Keyboard.Key.Candidate -> {
                Pinyin.pick(pages.last() + key.index)?.let { commit(it) }
                pages = mutableListOf(0)
                showCandidates()
            }
            Keyboard.Key.PrevPage -> { pages.removeAt(pages.size - 1); showCandidates() }
            Keyboard.Key.NextPage -> { pages.add(pages.last() + pageSize); showCandidates() }
            // 中 / 英切换：正在输入的拼音按字母上屏，不丢
            Keyboard.Key.Lang -> {
                if (composing) commitLetters()
                if (!input.password) {
                    keyboard.chinese = !keyboard.chinese
                    chinesePreferred = keyboard.chinese
                }
            }
            // 空格：有拼音时上屏第一个候选（整句），否则输入空格
            Keyboard.Key.Space -> if (composing) commitBest() else {
                takeOverFromPhone()
                ic.commitText(" ", 1)
            }
            // 退格：有拼音时撤销上次选词或删一个字母，否则删输入框里的字
            Keyboard.Key.Delete -> if (composing) {
                Pinyin.backspace()
                showCandidates()
            } else {
                takeOverFromPhone()
                sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            }
            Keyboard.Key.Clear -> if (input.active) clearAll()
            // 回车：有拼音时按字母上屏（想打英文时常用），否则执行输入框动作
            Keyboard.Key.Enter -> if (composing) commitLetters() else {
                takeOverFromPhone()
                enter()
            }
            // 地球键：切回系统键盘（比如要用语音输入）
            Keyboard.Key.Globe -> if (!switchToPreviousInputMethod()) getSystemService(InputMethodManager::class.java).showInputMethodPicker()
            // Shift / Symbols / RetryServer 已提前处理，不会走到这里
            Keyboard.Key.Shift, Keyboard.Key.Symbols, Keyboard.Key.RetryServer -> {}
        }
    }

    // ---------- 拼音 ----------

    /** 已翻过的每一页的起始位置（每页个数按宽度算，不固定，往回翻要记住） */
    private var pages = mutableListOf(0)
    private var pageSize = 0
    private var lastLang = ""
    /** 用户上次选的中 / 英，普通文字框沿用 */
    private var chinesePreferred = true

    private fun showCandidates() {
        val display = if (Pinyin.spelling.isEmpty()) "" else Pinyin.display()
        val more = Pinyin.candidates(pages.last(), 20)
        pageSize = keyboard.fit(display, more)
        keyboard.setCandidates(display, more.take(pageSize), prev = pages.size > 1, next = pages.last() + pageSize < Pinyin.total)
    }

    private fun commit(text: String) {
        takeOverFromPhone()
        currentInputConnection?.commitText(text, 1)
    }

    /** 第一个候选是整句，选它就全部选定 */
    private fun commitBest() {
        var result = Pinyin.pick(0)
        while (result == null) result = Pinyin.pick(0)
        commit(result)
        pages = mutableListOf(0)
        showCandidates()
    }

    /** 已选定的汉字 + 剩下的拼音字母，原样上屏 */
    private fun commitLetters() {
        commit(Pinyin.display().replace("'", ""))
        Pinyin.reset()
        pages = mutableListOf(0)
        showCandidates()
    }

    /**
     * 电视键盘要打字时，手机同步过来的未确认文字先确认下来，并让网页清空自己的输入框；
     * 否则电视上打的字会替换掉那段文字，或者手机下次同步时重复
     */
    private fun takeOverFromPhone() {
        if (!phoneComposing) return
        currentInputConnection?.finishComposingText()
        phoneComposing = false
        update(input.copy(session = input.session + 1))
    }

    /** 清空整个输入框：电视键盘长按退格、手机“清空”均清除电视输入框全文与候选拼音 */
    fun clearAll(): Msg {
        if (!input.active) throw KeyFailed(Msg(R.string.no_input_field))
        if (Pinyin.spelling.isNotEmpty()) {
            Pinyin.reset()
            showCandidates()
        }
        val ic = currentInputConnection ?: throw KeyFailed(Msg(R.string.no_input_field))
        takeOverFromPhone()
        val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)?.text
        if (extracted != null) {
            ic.setSelection(0, extracted.length)
            ic.commitText("", 1)
        } else {
            ic.finishComposingText()
            ic.deleteSurroundingText(10_000, 10_000)
        }
        return Msg(R.string.cleared)
    }

    /** 回车：输入框指定了动作（搜索、下一步……）就执行动作，否则发回车键 */
    private fun enter(): Msg {
        val info = currentInputEditorInfo
        val action = info.imeOptions and EditorInfo.IME_MASK_ACTION
        return if (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION == 0 && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            currentInputConnection.performEditorAction(action)
            Msg(R.string.enter_action_done)
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
            Msg(R.string.enter_sent)
        }
    }

    // ---------- 手机远程 ----------

    /** 通道 B；手机输入面板的“回车”也走这里，和电视键盘的回车键一样执行输入框动作 */
    fun sendKey(code: Int): Msg {
        val ic = currentInputConnection ?: throw KeyFailed(Msg(R.string.key_no_input_connection))
        if (code == KeyEvent.KEYCODE_ENTER && input.active) {
            phoneComposing = false
            return enter()
        }
        val t = SystemClock.uptimeMillis()
        val down = ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
        val up = ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0))
        if (!down || !up) throw KeyFailed(Msg(R.string.key_send_failed))
        return Msg(R.string.key_sent_to, currentInputEditorInfo?.packageName ?: "?")
    }

    /** 远程文字：composing 为 true 时只显示不上屏。没有输入框时抛 KeyFailed */
    fun text(value: String, composing: Boolean): Msg {
        // 没有输入框获得焦点时，系统仍给输入法一个 inputType 为 0 的连接，文字写进去不会出现在任何地方（模拟器实测）
        if (!input.active) throw KeyFailed(Msg(R.string.no_input_field))
        val ic = currentInputConnection ?: throw KeyFailed(Msg(R.string.no_input_field))
        if (composing) ic.setComposingText(value, 1) else ic.commitText(value, 1)
        phoneComposing = composing && value.isNotEmpty()
        return Msg(if (composing) R.string.text_shown_to else R.string.text_committed_to, currentInputEditorInfo?.packageName ?: "?")
    }

    companion object {
        @Volatile var instance: BbIme? = null
        private const val PREF_EXPLICIT_ONLY = "imeExplicitOnly"
        private val NO_ACTION = Msg(R.string.raw, "")
        private val DPAD = setOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)

        /** 默认按确定后弹出键盘，防止方向键路过输入框时自动弹窗打断导航 */
        fun explicitShowOnly(ctx: Context): Boolean =
            ctx.getSharedPreferences("bbcast", Context.MODE_PRIVATE).getBoolean(PREF_EXPLICIT_ONLY, true)

        fun setExplicitShowOnly(ctx: Context, explicitOnly: Boolean) =
            ctx.getSharedPreferences("bbcast", Context.MODE_PRIVATE).edit().putBoolean(PREF_EXPLICIT_ONLY, explicitOnly).apply()

        fun shouldShowInputView(flags: Int, explicitOnly: Boolean): Boolean =
            !explicitOnly || (flags and InputMethod.SHOW_EXPLICIT) != 0
    }
}
