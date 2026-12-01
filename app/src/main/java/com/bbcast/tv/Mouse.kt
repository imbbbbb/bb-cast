package com.bbcast.tv

import android.content.Context
import android.graphics.Point
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import dadb.AdbShellStream
import kotlin.concurrent.thread

/**
 * 触控板双轨控制器：
 * 两种模式统一由 BbAccessibilityService 渲染 iPadOS 风格半透明圆点光标（不再唤出安卓系统老式硬件黑箭头）；
 * - 遥控方式为“增强 · ADB 调试”且已连接时，通过本机 ADB 注入全场景坐标点击、滑动滚轮与按住拖拽；
 * - 其余方式（标准、索尼 IP 控制）通过无障碍交互窗口树坐标命中执行点击、长按与列表滚动。
 * 离开触控面板、网页断开或闲置 15 秒无操作时自动释放连接并淡出圆点光标。
 */
object Mouse {
    private const val IDLE_MS = 15_000L

    private var dragShell: AdbShellStream? = null
    private var x = -1f
    private var y = -1f
    private var holdingAdb = false
    private var holdingA11y = false
    private var draggedA11y = false

    private val main = Handler(Looper.getMainLooper())
    private val idleTask = Runnable { thread { close() } }

    @Synchronized
    fun open(ctx: Context) {
        touchIdle()
        checkMode()
        val a11y = a11y()
        ensureCoords(ctx)
        a11y.moveCursor(x.toInt(), y.toInt())
    }

    @Synchronized
    fun move(ctx: Context, dx: Int, dy: Int) {
        touchIdle()
        val mx = dx.coerceIn(-500, 500)
        val my = dy.coerceIn(-500, 500)
        if (mx == 0 && my == 0) return
        val adb = checkMode()
        if (!adb && holdingA11y) {
            if (!draggedA11y) {
                draggedA11y = true
                throw KeyFailed(Msg(R.string.touch_drag_needs_adb))
            }
            return
        }
        val a11y = a11y()
        val (w, h) = ensureCoords(ctx)
        x = (x + mx).coerceIn(0f, (w - 1).toFloat())
        y = (y + my).coerceIn(0f, (h - 1).toFloat())
        val px = x.toInt()
        val py = y.toInt()
        a11y.moveCursor(px, py)
        if (adb && holdingAdb) {
            writeDrag(ctx, "MOVE", px, py)
        }
    }

    @Synchronized
    fun click(ctx: Context): String {
        touchIdle()
        val adb = checkMode()
        val a11y = a11y()
        ensureCoords(ctx)
        val px = x.toInt()
        val py = y.toInt()
        a11y.moveCursor(px, py)
        a11y.pulseCursor()
        return if (adb) {
            try {
                Adb.tap(ctx, px, py)
            } catch (e: Exception) {
                throw Remote.adbFailed(e)
            }
            "ADB 触控点击 @($px,$py)"
        } else {
            a11y.clickAt(px, py)
        }
    }

    @Synchronized
    fun down(ctx: Context) {
        touchIdle()
        val adb = checkMode()
        val a11y = a11y()
        ensureCoords(ctx)
        val px = x.toInt()
        val py = y.toInt()
        a11y.moveCursor(px, py)
        a11y.setCursorHolding(true)
        if (adb) {
            holdingAdb = true
            writeDrag(ctx, "DOWN", px, py)
        } else {
            holdingA11y = true
            draggedA11y = false
        }
    }

    @Synchronized
    fun up(ctx: Context): String? {
        touchIdle()
        val adb = checkMode()
        BbAccessibilityService.instance?.setCursorHolding(false)
        return if (adb) {
            if (!holdingAdb) return null
            holdingAdb = false
            val px = x.toInt()
            val py = y.toInt()
            writeDrag(ctx, "UP", px, py)
            "ADB 按住释放 @($px,$py)"
        } else {
            if (!holdingA11y) return null
            val dragged = draggedA11y
            holdingA11y = false
            draggedA11y = false
            if (dragged) return null
            val a11y = a11y()
            ensureCoords(ctx)
            a11y.pulseCursor()
            a11y.longClickAt(x.toInt(), y.toInt())
        }
    }

