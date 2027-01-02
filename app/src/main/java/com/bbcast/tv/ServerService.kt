package com.bbcast.tv

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import kotlin.concurrent.thread
import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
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
import io.ktor.server.response.respondOutputStream
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.seconds
import org.json.JSONArray
import org.json.JSONObject
import java.net.BindException

/**
 * 网页服务：在 6688 端口提供局域网网页与全部接口。
 * 实际的 Ktor 引擎以进程级单例运行（见 companion），`ServerService` 只负责常规 Android TV 的前台保活；
 * 在小米 HyperOS 等拒绝后台/非系统 `startForeground()` 的电视 ROM 上，输入法（BbIme）或无障碍服务存活时
 * 可绕过前台服务限制直接在进程内按需恢复 6688 监听。
 */
class ServerService : Service() {

    override fun onBind(intent: Intent?) = null

    private fun promoteForeground() {
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("server", getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW))
            val n = Notification.Builder(this, "server").setContentTitle(getString(R.string.notif_running)).setSmallIcon(R.mipmap.ic_launcher).build()
            if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(1, n)
        } catch (e: Exception) {
            // 部分定制电视 ROM（如小米 HyperOS AppsRelaunchController）会拒绝非系统应用提升前台服务；
            // 捕获后停止 Service 外壳即可，避免崩溃，进程内网页引擎继续随输入法/无障碍/前台界面运行
            Diag.log("前台保活受限，降级为进程内运行：$e")
            stopSelf()
        }
    }

    // Android 9–11 对已在运行的服务再次调 startForegroundService 时只走 onStartCommand，仍强制要求 5 秒内调用 startForeground
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        promoteForeground()
        ensureRunning(this, tryForeground = false)
        return START_STICKY
    }

    override fun onCreate() {
        super.onCreate()
        promoteForeground()
        ensureRunning(this, tryForeground = false)
    }

    override fun onDestroy() {
        // 输入法、无障碍或主界面仍存活时保留进程内 6688 引擎，避免前台外壳被 ROM 拒绝/回收时误关网页服务
        if (BbIme.instance == null && BbAccessibilityService.instance == null && App.topActivity == null) {
            stopEngine()
        }
        super.onDestroy()
    }

    companion object {
        private val lock = Any()
        private var server: EmbeddedServer<*, *>? = null
        private var scope: CoroutineScope? = null

        /** 6688 网页引擎当前是否正在监听 */
        @Volatile var running: Boolean = false
            private set

        /** 启动失败的原因（如端口被占用），正常运行时为 null；主界面与键盘据此提示错误 */
        @Volatile var startError: String? = null
            private set

        /** 正在用 ADB 恢复无障碍时为 true，主界面这段时间不显示“无障碍已关闭” */
        @Volatile var restoringAccessibility = false

        /** 睡眠定时待机目标时间戳（毫秒，0 表示未设置） */
        @Volatile var sleepAtMs: Long = 0L
            private set
        private var sleepJob: Job? = null

        /** 设置或取消睡眠定时待机（minutes <= 0 取消） */
        fun setSleepTimer(ctx: Context, minutes: Int): Msg = synchronized(lock) {
            sleepJob?.cancel()
            sleepJob = null
            if (minutes <= 0) {
                sleepAtMs = 0L
                Clients.broadcast()
                Diag.log("已取消睡眠定时")
                return@synchronized Msg(R.string.sleep_cancelled)
            }
            val mins = minutes.coerceIn(1, 480)
            val app = ctx.applicationContext
            sleepAtMs = System.currentTimeMillis() + mins * 60_000L
            sleepJob = (scope ?: CoroutineScope(SupervisorJob() + Dispatchers.Default)).launch {
                delay(mins * 60_000L)
                synchronized(lock) {
                    sleepAtMs = 0L
                    sleepJob = null
                }
                Clients.broadcast()
                try {
                    Diag.log("睡眠定时到达，执行待机")
                    Keys.dispatch(app, Key.POWER)
                } catch (e: Exception) {
                    Diag.log("睡眠定时待机失败：$e")
                }
            }
            Clients.broadcast()
            Diag.log("已设定 $mins 分钟后自动待机")
            Msg(R.string.sleep_set, mins)
        }

        /**
         * 确保 6688 网页引擎处于运行状态（幂等、线程安全）。
         * @param tryForeground 为 true 时顺带拉起前台服务外壳用于常规电视保活；从输入法/无障碍按需恢复时传 false，
         * 避免触发小米 HyperOS `AppsRelaunchController` 对后台 `startForeground()` 的拦截。
         */
        fun ensureRunning(ctx: Context, tryForeground: Boolean = true): Boolean {
            val app = ctx.applicationContext
            startEngine(app)
            if (tryForeground && running) {
                try {
                    app.startForegroundService(Intent(app, ServerService::class.java))
                } catch (e: Exception) {
                    Diag.log("前台服务启动受限，已保持进程内运行：$e")
                }
            }
            return running
        }

        /** 显式重启网页引擎（主界面“重试”按钮使用） */
        fun restart(ctx: Context) {
            val app = ctx.applicationContext
            runCatching { app.stopService(Intent(app, ServerService::class.java)) }
            stopEngine()
            ensureRunning(app, tryForeground = true)
        }

        /** 校验浏览器 Origin 头（纵深防御）：非浏览器客户端无 Origin 放行，有 Origin 时必须同源或本机地址 */
        internal fun allowedOrigin(origin: String?, localIps: List<String>): Boolean {
            if (origin.isNullOrEmpty()) return true
            val uri = try { java.net.URI(origin) } catch (_: Exception) { return false }
            val scheme = uri.scheme?.lowercase() ?: return false
            if (scheme != "http" && scheme != "https") return false
            val host = uri.host ?: return false
            return host == "localhost" || host == "127.0.0.1" ||
                host.equals(Mdns.HOST, ignoreCase = true) || host in localIps
        }

        private fun startEngine(app: Context) = synchronized(lock) {
            if (server != null) return@synchronized
            val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                // 粘性端口：优先上次成功绑定的端口，仅被占用时依次避让至 6688 / 8866 / 8888 / 6666
                // Ktor CIO 在后台协程里绑定端口，端口被占用时异常抛在那个线程上会让整个进程崩溃，所以先用 ServerSocket 探测
                val candidates = Net.candidatePorts(Net.preferredPort(app))
                val chosen = Net.pickPort(candidates)
                    ?: throw BindException("Address already in use (${Net.PORTS.joinToString()})")
                Net.port = chosen
                Net.rememberPort(app, chosen)
                server = embeddedServer(CIO, port = chosen) {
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
                        val localIps = Net.localIps()
                        if (host != "localhost" && host != "127.0.0.1" && !host.equals(Mdns.HOST, ignoreCase = true) && host !in localIps) {
                            Diag.log("拒绝请求 $path：Host 不是本机地址")
                            call.respondText("Host 不被允许", status = HttpStatusCode.Forbidden)
                            return@intercept finish()
                        }
                        // WebSocket 握手与状态变更请求校验 Origin 白名单（防止恶意公网页面跨站连接局域网接口）
                        val origin = call.request.headers[HttpHeaders.Origin]
                        val needsOriginCheck = path == "/ws" || call.request.local.method != HttpMethod.Get
                        if (needsOriginCheck && !allowedOrigin(origin, localIps)) {
                            Diag.log("拒绝请求 $path：Origin 不被允许")
                            call.respondText("Origin 不被允许", status = HttpStatusCode.Forbidden)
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
                    routing { routes(app) }
                }.start(wait = false)
                scope = engineScope
                running = true
                startError = null
                if (chosen != Net.PORTS[0]) Diag.log("默认端口 ${Net.PORTS[0]} 被占用，已自动切换至 $chosen")
                Diag.result("网页服务", "运行中，端口 $chosen")
                restoreAccessibility(app)
                // 增强模式：开机后 IP 控制、adbd 可能比 BB Cast 晚起来，连不上时重试 2 分钟
                Remote.connect(attempts = 8)
                Peers.start(app)
                Mdns.start(app)
                // 输入法、无障碍这类系统设置没有统一的变化通知，每 2 秒比较一次，变了就推给所有网页。
                // 局域网里的电视列表也在状态里；电视名或 IP 变了顺带重新注册局域网广播
                engineScope.launch {
                    var last: TvState? = null
                    var crashedRestoreTried = false
                    while (isActive) {
                        try {
                            if (Setup.accessibilityServiceActive(app)) crashedRestoreTried = false
                            else if (Setup.accessibilityCrashed(app) && !crashedRestoreTried) {
                                crashedRestoreTried = true
                                restoreAccessibility(app)
                            }
                            Peers.advertise(TvState.tvName(app), Net.ip())
                            val now = TvState.read(app)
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
                engineScope.cancel()
                running = false
                // 端口被占用等：直接报错，不自动换端口
                startError = e.toString()
                Diag.result("网页服务", "启动失败：$e")
            }
        }

        private fun stopEngine() = synchronized(lock) {
            sleepJob?.cancel()
            sleepJob = null
            sleepAtMs = 0L
            scope?.cancel()
            scope = null
            if (server != null) {
                Peers.stop()
                Mdns.stop()
                server?.stop(500, 1000)
                server = null
            }
            running = false
        }

        /** 无障碍被关掉（如强行停止）或进入 Crashed 未连接状态且调试已打开时，仅在 BB Cast 自身界面处在前台时用本机 ADB 自动恢复（避免在外部 App 调键盘时弹出“允许 USB 调试吗？”打扰用户） */
        private fun restoreAccessibility(app: Context) {
            if (App.topActivity == null) return
            if (Setup.accessibilityOn(app) || restoringAccessibility) return
            // 从没开启过（刚装好）不算“被关掉”，交给首次引导；否则第一次打开就会弹 ADB 授权框（模拟器实测）
            if (!app.getSharedPreferences("bbcast", Context.MODE_PRIVATE).getBoolean("accessibilityEver", false)) return
            if (Settings.Global.getInt(app.contentResolver, Settings.Global.ADB_ENABLED, 0) != 1) {
                Diag.result("自动恢复无障碍", "无障碍未连接，调试未打开，需要手动开启")
                return
            }
            restoringAccessibility = true
            thread {
                try {
                    Diag.result("自动恢复无障碍", Adb.enableAccessibility(app))
                } catch (e: Exception) {
                    Diag.result("自动恢复无障碍", "失败：$e")
                } finally {
                    restoringAccessibility = false
                }
            }
        }

        private fun io.ktor.server.routing.Routing.routes(ctx: Context) {

        get("/") {
            call.response.header(HttpHeaders.CacheControl, "no-cache")
            call.respondBytes(ctx.assets.open("web/index.html").use { it.readBytes() }, ContentType.Text.Html)
        }
        // 网页用到的静态文件（assets/web/ 下），文件名只允许字母数字和 . _ -，不能跳出这个目录
        get("/web/{file}") {
            val file = call.parameters["file"]!!
            if (!file.matches(Regex("[A-Za-z0-9._-]+")) || file !in ctx.assets.list("web")!!) {
                call.respondText("找不到 $file", status = HttpStatusCode.NotFound)
                return@get
            }
            call.response.header(HttpHeaders.CacheControl, "no-cache")
            call.respondBytes(ctx.assets.open("web/$file").use { it.readBytes() }, ContentType.defaultForFileExtension(file.substringAfterLast('.')))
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
            if (token == null) call.json(JSONObject().put("reason", call.text(ctx, Msg(R.string.pair_qr_expired))), HttpStatusCode.Forbidden)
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
                is Auth.Approval.Refused -> call.json(JSONObject().put("reason", call.text(ctx, r.reason)).put("denied", r.reason.id == R.string.pair_denied), HttpStatusCode.Forbidden)
            }
        }
        // 网页打开时用它确认本地保存或 Cookie 里的令牌是否还有效（设备可能已被移除），顺带回传 token 与权限供网页使用
        get("/api/whoami") {
            val d = call.attributes[DeviceKey]
            call.json(JSONObject().put("name", d.name).put("token", d.token).put("canInstall", d.canInstall))
        }
        post("/api/sleep") {
            val raw = call.receiveText().trim()
            val mins = call.request.queryParameters["minutes"]?.toIntOrNull()
                ?: if (raw.startsWith("{")) runCatching { JSONObject(raw).optInt("minutes", 0) }.getOrDefault(0) else 0
            val msg = setSleepTimer(ctx, mins)
            call.json(JSONObject().put("ok", true).put("sleepAt", sleepAtMs).put("result", call.text(ctx, msg)))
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
            call.json(JSONObject().put("ok", ok).put("result", failed?.let { call.text(ctx, it) } ?: result))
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
            if (!call.requireInstall(ctx)) return@post
            val arr = JSONObject(call.receiveText()).getJSONArray("files")
            val files = (0 until arr.length()).map { arr.getJSONObject(it) }
                .map { Pushes.sanitizeFileName(it.getString("name")) to it.getLong("size") }
            if (files.isEmpty() || files.any { it.second <= 0 }) {
                call.json(JSONObject().put("reason", call.text(ctx, Msg(R.string.push_empty_file))), HttpStatusCode.BadRequest)
                return@post
            }
            when (val r = Pushes.request(files, call.attributes[DeviceKey])) {
                is Pushes.Request.Accepted -> call.json(JSONObject().put("ids", JSONArray(r.ids)))
                is Pushes.Request.Refused -> call.json(JSONObject().put("reason", call.text(ctx, r.reason)), HttpStatusCode.Forbidden)
            }
        }
        post("/api/push/{id}") {
            if (!call.requireInstall(ctx)) return@post
            val id = call.parameters["id"]!!
            val error = withContext(Dispatchers.IO) { Pushes.receive(id, call.attributes[DeviceKey].token, call.receiveChannel()) }
            if (error == null) call.json(JSONObject()) else call.json(JSONObject().put("reason", call.text(ctx, error)), HttpStatusCode.UnprocessableEntity)
        }
        post("/api/pushes/clear") {
            if (!call.requireInstall(ctx)) return@post
            Pushes.clear()
            call.json(JSONObject())
        }
        post("/api/push/{id}/cancel") {
            Pushes.cancel(call.parameters["id"]!!, call.attributes[DeviceKey].token)
            call.json(JSONObject())
        }
        post("/api/push/{id}/install") {
            call.json(JSONObject().put("result", call.text(ctx, withContext(Dispatchers.Main) { Pushes.install(call.parameters["id"]!!) })))
        }
        post("/api/push/{id}/open") {
            call.json(JSONObject().put("result", call.text(ctx, withContext(Dispatchers.Main) { Pushes.open(call.parameters["id"]!!) })))
        }
        // ok 为 false 时 result 是原因（BB Cast 不是当前输入法、电视上没有输入框），网页显示它
        post("/api/text/clear") {
            call.textResult(ctx) { it.clearAll() }
        }
        post("/api/text") {
            val composing = call.request.queryParameters["composing"] == "1"
            val text = call.receiveText()
            call.textResult(ctx) { it.text(text, composing) }
        }
        post("/api/open-url") {
            val url = JSONObject(call.receiveText()).optString("url", "").trim()
            if (Pushes.isPackageUrl(url)) {
                if (!call.requireInstall(ctx)) return@post
                val (ok, msg) = Pushes.downloadUrl(url, call.attributes[DeviceKey])
                call.json(JSONObject().put("ok", ok).put("mode", "download").put("result", call.text(ctx, msg)),
                    if (ok) HttpStatusCode.OK else HttpStatusCode.BadRequest)
            } else {
                val (ok, msg) = withContext(Dispatchers.Main) { Apps.openUrl(ctx, url) }
                call.json(JSONObject().put("ok", ok).put("mode", "open").put("result", call.text(ctx, msg)),
                    if (ok) HttpStatusCode.OK else HttpStatusCode.BadRequest)
            }
        }
        get("/api/files") {
            val list = withContext(Dispatchers.IO) { PushFiles.listJson(ctx) }
            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.respondText(list.toString(), ContentType.Application.Json)
        }
        post("/api/files/open") {
            val id = JSONObject(call.receiveText()).optString("id", "")
            val (ok, msg) = withContext(Dispatchers.Main) { PushFiles.open(ctx, id) }
            call.json(JSONObject().put("ok", ok).put("result", call.text(ctx, msg)))
        }
        delete("/api/files") {
            if (!call.requireInstall(ctx)) return@delete
            val id = call.request.queryParameters["id"].orEmpty()
            val (ok, msg) = withContext(Dispatchers.IO) { PushFiles.delete(ctx, id) }
            call.json(JSONObject().put("ok", ok).put("result", call.text(ctx, msg)))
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
            call.json(JSONObject().put("ok", ok).put("result", call.text(ctx, msg)))
        }
        post("/api/apps/{pkg}/uninstall") {
            if (!call.requireInstall(ctx)) return@post
            val (ok, msg) = withContext(Dispatchers.Main) { Apps.uninstall(ctx, call.parameters["pkg"]!!) }
            call.json(JSONObject().put("ok", ok).put("result", call.text(ctx, msg)))
        }
        post("/api/apps/{pkg}/stop") {
            if (!call.requireInstall(ctx)) return@post
            val (ok, msg) = withContext(Dispatchers.IO) { Apps.forceStop(ctx, call.parameters["pkg"]!!) }
            call.json(JSONObject().put("ok", ok).put("result", call.text(ctx, msg)))
        }
        post("/api/apps/{pkg}/clear") {
            if (!call.requireInstall(ctx)) return@post
            val (ok, msg) = withContext(Dispatchers.IO) { Apps.clearData(ctx, call.parameters["pkg"]!!) }
            call.json(JSONObject().put("ok", ok).put("result", call.text(ctx, msg)))
        }
        get("/api/apps/{pkg}/export") {
            val spec = withContext(Dispatchers.IO) { Apps.exportSpec(ctx, call.parameters["pkg"]!!) }
            if (spec == null) {
                call.respondText(call.text(ctx, Msg(R.string.apps_not_found)), status = HttpStatusCode.NotFound)
                return@get
            }
            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.response.header(HttpHeaders.ContentDisposition, ContentDisposition.Attachment.withParameter("filename", spec.fileName).toString())
            call.respondOutputStream(ContentType.parse(spec.contentType)) {
                spec.writeTo(this)
            }
        }
        post("/api/apps/{pkg}/send") {
            if (!call.requireInstall(ctx)) return@post
            val peerUrl = JSONObject(call.receiveText()).optString("peerUrl", "")
            val (ok, msg) = withContext(Dispatchers.IO) { Apps.sendToPeer(ctx, call.parameters["pkg"]!!, peerUrl) }
            call.json(JSONObject().put("ok", ok).put("result", call.text(ctx, msg)))
        }
        get("/api/screenshot") {
            val a11y = BbAccessibilityService.instance
            if (a11y == null) {
                call.respondText(call.text(ctx, Msg(R.string.a11y_off)), status = HttpStatusCode.ServiceUnavailable)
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

        private suspend fun ApplicationCall.json(o: JSONObject, status: HttpStatusCode = HttpStatusCode.OK) =
            respondText(o.toString(), ContentType.Application.Json, status)

        private suspend fun ApplicationCall.requireInstall(ctx: Context): Boolean {
            if (attributes[DeviceKey].canInstall) return true
            val reason = text(ctx, Msg(R.string.guest_no_install))
            json(JSONObject().put("ok", false).put("reason", reason).put("result", reason), HttpStatusCode.Forbidden)
            return false
        }

        private fun ApplicationCall.setAuthCookies(token: String, cid: String) {
            response.cookies.append(name = "bbcast_token", value = token, maxAge = 31536000L, path = "/", extensions = mapOf("SameSite" to "Lax"))
            if (cid.isNotEmpty()) {
                response.cookies.append(name = "bbcast_cid", value = cid, maxAge = 31536000L, path = "/", extensions = mapOf("SameSite" to "Lax"))
            }
        }

        /** 按网页的语言生成文字：网页每个请求都带 X-BB-Lang（web/i18n.js） */
        private fun ApplicationCall.text(ctx: Context, msg: Msg) = msg.text(Lang.ctx(ctx, Lang.of(request.headers["X-BB-Lang"])))

        private suspend fun ApplicationCall.textResult(ctx: Context, action: (BbIme) -> Msg) {
            val result = withContext(Dispatchers.Main) {
                try {
                    true to action(BbIme.instance ?: throw KeyFailed(Msg(R.string.ime_not_current)))
                } catch (e: KeyFailed) {
                    false to e.msg
                }
            }
            json(JSONObject().put("ok", result.first).put("result", text(ctx, result.second)))
        }
    }
}

/** 通过令牌校验后，当前请求所属的已授权设备 */
private val DeviceKey = AttributeKey<Auth.Device>("device")
