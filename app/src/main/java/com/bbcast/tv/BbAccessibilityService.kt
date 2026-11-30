package com.bbcast.tv

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.KeyEvent
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.suspendCancellableCoroutine

/** 无障碍服务：通道 A（全局动作）、A2（焦点导航）、浮层、截屏。 */
class BbAccessibilityService : AccessibilityService() {

    /** 最近一次处于前台的窗口所属包名，用来判断安装确认页是否真的弹出来了 */
    @Volatile var foregroundPackage: String = ""

    override fun onServiceConnected() {
        instance = this
        // 记下开启过：之后被系统关掉（强行停止）才自动恢复，刚装好还没开过时不动（见 ServerService.restoreAccessibility）
        getSharedPreferences("bbcast", MODE_PRIVATE).edit().putBoolean("accessibilityEver", true).apply()
        Diag.log("无障碍服务已连接")
    }

    private var activePromptDismiss: (() -> Unit)? = null

    override fun onDestroy() {
        activePromptDismiss?.invoke()
        activePromptDismiss = null
        badge = null
        instance = null
        Diag.log("无障碍服务已断开")
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            foregroundPackage = event.packageName?.toString() ?: ""
        }
    }

    override fun onInterrupt() {}

    /** 通道 A：系统全局动作。方向键和确定需要 Android 13+；待机用锁屏动作（系统让屏幕休眠） */
    fun globalAction(key: Key): String {
        val action = when (key) {
            Key.BACK -> GLOBAL_ACTION_BACK
            Key.HOME -> GLOBAL_ACTION_HOME
            Key.POWER -> GLOBAL_ACTION_LOCK_SCREEN
            else -> {
                if (Build.VERSION.SDK_INT < 33) throw KeyFailed(Msg(R.string.key_needs_a13, key.name))
                when (key) {
                    Key.UP -> GLOBAL_ACTION_DPAD_UP
                    Key.DOWN -> GLOBAL_ACTION_DPAD_DOWN
                    Key.LEFT -> GLOBAL_ACTION_DPAD_LEFT
                    Key.RIGHT -> GLOBAL_ACTION_DPAD_RIGHT
                    Key.OK -> GLOBAL_ACTION_DPAD_CENTER
                    else -> throw KeyFailed(Msg(R.string.key_no_global_action, key.name))
                }
            }
        }
        if (!performGlobalAction(action)) throw KeyFailed(Msg(R.string.key_system_refused))
        return "已执行"
    }

    /** 通道 A2：用无障碍焦点导航模拟方向键，确定键用点击。到了边上没有下一个控件不算失败，与实体遥控器一样 */
    fun focusNavigate(key: Key): String {
        if (key == Key.BACK || key == Key.HOME) return globalAction(key)
        val focused = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: throw KeyFailed(Msg(R.string.key_no_focus, foregroundPackage))
        val before = describe(focused)
        if (key == Key.OK) {
            var node: AccessibilityNodeInfo? = focused
            while (node != null && !node.isClickable) node = node.parent
            if (node == null) throw KeyFailed(Msg(R.string.key_not_clickable, before))
            if (!node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) throw KeyFailed(Msg(R.string.key_click_refused, describe(node)))
            return "已点击 ${describe(node)}"
        }
        val direction = when (key) {
            Key.UP -> View.FOCUS_UP
            Key.DOWN -> View.FOCUS_DOWN
            Key.LEFT -> View.FOCUS_LEFT
            Key.RIGHT -> View.FOCUS_RIGHT
            else -> throw KeyFailed(Msg(R.string.key_focus_unsupported, key.name))
        }
        val next = focused.focusSearch(direction)
        if (next == null || next == focused) return "该方向没有可聚焦控件（当前 $before）"
        val accepted = next.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val after = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (after == null || after == focused) {
            throw KeyFailed(Msg(if (accepted) R.string.key_focus_unchanged_ok else R.string.key_focus_unchanged_refused, describe(next), before))
        }
        return "焦点已移动：$before → ${describe(after)}"
    }

    private fun describe(n: AccessibilityNodeInfo): String {
        val label = n.text ?: n.contentDescription ?: n.viewIdResourceName ?: ""
        return "${n.className?.toString()?.substringAfterLast('.')}「$label」@${n.packageName}"
    }

    /**
     * 确认弹窗（新设备授权 / 接收 APK）：盖在任何应用之上，默认焦点在第一个按钮，
     * 60 秒无人操作或按返回算拒绝（false）；无障碍中途断开返回 null；请求取消时自动移除弹窗。
     */
    suspend fun prompt(icon: Int, iconColors: IntArray, title: String, detail: String, yes: String): Boolean? =
        suspendCancellableCoroutine { cont ->
            val handler = android.os.Handler(mainLooper)
            handler.post {
                if (!cont.isActive) return@post
                val wm = getSystemService(WindowManager::class.java)
                val lctx = Lang.ctx(this, Lang.app(this))
                val ctx = Ui.fit(lctx)
                val dp = { v: Float -> Ui.dp(ctx, v) }
                val root = android.widget.FrameLayout(ctx).apply { setBackgroundColor(0x8C000000.toInt()) }
                val modal = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    background = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = dp(23f).toFloat()
                        // 设计稿是 92% 不透明 + 背景模糊；浮层做不了模糊，用不透明底，否则背后的文字会透出来（97% 时截图仍可见）
                        setColor(0xFF2C2C30.toInt())
                    }
                    setPadding(dp(25f), dp(29f), dp(25f), dp(23f))
                }
                val countdown = TextView(ctx).apply {
                    textSize = 10f
                    setTextColor(0xFF8E8E93.toInt())
                    gravity = Gravity.CENTER
                    background = android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.OVAL
                        setStroke(dp(2f), 0xFF8E8E93.toInt())
                    }
                }
                val frame = android.widget.FrameLayout(ctx)
                frame.addView(modal)
                frame.addView(countdown, android.widget.FrameLayout.LayoutParams(dp(29f), dp(29f), Gravity.TOP or Gravity.END).apply {
                    setMargins(0, dp(15f), dp(15f), 0)
                })
                root.addView(frame, android.widget.FrameLayout.LayoutParams(dp(384f), android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))

                modal.addView(ImageView(ctx).apply {
                    setImageResource(icon)
                    background = Ui.square(context, iconColors, 19f)
                    setPadding(dp(18f), dp(18f), dp(18f), dp(18f))
                }, LinearLayout.LayoutParams(dp(77f), dp(77f)))
                modal.addView(TextView(ctx).apply {
                    text = title
                    textSize = 19f
                    setTextColor(0xFFF5F5F7.toInt())
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    gravity = Gravity.CENTER
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14f) })
                modal.addView(TextView(ctx).apply {
                    text = detail
                    textSize = 11f
                    setTextColor(0xFF8E8E93.toInt())
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f) })

                var done = false
                var attached = false
                val finish = { allowed: Boolean? ->
                    if (!done) {
                        done = true
                        activePromptDismiss = null
                        handler.removeCallbacksAndMessages(null)
                        if (attached) try { wm.removeView(root) } catch (_: Exception) {}
                        if (cont.isActive) cont.resume(allowed)
                    }
                }
                val buttons = listOf(yes to true, lctx.getString(R.string.btn_reject) to false).map { (label, allowed) ->
                    TextView(ctx, null, 0, R.style.Btn).apply {
                        text = label
                        gravity = Gravity.CENTER
                        setPadding(dp(19f), dp(11f), dp(19f), dp(11f))
                        setOnClickListener { finish(allowed) }
                    }.also {
                        modal.addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                            topMargin = dp(if (allowed) 18f else 8f)
                        })
                    }
                }
                Ui.scaleOnFocus(*buttons.toTypedArray())
                // 焦点始终在两个按钮之一上，返回键算拒绝
                buttons.forEach { b ->
                    b.setOnKeyListener { _, keyCode, event ->
                        if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) finish(false)
                        keyCode == KeyEvent.KEYCODE_BACK
                    }
                }

                try {
                    wm.addView(root, WindowManager.LayoutParams(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                        0,
                        PixelFormat.TRANSLUCENT,
                    ))
                    attached = true
                    activePromptDismiss = { finish(null) }
                } catch (e: Exception) {
                    done = true
                    if (cont.isActive) cont.resume(null)
                    return@post
                }
                cont.invokeOnCancellation { handler.post { finish(null) } }
                buttons[0].requestFocus()
                var left = 60
                val tick = object : Runnable {
                    override fun run() {
                        if (left == 0) return finish(false)
                        countdown.text = left.toString()
                        left--
                        handler.postDelayed(this, 1000)
                    }
                }
                tick.run()
            }
        }

    /** 截屏：Android 11+，图像拷贝与 JPEG 压缩放在后台线程并及时回收缓冲，返回 JPEG */
    suspend fun screenshot(): ByteArray {
        if (Build.VERSION.SDK_INT < 30) throw IllegalStateException("截屏需要 Android 11+")
        return suspendCancellableCoroutine { cont ->
            val handler = android.os.Handler(mainLooper)
            handler.post {
                if (!cont.isActive) return@post
                // 浮标是 BB Cast 自己的，截屏里不要它：先藏起来，等下一帧画完再截
                val b = badge
                // 系统限制两次截屏至少隔约 1 秒，否则报错误码 3；手机和电脑同时打开遥控页时就会撞上（模拟器实测），所以排开
                val now = android.os.SystemClock.uptimeMillis()
                val at = maxOf(now + if (b != null && b.alpha > 0f) 100L else 0L, lastShotAt + 1100)
                lastShotAt = at
                b?.animate()?.cancel()
                b?.alpha = 0f
                val task = Runnable {
                    if (!cont.isActive || Build.VERSION.SDK_INT < 30) return@Runnable
                    takeScreenshot(Display.DEFAULT_DISPLAY, Dispatchers.Default.asExecutor(), object : TakeScreenshotCallback {
                        override fun onSuccess(result: ScreenshotResult) {
                            try {
                                val jpg = result.hardwareBuffer.use { buf ->
                                    val hw = Bitmap.wrapHardwareBuffer(buf, result.colorSpace)
                                        ?: throw IllegalStateException("无法读取截屏缓冲")
                                    try {
                                        val bmp = hw.copy(Bitmap.Config.ARGB_8888, false)
                                        try {
                                            ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
                                        } finally {
                                            bmp.recycle()
                                        }
                                    } finally {
                                        hw.recycle()
                                    }
                                }
                                if (cont.isActive) cont.resume(jpg)
                            } catch (e: Exception) {
                                if (cont.isActive) cont.resumeWithException(e)
                            }
                        }

                        override fun onFailure(errorCode: Int) {
                            if (cont.isActive) cont.resumeWithException(IllegalStateException("系统截屏失败，错误码 $errorCode"))
                        }
                    })
                }
                handler.postAtTime(task, at)
                cont.invokeOnCancellation { handler.removeCallbacks(task) }
            }
        }
    }

    /** 上一次截屏排到的时间（uptimeMillis），只在主线程读写 */
    private var lastShotAt = 0L

    private var badge: TextView? = null
    private val hideBadge = Runnable { badge?.animate()?.alpha(0f)?.setDuration(300)?.start() }

    /**
     * 顶部浮标：刚收到的遥控指令和来源设备，2 秒后淡出。
     * 不抢焦点、不挡点击；连续按键时只更新文字、重新计时。在主线程调用。
     */
    fun showKey(key: Key, from: String) {
        val lctx = Lang.ctx(this, Lang.app(this))
        val b = badge ?: TextView(Ui.fit(lctx)).apply {
            textSize = 12f
            setTextColor(0xFFF5F5F7.toInt())
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = Ui.dp(context, 18f).toFloat()
                setColor(0xF02C2C30.toInt())
            }
            setPadding(Ui.dp(context, 8f), Ui.dp(context, 6f), Ui.dp(context, 14f), Ui.dp(context, 6f))
            compoundDrawablePadding = Ui.dp(context, 7f)
            Ui.setLeading(this, android.graphics.drawable.LayerDrawable(arrayOf(
                Ui.dot(Color.WHITE),
                android.graphics.drawable.InsetDrawable(Ui.icon(context, R.drawable.ic_remote, 0xFF1C1C1E.toInt()), Ui.dp(context, 4f)),
            )), 20f)
            getSystemService(WindowManager::class.java).addView(this, WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = Ui.dp(context, 20f)
            })
        }.also { badge = it }
        b.text = "${lctx.getString(key.label)} · $from"
        b.animate().cancel()
        b.alpha = 1f
        b.removeCallbacks(hideBadge)
        b.postDelayed(hideBadge, 2000)
    }

    companion object {
        @Volatile var instance: BbAccessibilityService? = null
    }
}