    @Synchronized
    fun scroll(ctx: Context, dy: Int): String {
        touchIdle()
        val step = dy.coerceIn(-20, 20)
        if (step == 0) return ""
        val adb = checkMode()
        val a11y = a11y()
        val (_, h) = ensureCoords(ctx)
        val px = x.toInt()
        val py = y.toInt()
        a11y.moveCursor(px, py)
        return if (adb) {
            val dist = (step * 56).coerceIn(-360, 360)
            val y1 = (py - dist / 2).coerceIn(0, h - 1)
            val y2 = (py + dist / 2).coerceIn(0, h - 1)
            try {
                Adb.swipe(ctx, px, y1, px, y2, 110)
            } catch (e: Exception) {
                throw Remote.adbFailed(e)
            }
            "ADB 触控滚动 $step @($px,$py)"
        } else {
            a11y.scrollAt(px, py, step)
        }
    }

    /** 释放连接并淡出圆点光标（可在任意线程调用） */
    fun close() {
        main.removeCallbacks(idleTask)
        BbAccessibilityService.instance?.hideCursor()
        val shell: AdbShellStream?
        val needUp: Boolean
        val ux: Int
        val uy: Int
        synchronized(this) {
            holdingA11y = false
            draggedA11y = false
            needUp = holdingAdb
            holdingAdb = false
            ux = x.toInt().coerceAtLeast(0)
            uy = y.toInt().coerceAtLeast(0)
            shell = dragShell
            dragShell = null
        }
        if (shell != null) {
            val cleanup = {
                try {
                    if (needUp) shell.write("(cmd input motionevent UP $ux $uy 2>/dev/null || input motionevent UP $ux $uy)\n")
                    shell.close()
                } catch (_: Exception) {}
            }
            if (Looper.myLooper() == Looper.getMainLooper()) thread { cleanup() } else cleanup()
        }
    }

    /** 返回是否使用 ADB 全场景触控通道；若处于 ADB 模式但未连接则按规范直接报错 */
    private fun checkMode(): Boolean {
        if (Remote.mode() != Remote.Mode.ADB) return false
        if (Remote.connecting) throw KeyFailed(Msg(R.string.remote_connecting))
        Remote.error?.let { throw KeyFailed(Msg(R.string.remote_down, it)) }
        return true
    }

    private fun a11y(): BbAccessibilityService =
        BbAccessibilityService.instance ?: throw KeyFailed(Msg(R.string.a11y_off))

    private fun writeDrag(ctx: Context, action: String, px: Int, py: Int) {
        try {
            val s = dragShell ?: Adb.openShell(ctx).also { dragShell = it }
            s.write("(cmd input motionevent $action $px $py 2>/dev/null || input motionevent $action $px $py)\n")
        } catch (e: Exception) {
            holdingAdb = false
            try { dragShell?.close() } catch (_: Exception) {}
            dragShell = null
            throw Remote.adbFailed(e)
        }
    }

    private fun ensureCoords(ctx: Context): Pair<Int, Int> {
        val (w, h) = screenSize(ctx)
        if (x < 0f || y < 0f) {
            x = w / 2f
            y = h / 2f
        } else {
            x = x.coerceIn(0f, (w - 1).toFloat())
            y = y.coerceIn(0f, (h - 1).toFloat())
        }
        return w to h
    }

    private fun screenSize(ctx: Context): Pair<Int, Int> {
        val wm = ctx.getSystemService(WindowManager::class.java)
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.maximumWindowMetrics.bounds
            b.width().coerceAtLeast(1) to b.height().coerceAtLeast(1)
        } else {
            @Suppress("DEPRECATION")
            Point().also { wm.defaultDisplay.getRealSize(it) }.let { it.x.coerceAtLeast(1) to it.y.coerceAtLeast(1) }
        }
    }

    private fun touchIdle() {
        main.removeCallbacks(idleTask)
        main.postDelayed(idleTask, IDLE_MS)
    }
}
