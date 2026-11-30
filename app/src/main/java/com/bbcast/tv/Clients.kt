package com.bbcast.tv

import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.close
import kotlinx.coroutines.launch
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
        try {
            for (frame in session.incoming) {
                // 网页到电视的请求走 HTTP 接口，WebSocket 只用于保持连接和服务端主动推送状态
            }
        } finally {
            clients.remove(client)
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
