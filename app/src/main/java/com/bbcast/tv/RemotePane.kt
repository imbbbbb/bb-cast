package com.bbcast.tv

import android.app.Activity
import android.content.Intent
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 选择遥控方式面板：标准、增强两张卡片（● 可用、◐ 部分可用），
 * 当前生效的卡片在右上角显示绿色对勾圆标，增强通道按钮用绿色圆点标明生效项，避免多框与遥控器焦点冲突。
 * 设置页和首次引导共用。openIrcc：打开“IP 控制”设置（填密钥）。
 */
class RemotePane(private val act: Activity, parent: LinearLayout, private val openIrcc: () -> Unit) {
    private val channelButtons = mutableMapOf<Remote.Mode, TextView>()
    private val standardBadge: ImageView
    private val enhancedBadge: ImageView
    private val status: TextView
    private val help: TextView
    private val actions: LinearLayout
    private val second: TextView

    init {
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
        }
        val scenes = listOf(R.string.scene_home, R.string.scene_apps, R.string.scene_player, R.string.scene_dialogs, R.string.scene_settings).map { act.getString(it) }
        val (standard, stdBody, stdBadge) = card(Ui.GRAY, act.getString(R.string.mode_standard), act.getString(R.string.rm_standard_sub),
            scenes.zip(listOf(true, true, false, false, true)))
        standard.apply {
            isFocusable = true
            tag = "mode/STANDARD"
            setOnClickListener { Remote.setMode(Remote.Mode.STANDARD) }
            Ui.scaleOnFocus(this)
        }
        standardBadge = stdBadge
        val (enhanced, enhBody, enhBadge) = card(Ui.BLUE, act.getString(R.string.rm_enhanced), act.getString(R.string.rm_enhanced_sub), scenes.map { it to true })
        enhancedBadge = enhBadge
        // 增强模式的通道：索尼可选 IP 控制（推荐）或 ADB，其他品牌仅提供 ADB
        val segments = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            clipChildren = false
            clipToPadding = false
        }
        for (m in listOfNotNull(if (Remote.sony) Remote.Mode.IRCC else null, Remote.Mode.ADB)) {
            val b = TextView(act, null, 0, R.style.Btn_Small).apply {
                text = if (m == Remote.Mode.IRCC) act.getString(R.string.rm_recommended, act.getString(m.label)) else act.getString(m.label)
                compoundDrawablePadding = Ui.dp(act, 6f)
                tag = "mode/$m"
                setOnClickListener { Remote.setMode(m) }
            }
            Ui.scaleOnFocus(b)
            channelButtons[m] = b
            segments.addView(b, Ui.wrap(act, start = if (segments.childCount > 0) 8f else 0f))
        }
        enhBody.addView(segments, Ui.wrap(act, top = 14f))
        row.addView(standard, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        row.addView(enhanced, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { marginStart = Ui.dp(act, 13f) })
        // 撑满整行：卡片内容短时（如韩文）两张卡片也一样宽
        parent.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(act, 15f)
        })

        status = statusView(act)
        parent.addView(status, Ui.wrap(act, top = 17f))
        help = Ui.text(act, "", 11f, 0xFF8E8E93.toInt())
        parent.addView(help, Ui.wrap(act, top = 5f))
        second = Ui.button(act, "") {
            if (Remote.mode() == Remote.Mode.IRCC) openIrcc() else act.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
        }
        actions = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            addView(Ui.button(act, act.getString(R.string.btn_retry)) { Remote.connect() }.apply { tag = "retry" })
            addView(second, Ui.wrap(act, start = 10f))
        }
        parent.addView(actions, Ui.wrap(act, top = 13f))
    }

    fun render() {
        val mode = Remote.mode()
        standardBadge.visibility = if (mode == Remote.Mode.STANDARD) View.VISIBLE else View.GONE
        enhancedBadge.visibility = if (mode != Remote.Mode.STANDARD) View.VISIBLE else View.GONE
        for ((m, b) in channelButtons) {
            if (m == mode) Ui.setLeading(b, Ui.dot(Ui.DOT_OK), 7f)
            else b.setCompoundDrawablesRelative(null, null, null, null)
        }
        showStatus(status)
        help.text = act.getString(when (mode) {
            Remote.Mode.STANDARD -> R.string.rm_help_standard
            Remote.Mode.IRCC -> R.string.rm_help_ircc
            Remote.Mode.ADB -> R.string.rm_help_adb
        })
        actions.visibility = if (mode == Remote.Mode.STANDARD) View.GONE else View.VISIBLE
        second.text = act.getString(if (mode == Remote.Mode.IRCC) R.string.rm_ircc_settings else R.string.rm_dev_options)
    }

    private fun card(colors: IntArray, title: String, subtitle: String, scenes: List<Pair<String, Boolean>>): Triple<FrameLayout, LinearLayout, ImageView> {
        val wrap = FrameLayout(act).apply {
            setBackgroundResource(R.drawable.bg_card)
            clipChildren = false
            clipToPadding = false
        }
        val c = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
            setPadding(Ui.dp(act, 15f), Ui.dp(act, 17f), Ui.dp(act, 15f), Ui.dp(act, 15f))
        }
        c.addView(ImageView(act).apply {
            setImageResource(R.drawable.ic_remote)
            background = Ui.square(act, colors, 12f)
            setPadding(Ui.dp(act, 10f), Ui.dp(act, 10f), Ui.dp(act, 10f), Ui.dp(act, 10f))
        }, LinearLayout.LayoutParams(Ui.dp(act, 44f), Ui.dp(act, 44f)))
        c.addView(Ui.text(act, title, 16f, 0xFFF5F5F7.toInt(), bold = true), Ui.wrap(act, top = 9f))
        c.addView(Ui.text(act, subtitle, 10.5f, 0xFF8E8E93.toInt()), Ui.wrap(act, top = 2f))
        val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        for ((name, full) in scenes) {
            row.addView(Ui.text(act, name, 10.5f, 0xFFC7C7CC.toInt()).apply {
                compoundDrawablePadding = Ui.dp(act, 4f)
                Ui.setLeading(this, Ui.dot(if (full) Ui.DOT_OK else Ui.DOT_WARN), 7f)
            }, Ui.wrap(act, start = if (row.childCount > 0) 8f else 0f))
        }
        c.addView(row, Ui.wrap(act, top = 12f))
        wrap.addView(c, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        val badge = ImageView(act).apply {
            setImageResource(R.drawable.ic_active_badge)
            visibility = View.GONE
        }
        wrap.addView(badge, FrameLayout.LayoutParams(Ui.dp(act, 20f), Ui.dp(act, 20f), Gravity.TOP or Gravity.END).apply {
            topMargin = Ui.dp(act, 12f)
            marginEnd = Ui.dp(act, 12f)
        })
        return Triple(wrap, c, badge)
    }

    companion object {
        fun statusView(act: Activity) = Ui.text(act, "", 12f, 0xFFF5F5F7.toInt(), medium = true).apply { compoundDrawablePadding = Ui.dp(act, 6f) }

        /** 状态行：当前方式和增强模式的连接状态（“IP 控制”设置页也用） */
        fun showStatus(view: TextView) {
            val mode = Remote.mode()
            val error = Remote.error
            val ctx = view.context
            val label = ctx.getString(mode.label)
            val (dot, line) = when {
                mode == Remote.Mode.STANDARD -> Ui.DOT_OK to ctx.getString(R.string.rm_st_standard)
                Remote.connecting -> Ui.DOT_IDLE to ctx.getString(R.string.rm_st_connecting, label)
                error != null -> Ui.DOT_WARN to ctx.getString(R.string.rm_st_failed, label, error.text(ctx))
                else -> Ui.DOT_OK to ctx.getString(R.string.rm_st_connected, label, Remote.connectMs)
            }
            // 变了才改，避免每秒重绘
            if (line == view.text.toString()) return
            view.text = line
            Ui.setLeading(view, Ui.dot(dot), 7f)
        }
    }
}
