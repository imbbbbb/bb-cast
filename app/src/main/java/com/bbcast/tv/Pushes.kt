package com.bbcast.tv

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/**
 * 推送 APK：网页先为一批文件请求确认 → 电视弹窗“接收并安装” → 网页逐个上传，边收边写到缓存文件 →
 * 读出包名和版本 → 交给系统安装（PackageInstaller），系统弹出安装确认 → 记录结果。
 * 记录保存在 files/pushes.json，主界面和网页都显示它。
 */
object Pushes {
    /** WAITING：已写进安装会话，排队等系统确认；INSTALLING：已提交，等系统安装确认页的结果 */
    enum class Status { CONFIRMING, QUEUED, UPLOADING, WAITING, INSTALLING, INSTALLED, FAILED }

    /**
     * 记录上能做的操作：OPEN 打开已安装的应用；NO_LAUNCHER 已安装但没有桌面入口，“打开”置灰；
     * INSTALL 系统安装确认页被关掉了，可以重新调出确认页
     */
    enum class Action { NONE, OPEN, NO_LAUNCHER, INSTALL }

    private class Push(
        val id: String, val name: String, val size: Long, val from: String, val time: Long,
        var status: Status, var note: Msg = NO_NOTE,
        var pkg: String = "", var version: Long = 0, var session: Int = -1,
        /** 确认时的设备令牌，只在内存里：只有这台设备能上传这一条 */
        var token: String = "",
        @Volatile var received: Long = 0,
    )

    /** 网页和主界面看到的一条记录；TvState 靠 data class 的相等判断有没有变化 */
    data class View(val id: String, val name: String, val size: Long, val from: String, val time: Long, val status: Status, val note: String, val action: Action) {
        fun json(): JSONObject = JSONObject().put("id", id).put("name", name).put("size", size).put("from", from).put("time", time)
            .put("status", status.name).put("note", note).put("action", action.name)
    }

    sealed class Request {
        data class Accepted(val ids: List<String>) : Request()
        data class Refused(val reason: Msg) : Request()
    }

    private lateinit var app: Context
    private val NO_NOTE = Msg(R.string.raw, "")

    /**
     * 备注存文案的资源名和参数（资源名在不同版本之间稳定），读出来按当前语言显示；存下来的备注参数都是 %s。
     * 0.13.0 及以前的记录只有中文的 note，原样显示（用户数据迁移）
     */
    private fun loadNote(o: JSONObject): Msg {
        if (!o.has("noteKey")) return Msg(R.string.raw, o.getString("note"))
        val args = o.getJSONArray("noteArgs").let { a -> Array<Any>(a.length()) { a.getString(it) } }
        return Msg(app.resources.getIdentifier(o.getString("noteKey"), "string", app.packageName), *args)
    }
    private lateinit var file: File
    private lateinit var dir: File
    /** 最新的在前，最多保留 50 条 */
    private val list = ArrayList<Push>()
    /** 同一时间只弹一个接收确认 */
    private var confirming = false

