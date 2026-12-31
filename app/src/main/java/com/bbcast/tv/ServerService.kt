package com.bbcast.tv

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import kotlin.concurrent.thread
import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.plugins.origin
import io.ktor.server.request.host
import io.ktor.server.request.path
import io.ktor.util.AttributeKey
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.receiveChannel
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.application.install
import io.ktor.http.defaultForFileExtension
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.pingPeriod
import io.ktor.server.websocket.timeout
import io.ktor.server.websocket.webSocket
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.seconds
import org.json.JSONArray
import org.json.JSONObject
import java.net.ServerSocket

/** 前台服务：在 6688 端口提供网页服务。 */
class ServerService : Service() {
    private var server: EmbeddedServer<*, *>? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onBind(intent: Intent?) = null

    private fun promoteForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("server", getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "server").setContentTitle(getString(R.string.notif_running)).setSmallIcon(R.mipmap.ic_launcher).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(1, n)
    }

    // Android 9–11 对已在运行的服务再次调 startForegroundService 时只走 onStartCommand，仍强制要求 5 秒内调用 startForeground
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        promoteForeground()
        return START_STICKY
    }

    override fun onCreate() {
        super.onCreate()
        promoteForeground()

        try {
            // Ktor CIO 在后台协程里绑定端口，端口被占用时异常抛在那个线程上，会让整个进程崩溃，这里捕获不到
            // （模拟器实测）。所以先自己试绑一次，被占用就在这里抛 BindException
            ServerSocket(Net.PORT).close()
            server = embeddedServer(CIO, port = Net.PORT) {
                // 手机锁屏、断 Wi-Fi 时连接不会正常关闭，靠 ping 发现并注销：最长 ping 间隔 + 超时 = 9 秒
                install(WebSockets) {
                    pingPeriod = 4.seconds
                    timeout = 5.seconds
                }
                intercept(ApplicationCallPipeline.Call) {
                    // 日志里只记路径不记参数：参数里可能有设备令牌
                    val path = call.request.path()
                    // Host 必须是本机地址或局域网 mDNS 域名（bbcast.local），防止公网 DNS 重绑定
                    val host = call.request.host()
                    if (host != "localhost" && host != "127.0.0.1" && !host.equals(Mdns.HOST, ignoreCase = true) && host !in Net.localIps()) {
                        Diag.log("拒绝请求 $path：Host 不是本机地址")
                        call.respondText("Host 不被允许", status = HttpStatusCode.Forbidden)
                        return@intercept finish()
                    }
                    // 页面外壳和配对接口公开，其余接口和实时连接都要设备令牌。
                    // 优先请求头 X-BB-Token，其次 URL 参数 ?t=（WebSocket / 下载）与持久化 Cookie（抗 localStorage 清理）
                    if (path != "/" && !path.startsWith("/web/") && !path.startsWith("/api/pair")) {
                        val rawToken = call.request.headers["X-BB-Token"]
                            ?: call.request.queryParameters["t"]
                            ?: call.request.cookies["bbcast_token"]
                        val device = Auth.device(rawToken)
                        if (device == null) {
                            call.respondText("未授权", status = HttpStatusCode.Unauthorized)
                            return@intercept finish()
                        }
                        call.attributes.put(DeviceKey, device)
                    }
                    // 接口出错时记进诊断日志，并把原因返回给网页；请求取消直接向上抛，不记错误
                    try {
                        proceed()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Diag.log("接口出错 $path：$e")
                        call.respondText(e.toString(), status = HttpStatusCode.InternalServerError)
                    }
                }
                routing { routes() }
            }.start(wait = false)
            startError = null
            Diag.result("网页服务", "运行中，端口 ${Net.PORT}")
            restoreAccessibility()
            // 增强模式：开机后 IP 控制、adbd 可能比 BB Cast 晚起来，连不上时重试 2 分钟
            Remote.connect(attempts = 8)
            Peers.start(this)
            Mdns.start(this)
            // 输入法、无障碍这类系统设置没有统一的变化通知，每 2 秒比较一次，变了就推给所有网页。
            // 局域网里的电视列表也在状态里；电视名或 IP 变了顺带重新注册局域网广播
            scope.launch {
                var last: TvState? = null
                var crashedRestoreTried = false
                while (isActive) {
                    try {
                        if (Setup.accessibilityServiceActive(this@ServerService)) crashedRestoreTried = false
                        else if (Setup.accessibilityCrashed(this@ServerService) && !crashedRestoreTried) {
                            crashedRestoreTried = true
                            restoreAccessibility()
                        }
                        Peers.advertise(TvState.tvName(this@ServerService), Net.ip())
                        val now = TvState.read(this@ServerService)
                        if (last != null && now != last) Clients.broadcast()
                        last = now
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Diag.log("状态检查出错：$e")
                    }
                    delay(2000)
                }
            }
        } catch (e: Exception) {
            // 端口被占用等：直接报错，不自动换端口
            startError = e.toString()
            Diag.result("网页服务", "启动失败：$e")
        }
    }

    /** 无障碍被关掉（如强行停止）或进入 Crashed 未连接状态且调试已打开时，用本机 ADB 自动恢复；失败则保留在自检里提示手动开启 */
    private fun restoreAccessibility() {
        if (Setup.accessibilityOn(this) || restoringAccessibility) return
        // 从没开启过（刚装好）不算“被关掉”，交给首次引导；否则第一次打开就会弹 ADB 授权框（模拟器实测）
        if (!getSharedPreferences("bbcast", MODE_PRIVATE).getBoolean("accessibilityEver", false)) return
        if (Settings.Global.getInt(contentResolver, Settings.Global.ADB_ENABLED, 0) != 1) {
            Diag.result("自动恢复无障碍", "无障碍未连接，调试未打开，需要手动开启")
            return
        }
        restoringAccessibility = true
        thread {
            try {
                Diag.result("自动恢复无障碍", Adb.enableAccessibility(this))
            } catch (e: Exception) {
                Diag.result("自动恢复无障碍", "失败：$e")
            } finally {
                restoringAccessibility = false
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        // 网页服务没起来时局域网发现也没有启动
        if (server != null) {
            Peers.stop()
            Mdns.stop()
        }
        server?.stop(500, 1000)
        super.onDestroy()
    }

    private fun io.ktor.server.routing.Routing.routes() {
        val ctx = this@ServerService

        get("/") {
            call.response.header(HttpHeaders.CacheControl, "no-cache")
            call.respondBytes(assets.open("web/index.html").use { it.readBytes() }, ContentType.Text.Html)
        }
        // 网页用到的静态文件（assets/web/ 下），文件名只允许字母数字和 . _ -，不能跳出这个目录
        get("/web/{file}") {
            val file = call.parameters["file"]!!
            if (!file.matches(Regex("[A-Za-z0-9._-]+")) || file !in assets.list("web")!!) {
                call.respondText("找不到 $file", status = HttpStatusCode.NotFound)
                return@get
            }
            call.response.header(HttpHeaders.CacheControl, "no-cache")
            call.respondBytes(assets.open("web/$file").use { it.readBytes() }, ContentType.defaultForFileExtension(file.substringAfterLast('.')))
        }
        webSocket("/ws") {
            Clients.serve(this, call.attributes[DeviceKey], Lang.of(call.request.queryParameters["lang"]))
        }
        // 扫码：用二维码里的配对码换设备令牌，同时下发 1 年期 Cookie 与前端 localStorage 双重持久化
        post("/api/pair") {
            val body = JSONObject(call.receiveText())
            val key = body.getString("key")
            val cid = body.optString("clientId", "").ifEmpty { call.request.cookies["bbcast_cid"].orEmpty() }
            val ip = call.request.origin.remoteAddress
            val token = Auth.pairWithKey(key, Clients.describe(call.request.headers[HttpHeaders.UserAgent] ?: ""), cid, ip)
            if (token == null) call.json(JSONObject().put("reason", call.text(Msg(R.string.pair_qr_expired))), HttpStatusCode.Forbidden)
            else {
                call.setAuthCookies(token, cid)
                call.json(JSONObject().put("token", token))
            }
        }
        // 手动输入地址：请电视上的用户允许，最多等 60 秒
        post("/api/pair/request") {
            val name = Clients.describe(call.request.headers[HttpHeaders.UserAgent] ?: "")
            val raw = call.receiveText().trim()
            val cid = (if (raw.startsWith("{")) runCatching { JSONObject(raw).optString("clientId", "") }.getOrDefault("") else "")
                .ifEmpty { call.request.cookies["bbcast_cid"].orEmpty() }
            // remoteAddress 是对方的 IP；remoteHost 会反查成主机名（模拟器上显示成了 localhost）
            when (val r = Auth.requestApproval(name, call.request.origin.remoteAddress, cid)) {
                is Auth.Approval.Allowed -> {
                    call.setAuthCookies(r.token, cid)
                    call.json(JSONObject().put("token", r.token))
                }
                // denied：电视上拒绝或 60 秒没人操作，网页据此说明（其他原因直接显示）
                is Auth.Approval.Refused -> call.json(JSONObject().put("reason", call.text(r.reason)).put("denied", r.reason.id == R.string.pair_denied), HttpStatusCode.Forbidden)
            }
        }
        // 网页打开时用它确认本地保存或 Cookie 里的令牌是否还有效（设备可能已被移除），顺带回传 token 供 Cookie 恢复 localStorage
        get("/api/whoami") {
            val d = call.attributes[DeviceKey]
            call.json(JSONObject().put("name", d.name).put("token", d.token))
        }
        get("/api/state") {
            call.json(withContext(Dispatchers.IO) { Checks.json(ctx) })
        }
        get("/api/diag") {
            val text = withContext(Dispatchers.IO) { Checks.export(ctx) }
            // 禁止浏览器缓存导出结果，确保每次拿到最新状态
            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.response.header(HttpHeaders.ContentDisposition, ContentDisposition.Attachment.withParameter("filename", "bbcast-diag.json").toString())
            call.respondText(text, ContentType.Application.Json)
        }
        // 按遥控方式分发；ok 为 false 表示按键没有生效（通道不可用或当前画面不接受），网页据此提示，不能点了没反应
        post("/api/key") {
            val key = Key.valueOf(call.request.queryParameters["key"]!!)
            val device = call.attributes[DeviceKey]
            val start = SystemClock.elapsedRealtime()
            // 成功的结果只进日志；失败的原因按网页语言返回
            val (ok, result, failed) = withContext(Dispatchers.IO) {
                try {
                    Triple(true, Keys.dispatch(ctx, key), null)
                } catch (e: KeyFailed) {
                    Triple(false, e.message, e.msg)
                }
            }
            val ms = SystemClock.elapsedRealtime() - start
            val fg = BbAccessibilityService.instance?.foregroundPackage ?: "?"
            Diag.key("${key.name} ${Lang.log(Remote.mode().label)} ${ms}ms ${device.name} @$fg ${if (ok) "" else "✗ "}$result")
            if (ok) withContext(Dispatchers.Main) { BbAccessibilityService.instance?.showKey(key, device.name.substringBefore(" · ")) }
            // 音量变化立即推给网页，不等 2 秒一次的状态检查
            if (key == Key.VOL_UP || key == Key.VOL_DOWN || key == Key.MUTE) Clients.broadcast()
            call.json(JSONObject().put("ok", ok).put("result", failed?.let { call.text(it) } ?: result))
        }
        // 增强模式连不上时，网页上的“重试”“用标准模式”
        post("/api/remote/retry") {
            Remote.connect()
            call.json(JSONObject())
        }
        post("/api/remote/standard") {
            Remote.setMode(Remote.Mode.STANDARD)
            call.json(JSONObject())
        }
        // 推送：先为一批文件请求电视确认（最多等 60 秒），再逐个上传；安装包自动安装，普通文件落盘到 Download/BBCast/
        post("/api/push") {
            val arr = JSONObject(call.receiveText()).getJSONArray("files")
            val files = (0 until arr.length()).map { arr.getJSONObject(it) }
                .map { Pushes.sanitizeFileName(it.getString("name")) to it.getLong("size") }
            if (files.isEmpty() || files.any { it.second <= 0 }) {
                call.json(JSONObject().put("reason", call.text(Msg(R.string.push_empty_file))), HttpStatusCode.BadRequest)
                return@post
            }
            when (val r = Pushes.request(files, call.attributes[DeviceKey])) {
                is Pushes.Request.Accepted -> call.json(JSONObject().put("ids", JSONArray(r.ids)))
                is Pushes.Request.Refused -> call.json(JSONObject().put("reason", call.text(r.reason)), HttpStatusCode.Forbidden)
            }
        }
        post("/api/push/{id}") {
            val id = call.parameters["id"]!!
            val error = withContext(Dispatchers.IO) { Pushes.receive(id, call.attributes[DeviceKey].token, call.receiveChannel()) }
            if (error == null) call.json(JSONObject()) else call.json(JSONObject().put("reason", call.text(error)), HttpStatusCode.UnprocessableEntity)
        }
        post("/api/pushes/clear") {
            Pushes.clear()
            call.json(JSONObject())
        }
        post("/api/push/{id}/cancel") {
            Pushes.cancel(call.parameters["id"]!!, call.attributes[DeviceKey].token)
            call.json(JSONObject())
        }
        post("/api/push/{id}/install") {
            call.json(JSONObject().put("result", call.text(withContext(Dispatchers.Main) { Pushes.install(call.parameters["id"]!!) })))
        }
        post("/api/push/{id}/open") {
            call.json(JSONObject().put("result", call.text(withContext(Dispatchers.Main) { Pushes.open(call.parameters["id"]!!) })))
        }
        // ok 为 false 时 result 是原因（BB Cast 不是当前输入法、电视上没有输入框），网页显示它
        post("/api/text/clear") {
            call.textResult { it.clearAll() }
        }
        post("/api/text") {
            val composing = call.request.queryParameters["composing"] == "1"
            val text = call.receiveText()
            call.textResult { it.text(text, composing) }
        }
        get("/api/apps") {
            val list = withContext(Dispatchers.IO) { Apps.listJson(ctx) }
            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.respondText(list.toString(), ContentType.Application.Json)
        }
        get("/api/apps/{pkg}/icon") {
            val pkg = call.parameters["pkg"]!!
            val png = withContext(Dispatchers.IO) { Apps.icon(ctx, pkg) }
            if (png == null) {
                call.respondText("找不到应用", status = HttpStatusCode.NotFound)
                return@get
            }
            call.response.header(HttpHeaders.CacheControl, "max-age=3600")
            call.respondBytes(png, ContentType.Image.PNG)
        }
        post("/api/apps/{pkg}/open") {
            val (ok, msg) = withContext(Dispatchers.Main) { Apps.open(ctx, call.parameters["pkg"]!!) }
            call.json(JSONObject().put("ok", ok).put("result", call.text(msg)))
        }
        post("/api/apps/{pkg}/uninstall") {
            val (ok, msg) = withContext(Dispatchers.Main) { Apps.uninstall(ctx, call.parameters["pkg"]!!) }
            call.json(JSONObject().put("ok", ok).put("result", call.text(msg)))
        }
        get("/api/screenshot") {
            val a11y = BbAccessibilityService.instance
            if (a11y == null) {
                call.respondText(call.text(Msg(R.string.a11y_off)), status = HttpStatusCode.ServiceUnavailable)
                return@get
            }
            try {
                val jpg = a11y.screenshot()
                Diag.result("截屏", "成功 ${jpg.size / 1024} KB")
                call.respondBytes(jpg, ContentType.Image.JPEG)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Diag.result("截屏", "失败：${e.message}")
                call.respondText(e.message ?: e.toString(), status = HttpStatusCode.InternalServerError)
            }
        }
    }

    companion object {
        /** 启动失败的原因（如端口被占用），正常运行时为 null；主界面据此显示整屏错误 */
        @Volatile var startError: String? = null

        /** 正在用 ADB 恢复无障碍时为 true，主界面这段时间不显示“无障碍已关闭” */
        @Volatile var restoringAccessibility = false
    }

    private suspend fun ApplicationCall.json(o: JSONObject, status: HttpStatusCode = HttpStatusCode.OK) =
        respondText(o.toString(), ContentType.Application.Json, status)

    private fun ApplicationCall.setAuthCookies(token: String, cid: String) {
        response.cookies.append(name = "bbcast_token", value = token, maxAge = 31536000L, path = "/", extensions = mapOf("SameSite" to "Lax"))
        if (cid.isNotEmpty()) {
            response.cookies.append(name = "bbcast_cid", value = cid, maxAge = 31536000L, path = "/", extensions = mapOf("SameSite" to "Lax"))
        }
    }

    /** 按网页的语言生成文字：网页每个请求都带 X-BB-Lang（web/i18n.js） */
    private fun ApplicationCall.text(msg: Msg) = msg.text(Lang.ctx(this@ServerService, Lang.of(request.headers["X-BB-Lang"])))

    private suspend fun ApplicationCall.textResult(action: (BbIme) -> Msg) {
        val result = withContext(Dispatchers.Main) {
            try {
                true to action(BbIme.instance ?: throw KeyFailed(Msg(R.string.ime_not_current)))
            } catch (e: KeyFailed) {
                false to e.msg
            }
        }
        json(JSONObject().put("ok", result.first).put("result", text(result.second)))
    }
}

/** 通过令牌校验后，当前请求所属的已授权设备 */
private val DeviceKey = AttributeKey<Auth.Device>("device")
