package com.bbcast.tv

import android.os.SystemClock
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArraySet

/** 已连接的网页（每个打开的页面一条 WebSocket），都属于某台已授权设备。 */
object Clients {
    /** lang：网页的语言（Lang.of），推给它的状态按这个语言生成 */
    private class Client(val session: WebSocketSession, val device: Auth.Device, val lang: String)

    private val clients = CopyOnWriteArraySet<Client>()

    val count: Int get() = clients.size

    fun names(): List<String> = clients.map { it.device.name }

    fun online(token: String) = clients.any { it.device.token == token }

    /** 一个网页连接的整个生命周期：登记 → 发当前状态 → 读消息直到断开 → 注销 */
    suspend fun serve(session: WebSocketSession, device: Auth.Device, lang: String) {
        val client = Client(session, device, lang)
        clients.add(client)
        Diag.log("网页已连接：${device.name}，共 $count 台")
        broadcast()
        var lastMoveErrAt = 0L
        fun execMouse(op: String, msg: JSONObject) {
            val start = SystemClock.elapsedRealtime()
            try {
                val logged = when (op) {
                    "open" -> { try { Mouse.open(App.ctx) } catch (_: KeyFailed) {}; null }
                    "close" -> { Mouse.close(); null }
                    "move" -> { Mouse.move(App.ctx, msg.optInt("dx"), msg.optInt("dy")); null }
                    "click" -> "TOUCH_CLICK" to Mouse.click(App.ctx)
                    "down" -> { Mouse.down(App.ctx); null }
                    "up" -> Mouse.up(App.ctx)?.let { "TOUCH_HOLD" to it }
                    "scroll" -> Mouse.scroll(App.ctx, msg.optInt("dy")).takeIf { it.isNotEmpty() }?.let { "TOUCH_SCROLL" to it }
                    else -> null
                }
                if (logged != null) {
                    val ms = SystemClock.elapsedRealtime() - start
                    val fg = BbAccessibilityService.instance?.foregroundPackage ?: "?"
                    Diag.key("${logged.first} ${Lang.log(Remote.mode().label)} ${ms}ms ${device.name} @$fg ${logged.second}")
                }
            } catch (e: KeyFailed) {
                val now = SystemClock.elapsedRealtime()
                val isDragErr = e.msg.id == R.string.touch_drag_needs_adb
                if (op != "move" || isDragErr) {
                    val ms = now - start
                    val fg = BbAccessibilityService.instance?.foregroundPackage ?: "?"
                    Diag.key("TOUCH_${op.uppercase()} ${Lang.log(Remote.mode().label)} ${ms}ms ${device.name} @$fg ✗ ${e.message}")
                }
                if (op != "move" || isDragErr || now - lastMoveErrAt > 1500) {
                    lastMoveErrAt = now
                    val reason = e.msg.text(Lang.ctx(App.ctx, lang))
                    session.outgoing.trySend(Frame.Text(JSONObject().put("type", "mouseError").put("touch", true).put("reason", reason).toString()))
                }
            }
        }
        try {
            for (frame in session.incoming) {
                if (frame !is Frame.Text) continue
                val msg = try { JSONObject(frame.readText()) } catch (_: Exception) { continue }
                if (msg.optString("type") != "mouse") continue
                val op = msg.optString("op")
                // 滚动在后台协程执行，使连续到达的 scroll 帧能即时合并进 Mouse.pendingScroll，不阻塞光标移动和后续帧读取
                if (op == "scroll") {
                    session.launch(Dispatchers.IO) { execMouse(op, msg) }
                } else {
                    withContext(Dispatchers.IO) { execMouse(op, msg) }
                }
            }
        } finally {
            clients.remove(client)
            if (clients.isEmpty()) Mouse.close()
            Diag.log("网页已断开：${device.name}，共 $count 台")
            if (!online(device.token)) Pushes.deviceGone(device.token)
            broadcast()
        }
    }

    /** 把当前状态发给所有网页，每种语言生成一次。用 trySend：对方刚断开时发不出去就算了，断开会在 serve 里处理 */
    fun broadcast() {
        for ((lang, group) in clients.groupBy { it.lang }) {
            val text = TvState.read(Lang.ctx(App.ctx, lang)).json().toString()
            for (c in group) c.session.outgoing.trySend(Frame.Text(text))
        }
    }

    /** 设备被移除时立刻断开它的页面；网页收到 4401 后清掉本地令牌，回到授权流程 */
    fun disconnect(token: String) {
        for (c in clients) if (c.device.token == token) c.session.launch {
            c.session.close(CloseReason(4401, "unauthorized"))
        }
    }

    /** 从 User-Agent 得出“iPhone · Safari”这样的设备描述，用于授权弹窗和已授权设备列表。授权时生成并保存，用当时电视的语言 */
    fun describe(ua: String): String {
        val device = when {
            "iPhone" in ua -> "iPhone"
            "iPad" in ua -> "iPad"
            "Android" in ua -> "Android"
            "Macintosh" in ua -> "Mac"
            "Windows" in ua -> "Windows"
            else -> App.ctx.getString(R.string.ua_unknown_device)
        }
        val browser = when {
            "MicroMessenger" in ua -> App.ctx.getString(R.string.ua_wechat)
            "Edg/" in ua -> "Edge"
            "Chrome/" in ua || "CriOS" in ua -> "Chrome"
            "Firefox/" in ua || "FxiOS" in ua -> "Firefox"
            "Safari/" in ua -> "Safari"
            else -> App.ctx.getString(R.string.ua_browser)
        }
        return "$device · $browser"
    }
}
