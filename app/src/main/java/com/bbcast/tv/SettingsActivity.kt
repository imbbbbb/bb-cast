package com.bbcast.tv

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.DialogInterface
import android.graphics.Color
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.format.DateUtils
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 设置页（设计稿“设置”）：左侧导航，右侧是当前页。
 * 遥控方式、已授权设备、IP 控制（仅索尼：开启步骤 + 密钥）、输入法（当前值 + 去切换），以及自检、重新引导两个入口。
 */
class SettingsActivity : Activity() {
    // 小屏触屏设备上整页等比缩小（Ui.fit）
    override fun attachBaseContext(base: Context) = super.attachBaseContext(Ui.fit(base))

    enum class Page { REMOTE, DEVICES, IRCC, IME, ABOUT }

    private lateinit var devices: LinearLayout
    private lateinit var nav: LinearLayout
    private lateinit var pane: LinearLayout
    private lateinit var devicesPane: View
    private var page = Page.REMOTE
    private var shown = ""

    // 状态变了只刷新这些控件，不重建整页（否则正在输入的密钥框会丢焦点）
    private var remotePane: RemotePane? = null
    private var imeStep: Setup.StepView? = null
    private var irccStatus: TextView? = null
    /** 关于页的在线升级：版本号旁内联状态、可选更新说明、右侧单按钮操作，每秒刷新 */
    private var aboutVersion: TextView? = null
    private var updateNotes: TextView? = null
    private var updateAction: TextView? = null
    private var manualCheckPending = false