    @Synchronized
    fun init(ctx: Context) {
        app = ctx.applicationContext
        file = File(ctx.filesDir, "pushes.json")
        dir = File(ctx.cacheDir, "push").apply { mkdirs() }
        // 上次进程退出时没传完的临时文件
        dir.listFiles()!!.forEach { it.delete() }
        if (!file.exists()) return
        val arr = JSONArray(file.readText())
        val installer = ctx.packageManager.packageInstaller
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val p = Push(o.getString("id"), o.getString("name"), o.getLong("size"), o.getString("from"), o.getLong("time"),
                Status.valueOf(o.getString("status")), loadNote(o), o.getString("pkg"), o.getLong("version"), o.getInt("session"))
            when (p.status) {
                // 进程退出（电视重启、BB Cast 被强行停止）时还没传完，不能一直停在“推送中”
                Status.CONFIRMING, Status.QUEUED, Status.UPLOADING -> fail(p, Msg(R.string.push_interrupted))
                // 安装 BB Cast 自己时，进程会在安装过程中被结束；重新启动后按已安装的版本判断结果
                Status.WAITING, Status.INSTALLING -> try {
                    when {
                        installer.getSessionInfo(p.session) == null ->
                            if (installedVersion(p.pkg) == p.version) succeed(p) else fail(p, Msg(R.string.push_install_unfinished))
                        // 已提交、用户还没在系统安装确认页上选择：确认页的 Intent 随进程丢了，没法再弹出，放弃这次安装，否则后面的都排不上
                        p.status == Status.INSTALLING -> {
                            installer.abandonSession(p.session)
                            fail(p, Msg(R.string.push_install_unfinished))
                        }
                    }
                } catch (e: Exception) {
                    Diag.log("清理残留安装会话 ${p.name} 失败：$e")
                    fail(p, Msg(R.string.push_install_unfinished))
                }
                else -> {}
            }
            list.add(p)
        }
        save()
        if (list.any { it.status == Status.WAITING }) commitNext()
    }

    /** 最新的 20 条，附带“能否打开”；备注按 ctx 的语言 */
    @Synchronized
    fun views(ctx: Context): List<View> = list.take(20).map { p ->
        var note = p.note
        var action = Action.NONE
        when (p.status) {
            Status.UPLOADING -> note = Msg(R.string.push_uploading, (p.received * 100 / p.size).toInt())
            Status.INSTALLING -> if (p.session in confirms) action = Action.INSTALL
            Status.INSTALLED -> when {
                installedVersion(p.pkg) == null -> note = Msg(R.string.push_uninstalled)
                launchIntent(p.pkg) == null -> { action = Action.NO_LAUNCHER; note = Msg(R.string.push_no_launcher) }
                else -> action = Action.OPEN
            }
            else -> {}
        }
        View(p.id, p.name, p.size, p.from, p.time, p.status, note.text(ctx), action)
    }

    /** 为一批文件请求电视确认，最多等 60 秒（倒计时在弹窗里）。files：文件名 → 大小 */
    suspend fun request(files: List<Pair<String, Long>>, device: Auth.Device): Request {
        val total = files.sumOf { it.second }
        // 先写到缓存，再复制进安装会话，最多同时占两份空间
        val free = dir.usableSpace
        if (free < total * 2) return Request.Refused(Msg(R.string.push_no_space, Ui.mb(total * 2), Ui.mb(free)))
        val a11y: BbAccessibilityService
        val batch: List<Push>
        synchronized(this) {
            // 推送前要在电视上确认，弹不出确认就不接收
            a11y = BbAccessibilityService.instance ?: return Request.Refused(Msg(R.string.push_paused_a11y))
            if (confirming) return Request.Refused(Msg(R.string.push_busy))
            confirming = true
            val now = System.currentTimeMillis()
            batch = files.map { (name, size) -> Push(UUID.randomUUID().toString(), name, size, device.name, now, Status.CONFIRMING, Msg(R.string.push_waiting_tv), token = device.token) }
            list.addAll(0, batch.reversed())
            changed()
        }
        var accepted: Boolean? = null
        try {
            val ctx = Lang.ctx(app, Lang.app(app))
            val title = if (files.size == 1) ctx.getString(R.string.push_prompt_one, files[0].first) else ctx.getString(R.string.push_prompt_many, files.size)
            accepted = a11y.prompt(R.drawable.ic_pkg, Ui.INDIGO, title, ctx.getString(R.string.push_prompt_sub, Ui.mb(total), device.name),
                ctx.getString(R.string.push_prompt_accept))
        } finally {
            synchronized(this) {
                confirming = false
                if (accepted == null) {
                    batch.forEach { fail(it, Msg(R.string.push_interrupted)) }
                    changed()
                }
            }
        }
        if (accepted == null) return Request.Refused(Msg(R.string.push_paused_a11y))
        synchronized(this) {
            batch.forEach { if (accepted) { it.status = Status.QUEUED; it.note = Msg(R.string.push_queued) } else fail(it, Msg(R.string.push_refused)) }
            changed()
        }
        Diag.log("推送 ${files.size} 个文件（${device.name}）：${if (accepted) "电视已接收" else "电视已拒绝"}")
        return if (accepted) Request.Accepted(batch.map { it.id }) else Request.Refused(Msg(R.string.push_refused))
    }

    /** 接收一个已确认文件的内容并交给系统安装；返回 null 表示已提交安装，否则是失败原因 */
    suspend fun receive(id: String, token: String, input: ByteReadChannel): Msg? {
        val p = synchronized(this) {
            val p = list.firstOrNull { it.id == id && it.token == token && it.status == Status.QUEUED } ?: return Msg(R.string.push_not_confirmed)
            p.status = Status.UPLOADING
            changed()
            p
        }
        // 按记录 id 命名，网页传来的文件名不参与路径
        val f = File(dir, "$id.apk")
        try {
            try {
                // 边收边写，不把整个文件读进内存
                f.outputStream().use { out ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        // 手机断了 Wi-Fi 时连接不会关闭，读会一直等下去；30 秒没收到数据就算传输中断
                        val n = withTimeoutOrNull(30_000) { input.readAvailable(buf, 0, buf.size) } ?: throw IOException("30 秒没有收到数据")
                        if (n < 0) break
                        out.write(buf, 0, n)
                        p.received += n
                        if (p.received > p.size) throw IOException("超过声明的大小")
                    }
                }
                if (p.received != p.size) throw IOException("只收到 ${p.received} / ${p.size} 字节")
            } catch (e: IOException) {
                Diag.log("接收 ${p.name} 失败：$e")
                return finish(p, Msg(if (e.message.orEmpty().contains("ENOSPC")) R.string.push_storage_full else R.string.push_interrupted))
            }
            val info = app.packageManager.getPackageArchiveInfo(f.path, 0) ?: return finish(p, Msg(R.string.push_not_apk))
            p.pkg = info.packageName
            p.version = info.longVersionCode
            try {
                install(p, f)
            } catch (e: IOException) {
                Diag.log("提交安装 ${p.name} 失败：$e")
                return finish(p, if (e.message.orEmpty().contains("ENOSPC")) Msg(R.string.push_storage_full) else Msg(R.string.push_install_failed, "${e.message}"))
            }
            Diag.log("已接收 ${p.name}（${p.pkg} ${info.versionName}），交给系统安装")
            return null
        } finally {
            // 安装会话里已有一份，缓存文件不再需要
            f.delete()
        }
    }

    private fun finish(p: Push, reason: Msg): Msg {
        Diag.log("推送 ${p.name} 失败：${Lang.log(reason)}")
        synchronized(this) {
            // 网页先点了“取消”，保留“已取消”
            if (p.status != Status.FAILED) fail(p, reason)
            changed()
        }
        return reason
    }

    /**
     * 本机已有的安装包（在线升级下载并校验过的）：记一条推送记录，走同样的安装流程，
     * 安装确认、失败原因（签名冲突等）、升级自己后的结果判断都和推送一样。调用方在后台线程
     */
    fun installLocal(f: File, name: String, from: String) {
        val info = app.packageManager.getPackageArchiveInfo(f.path, 0)!!
        val p = Push(UUID.randomUUID().toString(), name, f.length(), from, System.currentTimeMillis(), Status.UPLOADING,
            pkg = info.packageName, version = info.longVersionCode)
        synchronized(this) {
            list.add(0, p)
            changed()
        }
        try {
            install(p, f)
        } catch (e: IOException) {
            Diag.log("提交安装 $name 失败：$e")
            finish(p, if (e.message.orEmpty().contains("ENOSPC")) Msg(R.string.push_storage_full) else Msg(R.string.push_install_failed, "${e.message}"))
        } finally {
            f.delete()
        }
    }

    private fun install(p: Push, f: File) {
        val installer = app.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(p.pkg)
            setSize(f.length())
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { s -> s.openWrite("base.apk", 0, f.length()).use { out -> f.inputStream().use { it.copyTo(out) } } }
        synchronized(this) {
            p.session = id
            p.status = Status.WAITING
            p.note = Msg(R.string.push_waiting_install_queue)
            commitNext()
        }
    }

    /**
     * 同一时间只让系统确认一个安装：两个会话同时提交时，系统安装确认页只弹出一个，另一个一直等不到结果（模拟器实测）。
     * 上一个有了结果再提交下一个。
     */
    private fun commitNext() {
        var installing = list.firstOrNull { it.status == Status.INSTALLING }
        while (installing == null) {
            val next = list.lastOrNull { it.status == Status.WAITING } ?: break
            try {
                val pending = PendingIntent.getBroadcast(app, next.session, Intent(app, InstallReceiver::class.java), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                app.packageManager.packageInstaller.openSession(next.session).use { it.commit(pending.intentSender) }
                next.status = Status.INSTALLING
                next.note = Msg(R.string.push_waiting_confirm)
                installing = next
            } catch (e: Exception) {
                Diag.log("提交等待中的安装会话 ${next.name} 失败：$e")
                fail(next, Msg(R.string.push_install_unfinished))
            }
        }
        // 用户在安装确认页按了主页键：系统不会回传结果，后面的一直排着（模拟器实测）。有新的排上来时把那个确认页再弹出来
        val hasWaiting = list.any { it.status == Status.WAITING }
        val confirm = installing?.let { confirms[it.session] }
        if (hasWaiting && confirm != null && BbAccessibilityService.instance?.foregroundPackage?.contains("packageinstaller") != true) {
            Diag.log("${installing.name} 的安装确认页已被关掉，重新弹出")
            app.startActivity(confirm)
        }
        changed()
    }

    /** 记录上的“安装”：把被关掉的系统安装确认页再弹出来 */
    @Synchronized
    fun install(id: String): Msg {
        val p = list.firstOrNull { it.id == id && it.status == Status.INSTALLING } ?: return Msg(R.string.push_not_waiting)
        val confirm = confirms[p.session] ?: return Msg(R.string.push_confirm_expired)
        app.startActivity(confirm)
        Diag.log("重新弹出 ${p.name} 的安装确认页")
        return Msg(R.string.push_confirm_shown)
    }

    /** 系统安装确认页的 Intent，按会话保存，被关掉时可以再弹出来 */
    private val confirms = HashMap<Int, Intent>()

    @Synchronized
    fun confirm(session: Int, intent: Intent) {
        confirms[session] = intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        app.startActivity(intent)
    }

    /** 系统安装器回传的结果 */
    @Synchronized
    fun onResult(session: Int, status: Int, message: String?) {
        confirms.remove(session)
        val p = list.firstOrNull { it.session == session } ?: return
        // 先按原始信息判断：版本更旧时 Android 13 返回的是 STATUS_FAILURE_INVALID（模拟器实测）
        val m = message.orEmpty()
        if (status == PackageInstaller.STATUS_SUCCESS) succeed(p) else fail(p, when {
            "DOWNGRADE" in m -> Msg(R.string.push_downgrade)
            // BB Cast 重启后放弃了没确认的安装（见 init），不是用户取消的
            "abandoned" in m -> Msg(R.string.push_install_unfinished)
            "UPDATE_INCOMPATIBLE" in m || "SIGNATURE" in m -> Msg(R.string.push_signature)
            "INSUFFICIENT_STORAGE" in m || status == PackageInstaller.STATUS_FAILURE_STORAGE -> Msg(R.string.push_storage_full)
            // Play 保护机制拒绝时系统给的也是 STATUS_FAILURE_ABORTED，不认出来就会显示成“已取消安装”（模拟器实测推送 BB Cast 自己）
            "VERIFICATION_FAILURE" in m -> Msg(R.string.push_play_protect)
            status == PackageInstaller.STATUS_FAILURE_ABORTED -> Msg(R.string.push_cancelled_install)
            status == PackageInstaller.STATUS_FAILURE_BLOCKED -> Msg(R.string.push_blocked)
            status == PackageInstaller.STATUS_FAILURE_CONFLICT -> Msg(R.string.push_conflict)
            status == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> Msg(R.string.push_incompatible)
            status == PackageInstaller.STATUS_FAILURE_INVALID -> Msg(R.string.push_invalid)
            else -> Msg(R.string.push_install_failed, "$message")
        })
        Diag.log("安装结果 ${p.name}：${if (p.status == Status.INSTALLED) "已安装" else Lang.log(p.note)}（$message）")
        commitNext()
    }

    /** 网页取消：排队中的直接取消；正在传的由网页断开连接，receive 里会保留“已取消” */
    @Synchronized
    fun cancel(id: String, token: String) {
        val p = list.firstOrNull { it.id == id && it.token == token } ?: return
        if (p.status == Status.QUEUED || p.status == Status.UPLOADING || p.note == Msg(R.string.push_interrupted)) {
            fail(p, Msg(R.string.push_cancelled))
            changed()
        }
    }

    /** 清除已结束的推送记录；正在确认、传输、安装的保留，安装包本来就不留 */
    @Synchronized
    fun clear() {
        list.removeAll { it.status == Status.INSTALLED || it.status == Status.FAILED }
        Diag.log("已清除推送记录，剩 ${list.size} 条进行中")
        changed()
    }

    /** 某台设备的页面全部关闭后，它还没开始传的文件不会再来了 */
    @Synchronized
    fun deviceGone(token: String) {
        val left = list.filter { it.token == token && it.status == Status.QUEUED }
        if (left.isEmpty()) return
        left.forEach { fail(it, Msg(R.string.push_page_closed)) }
        changed()
    }

    /** 打开推送记录里已安装的应用；返回结果文字 */
    fun open(id: String): Msg {
        val pkg = synchronized(this) { list.firstOrNull { it.id == id && it.status == Status.INSTALLED }?.pkg } ?: return Msg(R.string.push_no_record)
        val intent = launchIntent(pkg) ?: return Msg(R.string.push_no_launcher)
        // 无障碍服务被系统绑定着，后台服务可以直接启动 Activity
        app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Diag.log("已打开 $pkg")
        return Msg(R.string.push_opened)
    }

    private fun launchIntent(pkg: String): Intent? =
        app.packageManager.getLeanbackLaunchIntentForPackage(pkg) ?: app.packageManager.getLaunchIntentForPackage(pkg)

    private fun installedVersion(pkg: String): Long? = try {
        app.packageManager.getPackageInfo(pkg, 0).longVersionCode
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    private fun succeed(p: Push) {
        p.status = Status.INSTALLED
        p.note = NO_NOTE
    }

    private fun fail(p: Push, reason: Msg) {
        p.status = Status.FAILED
        p.note = reason
    }

    /** 保存，并立即推给网页（进度百分比靠 2 秒一次的状态检查推送） */
    private fun changed() {
        save()
        Clients.broadcast()
    }

    private fun save() {
        while (list.size > 50) list.removeAt(list.size - 1)
        file.writeText(JSONArray(list.map {
            JSONObject().put("id", it.id).put("name", it.name).put("size", it.size).put("from", it.from).put("time", it.time)
                .put("status", it.status.name).put("noteKey", app.resources.getResourceEntryName(it.note.id))
                .put("noteArgs", JSONArray(it.note.args.map { a -> a.toString() })).put("pkg", it.pkg).put("version", it.version).put("session", it.session)
        }).toString())
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val session = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status != PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Pushes.onResult(session, status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
            return
        }
        @Suppress("DEPRECATION")
        val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        Pushes.confirm(session, confirm)
        // 安装确认页没弹出来时，记录会一直停在“等待安装确认”；2 秒后看一眼前台，记进日志便于排查
        Handler(Looper.getMainLooper()).postDelayed({
            Diag.log("安装确认页：前台 ${BbAccessibilityService.instance?.foregroundPackage ?: "未知（无障碍未开启）"}")
        }, 2000)
    }
}