    private val refresh = object : Runnable {
        override fun run() {
            render()
            devices.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        devices = findViewById(R.id.devices)
        nav = findViewById(R.id.nav)
        pane = findViewById(R.id.pane)
        devicesPane = findViewById(R.id.devicesPane)
        devices.setBackgroundResource(R.drawable.bg_group)

        val regenerate = findViewById<View>(R.id.regenerate)
        regenerate.setBackgroundResource(R.drawable.bg_group)
        regenerate.setOnClickListener { confirmRegenerate() }
        Ui.scaleOnFocus(regenerate)
        show(intent.getStringExtra("page")?.let { Page.valueOf(it) } ?: Page.REMOTE)
    }

    override fun onResume() {
        super.onResume()
        refresh.run()
    }

    override fun onPause() {
        devices.removeCallbacks(refresh)
        super.onPause()
    }

    private fun show(p: Page) {
        page = p
        shown = ""
        devicesPane.visibility = if (p == Page.DEVICES) View.VISIBLE else View.GONE
        pane.visibility = if (p == Page.DEVICES) View.GONE else View.VISIBLE
        pane.removeAllViews()
        remotePane = null
        imeStep = null
        irccStatus = null
        aboutVersion = null
        updateNotes = null
        updateAction = null
        when (p) {
            Page.REMOTE -> {
                title(getString(R.string.stat_remote_mode), getString(R.string.set_remote_sub))
                remotePane = RemotePane(this, pane) { show(Page.IRCC) }
            }
            Page.IRCC -> buildIrcc()
            Page.IME -> buildIme()
            Page.DEVICES -> {}
            Page.ABOUT -> buildAbout()
        }
        render()
    }

    private fun title(text: String, sub: String) {
        pane.addView(Ui.text(this, text, 19f, 0xFFF5F5F7.toInt(), bold = true))
        if (sub.isNotEmpty()) pane.addView(Ui.text(this, sub, 11f, 0xFF8E8E93.toInt()), Ui.wrap(this, top = 4f))
    }

    private fun render() {
        remotePane?.render()
        imeStep?.render()
        irccStatus?.let { RemotePane.showStatus(it) }
        if (aboutVersion != null) showUpdate()

        val list = Auth.devices()
        val imeIsOurs = Setup.ime.done(this)
        val availVer = (Update.state as? Update.State.Available)?.latest?.versionName.orEmpty()
        val remote = "${Remote.mode()} ${Remote.connecting} ${Remote.error} $imeIsOurs $availVer"
        // 设备、在线状态、权限、遥控或新版本状态变了才重建导航和设备列表，避免焦点所在的按钮每秒闪一下
        val key = "$page $remote " + list.joinToString { "${it.token}${Clients.online(it.token)}${it.canInstall}" }
        if (key == shown) return
        shown = key
        val focused = currentFocus?.tag

        nav.removeAllViews()
        // IP 控制是遥控方式的子设置，紧跟其后；重新引导和关于放最后
        addNav(Page.REMOTE, R.drawable.ic_remote, Ui.BLUE, getString(R.string.stat_remote_mode), getString(if (Remote.mode() == Remote.Mode.STANDARD) R.string.mode_standard else R.string.set_enhanced))
        if (Remote.sony) addNav(Page.IRCC, R.drawable.ic_key, Ui.ORANGE, getString(R.string.mode_ircc), getString(when {
            Remote.mode() != Remote.Mode.IRCC -> R.string.st_unused
            Remote.connecting -> R.string.st_connecting
            Remote.error != null -> R.string.st_cannot_connect
            else -> R.string.st_connected
        }))
        addNav(Page.IME, R.drawable.ic_kb, Ui.GRAY, getString(R.string.chk_ime), if (imeIsOurs) "BB Cast" else getString(R.string.set_ime_not_ours))
        addNav(Page.DEVICES, R.drawable.ic_phone, Ui.INDIGO, getString(R.string.set_devices), list.size.toString())
        addNav(null, R.drawable.ic_pulse, Ui.GREEN, getString(R.string.set_check), packageManager.getPackageInfo(packageName, 0).versionName!!) {
            startActivity(Intent(this, CheckActivity::class.java))
        }
        addNav(null, R.drawable.ic_help, Ui.TEAL, getString(R.string.set_reguide), "") { startActivity(Intent(this, GuideActivity::class.java)) }
        addNav(Page.ABOUT, R.drawable.ic_info, Ui.GRAY, getString(R.string.set_about), availVer)

        if (page == Page.DEVICES) renderDevices(list)
        // 从左侧导航按右键，先到右边页面的第一个可选控件
        val firstRight = when (page) {
            Page.DEVICES -> devices.findViewWithTag<View?>("remove/${list.firstOrNull()?.token}") ?: findViewById(R.id.regenerate)
            // 用 FOCUSABLES_ALL：触屏设备处在触摸模式时，getFocusables 只返回触摸模式下可获焦的控件，结果为空
            // 关于页没有可选的控件，这时不设，按右键原地不动
            else -> ArrayList<View>().also { pane.addFocusables(it, View.FOCUS_RIGHT, View.FOCUSABLES_ALL) }.firstOrNull()
        }
        if (firstRight != null) {
            if (firstRight.id == View.NO_ID) firstRight.id = View.generateViewId()
            for (i in 0 until nav.childCount) nav.getChildAt(i).nextFocusRightId = firstRight.id
        }

        // 重建后把焦点放回原来的控件；它已不存在（例如刚被移除的设备）时放到当前页的导航项
        // 类型写 View?：被移除的设备找不到对应按钮，返回 null（写成 View 会直接抛空指针，模拟器实测）
        val restore = focused?.let { devices.findViewWithTag<View?>(it) ?: nav.findViewWithTag<View?>(it) }
        if (restore != null) restore.requestFocus() else if (currentFocus == null) nav.findViewWithTag<View>("nav/$page").requestFocus()
    }

    /** 左侧导航项：target 是本页里的某一页；open 打开另一个界面（自检、重新引导） */
    private fun addNav(target: Page?, icon: Int, colors: IntArray, title: String, value: String, open: (() -> Unit)? = null) {
        val current = target != null && target == page
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(context, 8f), Ui.dp(context, 8f), Ui.dp(context, 12f), Ui.dp(context, 8f))
            setBackgroundResource(R.drawable.bg_item)
            isFocusable = true
            tag = "nav/${target ?: title}"
            setOnClickListener { if (open != null) open() else if (target != page) show(target!!) }
        }
        // 当前所在页用左侧 3dp 绿色圆角指示条标出，不再画整行灰框，避免与遥控器焦点框重叠形成双光标
        row.addView(View(this).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = Ui.dp(context, 99f).toFloat()
                setColor(if (current) Ui.DOT_OK else Color.TRANSPARENT)
            }
        }, LinearLayout.LayoutParams(Ui.dp(this, 3f), Ui.dp(this, 18f)).apply { marginEnd = Ui.dp(this@SettingsActivity, 8f) })
        row.addView(ImageView(this).apply {
            setImageResource(icon)
            background = Ui.square(context, colors, 7f)
            setPadding(Ui.dp(context, 5f), Ui.dp(context, 5f), Ui.dp(context, 5f), Ui.dp(context, 5f))
        }, LinearLayout.LayoutParams(Ui.dp(this, 25f), Ui.dp(this, 25f)))
        row.addView(Ui.text(this, title, 13f, if (current) 0xFFF5F5F7.toInt() else 0xFFD1D1D6.toInt(), bold = current, medium = !current),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = Ui.dp(this@SettingsActivity, 11f) })
        row.addView(Ui.text(this, value, 10.5f, 0xFF8E8E93.toInt()))
        Ui.scaleOnFocus(row)
        nav.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            if (nav.childCount > 0) topMargin = Ui.dp(this@SettingsActivity, 4f)
        })
    }

    // ---------- 输入法 ----------

    private fun buildIme() {
        title(getString(R.string.chk_ime), "")
        imeStep = Setup.StepView(this, pane, Setup.ime)

        // 电视键盘弹出方式：与遥控方式页一致，已生效项用左侧绿点标出，不画多余双框
        pane.addView(Ui.text(this, getString(R.string.ime_popup_title), 14f, 0xFFF5F5F7.toInt(), bold = true), Ui.wrap(this, top = 24f))
        val explicitBtn = Ui.button(this, getString(R.string.ime_popup_explicit)) {}.apply {
            compoundDrawablePadding = Ui.dp(context, 7f)
        }
        val autoBtn = Ui.button(this, getString(R.string.ime_popup_auto)) {}.apply {
            compoundDrawablePadding = Ui.dp(context, 7f)
        }
        fun syncPopupMode() {
            val explicit = BbIme.explicitShowOnly(this)
            if (explicit) {
                Ui.setLeading(explicitBtn, Ui.dot(Ui.DOT_OK), 7f)
                autoBtn.setCompoundDrawablesRelative(null, null, null, null)
            } else {
                explicitBtn.setCompoundDrawablesRelative(null, null, null, null)
                Ui.setLeading(autoBtn, Ui.dot(Ui.DOT_OK), 7f)
            }
        }
        explicitBtn.setOnClickListener { BbIme.setExplicitShowOnly(this, true); syncPopupMode() }
        autoBtn.setOnClickListener { BbIme.setExplicitShowOnly(this, false); syncPopupMode() }
        syncPopupMode()
        pane.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            addView(explicitBtn)
            addView(autoBtn, Ui.wrap(this@SettingsActivity, start = 10f))
        }, Ui.wrap(this, top = 11f))
        pane.addView(Ui.text(this, getString(R.string.ime_popup_note), 11f, 0xFF8E8E93.toInt()), Ui.wrap(this, top = 8f))
    }

    // ---------- IP 控制 ----------

    /** 设计稿“打开 IP 控制”：三步卡片，菜单路径按索尼安卓 12 实测；第三步直接填密钥 */
    private fun buildIrcc() {
        title(getString(R.string.ircc_title), getString(R.string.ircc_sub))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false }
        row.addView(step("1", getString(R.string.ircc_step1), getString(R.string.ircc_step1_path)), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        row.addView(step("2", getString(R.string.mode_ircc), getString(R.string.ircc_step2_path)),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { marginStart = Ui.dp(this@SettingsActivity, 13f) })
        val third = step("3", getString(R.string.ircc_step3), getString(R.string.ircc_step3_sub)).apply { clipChildren = false; clipToPadding = false }
        val psk = EditText(this).apply {
            setText(Ircc.psk(context))
            hint = getString(R.string.ircc_psk_hint)
            textSize = 17f
            letterSpacing = 0.2f
            gravity = Gravity.CENTER
            setTextColor(0xFFF5F5F7.toInt())
            setHintTextColor(0xFF636366.toInt())
            setBackgroundResource(R.drawable.bg_input)
            setPadding(Ui.dp(context, 10f), Ui.dp(context, 8f), Ui.dp(context, 10f), Ui.dp(context, 8f))
            // 按密码类输入框处理：BB Cast 键盘自动切英文，远程输入时不记录、不进“最近发送”
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            imeOptions = EditorInfo.IME_ACTION_DONE
            isSingleLine = true
            tag = "psk"
        }
        // 保存密钥并切到“增强 · IP 控制”：在这一页填密钥就是要用 IP 控制
        val save = {
            Ircc.setPsk(this, psk.text.toString().trim())
            Remote.setMode(Remote.Mode.IRCC)
        }
        psk.setOnEditorActionListener { _, action, _ -> if (action == EditorInfo.IME_ACTION_DONE) save(); false }
        third.addView(psk, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(this@SettingsActivity, 10f)
        })
        row.addView(third, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { marginStart = Ui.dp(this@SettingsActivity, 13f) })
        pane.addView(row, Ui.wrap(this, top = 15f))
        irccStatus = RemotePane.statusView(this).also { pane.addView(it, Ui.wrap(this, top = 17f)) }
        pane.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            addView(Ui.button(this@SettingsActivity, getString(R.string.btn_tv_settings)) { startActivity(Intent(Settings.ACTION_SETTINGS)) })
            addView(Ui.button(this@SettingsActivity, getString(R.string.btn_save_connect)) { save() }, Ui.wrap(this@SettingsActivity, start = 10f))
        }, Ui.wrap(this, top = 13f))
    }

    private fun step(number: String, title: String, path: String): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setBackgroundResource(R.drawable.bg_tile)
        setPadding(Ui.dp(context, 13f), Ui.dp(context, 13f), Ui.dp(context, 13f), Ui.dp(context, 15f))
        addView(Ui.text(context, number, 10.5f, 0xFF8E8E93.toInt()))
        addView(Ui.text(context, title, 14f, 0xFFF5F5F7.toInt(), bold = true), Ui.wrap(context, top = 4f))
        addView(Ui.text(context, path, 10.5f, 0xFF8E8E93.toInt()).apply { gravity = Gravity.CENTER }, Ui.wrap(context, top = 6f))
    }

    // ---------- 关于 ----------

    /** 顶部左右对齐（左侧应用/版本与内联状态/机型，右侧唯一智能更新按钮）；下方精简为单个项目主页二维码卡片 */
    private fun buildAbout() {
        title(getString(R.string.set_about), "")

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        info.addView(Ui.text(this, "BB Cast", 24f, 0xFFF5F5F7.toInt(), bold = true))
        aboutVersion = Ui.text(this, "", 12f, 0xFF8E8E93.toInt()).also { info.addView(it, Ui.wrap(this, top = 3f)) }
        info.addView(Ui.text(this, "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} · ${Checks.aboutArchLabel(this)}",
            11.5f, 0xFF8E8E93.toInt()), Ui.wrap(this, top = 4f))
        header.addView(info, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = Ui.dp(this@SettingsActivity, 18f)
        })
        updateAction = Ui.button(this, getString(R.string.update_check)) { onUpdateAction() }
        header.addView(updateAction)
        pane.addView(header, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(this@SettingsActivity, 14f)
        })

        // 有新版本且带更新说明时展示一行简述
        updateNotes = Ui.text(this, "", 11.5f, 0xFFA1A1A6.toInt()).apply { visibility = View.GONE }
        pane.addView(updateNotes, Ui.wrap(this, top = 10f))

        // 精简项目主页卡片：宽度与顶部栏对齐，单二维码 + 极简两行文案
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_tile)
            setPadding(Ui.dp(context, 15f), Ui.dp(context, 15f), Ui.dp(context, 19f), Ui.dp(context, 15f))
        }
        card.addView(ImageView(this).apply {
            setImageBitmap(Ui.qr(SITE_URL, Ui.dp(context, 92f)))
            background = Ui.square(context, intArrayOf(Color.WHITE, Color.WHITE), 10f)
            setPadding(Ui.dp(context, 6f), Ui.dp(context, 6f), Ui.dp(context, 6f), Ui.dp(context, 6f))
        }, LinearLayout.LayoutParams(Ui.dp(this, 104f), Ui.dp(this, 104f)))
        card.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(Ui.text(context, getString(R.string.about_site_title), 15f, 0xFFF5F5F7.toInt(), bold = true))
            addView(Ui.text(context, SITE_URL.removePrefix("https://"), 12.5f, 0xFF2997FF.toInt()), Ui.wrap(context, top = 4f))
            addView(Ui.text(context, getString(R.string.about_site_note), 11f, 0xFF8E8E93.toInt()), Ui.wrap(context, top = 5f))
        }, Ui.wrap(this, start = 17f))
        pane.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(this@SettingsActivity, 20f)
        })

        showUpdate()
    }

    private fun onUpdateAction() {
        when (Update.state) {
            Update.State.Checking, is Update.State.Downloading -> return
            is Update.State.Available -> Update.download(this)
            is Update.State.Failed -> {
                if (!Update.canRetryDownload()) manualCheckPending = true
                Update.retry(this)
            }
            Update.State.Idle, Update.State.UpToDate -> {
                manualCheckPending = true
                Update.check(this, manual = true)
            }
        }
        showUpdate()
    }

    private fun showUpdate() {
        val u = Update.state
        if (manualCheckPending && u !is Update.State.Checking) {
            manualCheckPending = false
            if (u is Update.State.UpToDate) {
                Toast.makeText(this, getString(R.string.update_latest), Toast.LENGTH_SHORT).show()
            }
        }
        val btn = updateAction
        if (btn != null) {
            val label = when (u) {
                Update.State.Checking -> getString(R.string.update_checking_btn)
                is Update.State.Available -> getString(R.string.update_to_ver, u.latest.versionName)
                is Update.State.Downloading -> getString(R.string.update_downloading_btn, u.percent)
                is Update.State.Failed -> getString(if (Update.canRetryDownload()) R.string.update_retry_btn else R.string.update_check)
                Update.State.Idle, Update.State.UpToDate -> getString(R.string.update_check)
            }
            if (btn.text.toString() != label) btn.text = label
            val busy = u is Update.State.Checking || u is Update.State.Downloading
            btn.alpha = if (busy) 0.6f else 1f
        }

        val verView = aboutVersion
        if (verView != null) {
            val base = getString(R.string.about_version, packageManager.getPackageInfo(packageName, 0).versionName)
            val suffix: Pair<String, Int>? = when (u) {
                Update.State.Idle -> null
                Update.State.Checking -> getString(R.string.update_checking) to 0xFF8E8E93.toInt()
                Update.State.UpToDate -> getString(R.string.update_latest) to Ui.DOT_OK
                is Update.State.Available -> getString(R.string.update_available, u.latest.versionName) to Ui.DOT_WARN
                is Update.State.Downloading -> getString(R.string.update_downloading, u.latest.versionName, u.percent) to 0xFF8E8E93.toInt()
                is Update.State.Failed -> getString(R.string.update_failed, u.reason.text(this)) to Ui.DOT_ERROR
            }
            val full = if (suffix == null) base else "$base · ${suffix.first}"
            if (verView.text.toString() != full) {
                if (suffix == null) {
                    verView.text = base
                } else {
                    verView.text = SpannableString(full).apply {
                        setSpan(ForegroundColorSpan(suffix.second), base.length + 3, full.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                }
            }
        }

        val notesView = updateNotes
        if (notesView != null) {
            val note = (u as? Update.State.Available)?.let { Update.notes(this, it.latest) }.orEmpty()
            if (note.isEmpty()) {
                notesView.visibility = View.GONE
            } else {
                notesView.visibility = View.VISIBLE
                if (notesView.text.toString() != note) notesView.text = note
            }
        }
    }

    // ---------- 已授权设备 ----------

    private fun renderDevices(list: List<Auth.Device>) {
        devices.removeAllViews()
        if (list.isEmpty()) {
            devices.addView(Ui.text(this, getString(R.string.dev_none), 12f, 0xFF8E8E93.toInt()).apply {
                setPadding(Ui.dp(context, 11f), Ui.dp(context, 13f), Ui.dp(context, 11f), Ui.dp(context, 13f))
            })
        }
        for (d in list) addDevice(d)
    }

    private fun addDevice(d: Auth.Device) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(Ui.dp(context, 11f), Ui.dp(context, 9f), Ui.dp(context, 11f), Ui.dp(context, 9f))
        }
        val computer = d.name.startsWith("Mac") || d.name.startsWith("Windows")
        row.addView(ImageView(this).apply {
            setImageResource(if (computer) R.drawable.ic_mac else R.drawable.ic_phone)
            background = Ui.square(context, intArrayOf(0xFF3A3A3C.toInt(), 0xFF1C1C1E.toInt()), 8f)
            setPadding(Ui.dp(context, 7f), Ui.dp(context, 7f), Ui.dp(context, 7f), Ui.dp(context, 7f))
        }, LinearLayout.LayoutParams(Ui.dp(this, 31f), Ui.dp(this, 31f)))
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(Ui.text(this, d.name, 13.5f, 0xFFF5F5F7.toInt(), medium = true))
        texts.addView(Ui.text(this, "${getString(if (d.via == "qr") R.string.via_qr else R.string.via_tv)} · ${day(d.added)}", 10.5f, 0xFF8E8E93.toInt()))
        row.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = Ui.dp(this@SettingsActivity, 11f) })
        val online = Clients.online(d.token)
        row.addView(Ui.text(this, getString(if (online) R.string.dev_online else R.string.dev_offline), 10.5f, 0xFF8E8E93.toInt()).apply {
            compoundDrawablePadding = Ui.dp(context, 5f)
            Ui.setLeading(this, Ui.dot(if (online) Ui.DOT_OK else Ui.DOT_IDLE), 7f)
        }, LinearLayout.LayoutParams(Ui.dp(this, 58f), LinearLayout.LayoutParams.WRAP_CONTENT))
        val perm = TextView(this, null, 0, R.style.Btn_Small).apply {
            text = getString(if (d.canInstall) R.string.dev_perm_full else R.string.dev_perm_guest)
            id = View.generateViewId()
            tag = "perm/${d.token}"
            compoundDrawablePadding = Ui.dp(context, 5f)
            if (d.canInstall) Ui.setLeading(this, Ui.dot(Ui.DOT_OK), 6f)
            setOnClickListener { Auth.setCanInstall(d.token, !d.canInstall); render() }
        }
        Ui.scaleOnFocus(perm)
        row.addView(perm, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = Ui.dp(this@SettingsActivity, 8f)
        })
        val remove = TextView(this, null, 0, R.style.Btn_Small_Red).apply {
            text = getString(R.string.btn_remove)
            id = View.generateViewId()
            tag = "remove/${d.token}"
            setOnClickListener { Auth.remove(d.token); render() }
        }
        Ui.scaleOnFocus(remove)
        row.addView(remove)
        devices.addView(row)
    }

    private fun day(time: Long): String = when {
        DateUtils.isToday(time) -> getString(R.string.today)
        DateUtils.isToday(time + DateUtils.DAY_IN_MILLIS) -> getString(R.string.yesterday)
        else -> SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "MMMd"), Locale.getDefault()).format(Date(time))
    }

    /** 危险操作二次确认，默认焦点在“取消”（设计稿注释） */
    private fun confirmRegenerate() {
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(getString(R.string.regen_title))
            .setMessage(getString(R.string.regen_msg))
            .setPositiveButton(getString(R.string.btn_regen)) { _, _ ->
                Auth.regenerate()
                shown = ""
                render()
            }
            .setNegativeButton(getString(R.string.btn_cancel), null)
            .show()
        dialog.getButton(DialogInterface.BUTTON_NEGATIVE).requestFocus()
    }

    companion object {
        const val SITE_URL = "https://imbbbbb.github.io/bb-cast"

        /** 直接打开某一页：主界面状态块、整屏错误、自检页的“去修复”、首次引导 */
        fun page(ctx: Context, page: Page): Intent = Intent(ctx, SettingsActivity::class.java).putExtra("page", page.name)
    }
}
