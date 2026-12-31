package com.bbcast.tv

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.StatFs
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.zip.ZipFile

/**
 * 推送安装包与文件：网页先为一批项目请求确认 → 电视弹窗确认 → 网页逐个流式上传 →
 * 单 APK / 分包（.apks/.xapk/.apkm）交给系统安装（单 APK 在缺失 CONFIRM_INSTALL 的定制 ROM 自动回退 ACTION_VIEW），
 * 普通文件流式保存到 Download/BBCast/ → 记录结果。
 * 记录保存在 files/pushes.json，主界面和网页都显示它。
 */
object Pushes {
    private const val ACTION_CONFIRM_INSTALL = "android.content.pm.action.CONFIRM_INSTALL"

    enum class Kind { APK, SPLIT, FILE }

    /** WAITING：已收完排队等安装；INSTALLING：已拉起系统安装确认页，等待结果；SAVED：普通文件已保存到下载目录 */
    enum class Status { CONFIRMING, QUEUED, UPLOADING, WAITING, INSTALLING, INSTALLED, SAVED, FAILED }

    /**
     * 记录上能做的操作：OPEN 打开已安装的应用；NO_LAUNCHER 已安装但没有桌面入口，“打开”置灰；
     * INSTALL 系统安装确认页被关掉了，可以重新调出确认页
     */
    enum class Action { NONE, OPEN, NO_LAUNCHER, INSTALL }

    internal data class SplitPart(val entryName: String, val abis: List<String>, val file: File? = null)

    internal sealed class SplitPlan {
        data class Ready(val parts: List<SplitPart>) : SplitPlan()
        data class Failed(val reason: Msg) : SplitPlan()
    }

    private class Push(
        val id: String, val name: String, val size: Long, val from: String, val time: Long,
        var status: Status, var note: Msg = NO_NOTE,
        var pkg: String = "", var version: Long = 0, var session: Int = -1,
        var kind: Kind = Kind.APK,
        /** 确认时的设备令牌，只在内存里：只有这台设备能上传这一条 */
        var token: String = "",
        @Volatile var received: Long = 0,
        /** ACTION_VIEW 回退安装启动前该包的 lastUpdateTime（未安装为 -1），用于区分同版本覆盖安装与点击取消 */
        var beforeUpdate: Long = -1,
        var viewShownAt: Long = 0,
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
    /** 运行期发现系统 CONFIRM_INSTALL 无法启动时置 true，后续直接走 ACTION_VIEW 回退 */
    @Volatile private var sessionConfirmBroken = false
    @Volatile internal var bridge: InstallBridgeActivity? = null

    // 电视管家或系统清理可能在运行期删掉空的 cache/push 子目录；不存在的路径调 File.usableSpace 会返回 0 导致误报“剩余 0 KB”
    private fun ensureDir(): File = dir.apply { mkdirs() }

    private fun freeBytes(): Long = StatFs((if (ensureDir().exists()) dir else app.filesDir).path).availableBytes

    private fun apkFile(id: String) = File(ensureDir(), "$id.apk")

    private fun splitDir(id: String) = File(ensureDir(), id)

    private fun cleanupFiles(id: String) {
        apkFile(id).delete()
        splitDir(id).deleteRecursively()
    }

    private val WECHAT_SUFFIX_RE = Regex("(\\.(?:apk|apks|xapk|apkm))(?:\\.\\d+|\\(\\d+\\))+$", RegexOption.IGNORE_CASE)
    private val UNSAFE_NAME_RE = Regex("[\\u0000-\\u001f\\u007f:*?\"<>|]")

    /** 清洗网页传入的文件名（去除路径段、非法字符、前导点，并还原微信附加的数字后缀） */
    internal fun sanitizeFileName(raw: String): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\')
            .replace(UNSAFE_NAME_RE, "_")
            .trim()
            .trimStart('.')
            .trim()
        if (base.isEmpty()) return "file"
        return base.replace(WECHAT_SUFFIX_RE, "$1")
    }

    internal fun classify(name: String): Kind = when {
        name.endsWith(".apk", ignoreCase = true) -> Kind.APK
        name.endsWith(".apks", ignoreCase = true) ||
            name.endsWith(".xapk", ignoreCase = true) ||
            name.endsWith(".apkm", ignoreCase = true) -> Kind.SPLIT
        else -> Kind.FILE
    }

    /**
     * 筛选分包（.apks/.xapk/.apkm）内应安装的子 APK：
     * - 无原生库子包（base、语言、分辨率、功能分包）全部保留；
     * - 有原生库子包按电视 Build.SUPPORTED_ABIS 优先级仅保留最匹配架构的一组，防止通用合包同时塞入 64/32 位导致系统拒装；
     * - 全部原生子包均不匹配时返回明确位数/架构错误。
     */
    internal fun selectSplits(parts: List<SplitPart>, tvAbis: List<String>): SplitPlan {
        if (parts.isEmpty()) return SplitPlan.Failed(Msg(R.string.push_split_empty))
        val neutral = parts.filter { it.abis.isEmpty() }
        val nativeParts = parts.filter { it.abis.isNotEmpty() }
        if (nativeParts.isEmpty()) return SplitPlan.Ready(parts)
        val matching = nativeParts.filter { part -> part.abis.any { it in tvAbis } }
        if (matching.isEmpty()) {
            val allAbis = KNOWN_ABIS.filter { abi -> nativeParts.any { abi in it.abis } }
            return SplitPlan.Failed(checkAbi(allAbis, tvAbis) ?: Msg(R.string.push_incompatible))
        }
        val bestAbi = tvAbis.first { abi -> matching.any { abi in it.abis } }
        val selectedNative = matching.filter { bestAbi in it.abis }
        return SplitPlan.Ready(neutral + selectedNative)
    }

    @Synchronized
    internal fun displayName(fileName: String): String =
        list.firstOrNull { "${it.id}.apk" == fileName }?.name ?: fileName

    private val KNOWN_ABIS = listOf("arm64-v8a", "armeabi-v7a", "armeabi", "x86_64", "x86", "mips64", "mips", "riscv64")

    /** 提取安装包 lib/<架构>/<库>.so 中声明的原生架构列表；无原生库的通用包返回空列表 */
    internal fun apkAbis(entries: Sequence<String>): List<String> {
        val found = HashSet<String>()
        for (name in entries) {
            if (!name.startsWith("lib/") || !name.endsWith(".so")) continue
            val slash = name.indexOf('/', 4)
            if (slash <= 4 || name.indexOf('/', slash + 1) >= 0) continue
            val abi = name.substring(4, slash)
            if (abi in KNOWN_ABIS) found.add(abi)
        }
        return KNOWN_ABIS.filter { it in found }
    }

    private fun apkAbis(f: File): List<String> = try {
        ZipFile(f).use { zip -> apkAbis(zip.entries().asSequence().map { it.name }) }
    } catch (_: Exception) {
        emptyList()
    }

    /** 与 Android NativeLibraryHelper 同构：无原生库一律放行；有原生库但与本机 SUPPORTED_ABIS 无交集时返回明确的位数/架构错误 */
    internal fun checkAbi(apkAbis: List<String>, tvAbis: List<String>): Msg? {
        if (apkAbis.isEmpty() || apkAbis.any { it in tvAbis }) return null
        val tvKind = Checks.archKind(tvAbis)
        val apkKind = Checks.archKind(apkAbis)
        return when {
            tvKind == Checks.ArchKind.ARM_32_ONLY && apkKind == Checks.ArchKind.ARM_64_ONLY -> Msg(R.string.push_abi_64_on_32)
            tvKind == Checks.ArchKind.ARM_64_ONLY && apkKind == Checks.ArchKind.ARM_32_ONLY -> Msg(R.string.push_abi_32_on_64)
            else -> Msg(R.string.push_abi_mismatch, apkAbis.joinToString(" / "))
        }
    }

    @Synchronized
    fun init(ctx: Context) {
        app = ctx.applicationContext
        file = File(ctx.filesDir, "pushes.json")
        dir = File(ctx.cacheDir, "push").apply { mkdirs() }
        app.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val pkg = intent.data?.schemeSpecificPart ?: return
                Apps.bump()
                if (intent.action == Intent.ACTION_PACKAGE_REMOVED) {
                    Clients.broadcast()
                } else {
                    onPackageAdded(pkg)
                    Clients.broadcast()
                }
            }
        }, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        })
        if (!file.exists()) {
            dir.listFiles()?.forEach { it.deleteRecursively() }
            return
        }
        val arr = JSONArray(file.readText())
        val installer = ctx.packageManager.packageInstaller
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val kind = try { Kind.valueOf(o.optString("kind", Kind.APK.name)) } catch (_: Exception) { Kind.APK }
            val p = Push(o.getString("id"), o.getString("name"), o.getLong("size"), o.getString("from"), o.getLong("time"),
                Status.valueOf(o.getString("status")), loadNote(o), o.getString("pkg"), o.getLong("version"), o.getInt("session"), kind)
            when (p.status) {
                // 进程退出（电视重启、BB Cast 被强行停止）时还没传完，不能一直停在“推送中”
                Status.CONFIRMING, Status.QUEUED, Status.UPLOADING -> fail(p, Msg(R.string.push_interrupted))
                // 安装 BB Cast 自己时，进程会在安装过程中被结束；重新启动后按已安装的版本和更新时间判断结果
                Status.WAITING, Status.INSTALLING -> try {
                    val sessionAlive = p.session >= 0 && installer.getSessionInfo(p.session) != null
                    val hasLocal = if (p.kind == Kind.SPLIT) splitDir(p.id).isDirectory else apkFile(p.id).exists()
                    when {
                        !sessionAlive && p.status == Status.INSTALLING ->
                            if (installedSince(p)) succeed(p) else fail(p, Msg(R.string.push_install_unfinished))
                        !sessionAlive && !hasLocal ->
                            if (installedSince(p)) succeed(p) else fail(p, Msg(R.string.push_install_unfinished))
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
        val keep = list.filter { it.status == Status.WAITING }.mapTo(HashSet()) { if (it.kind == Kind.SPLIT) it.id else "${it.id}.apk" }
        dir.listFiles()?.filter { it.name !in keep }?.forEach { it.deleteRecursively() }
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
            Status.INSTALLING -> if (p.session in confirms || (p.session < 0 && apkFile(p.id).exists())) action = Action.INSTALL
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
        // 安装包需先缓存再写进安装会话（占两份空间）；普通文件流式直写目标目录（占一份空间）
        val needed = files.sumOf { (name, size) -> if (classify(name) == Kind.FILE) size else size * 2 }
        val free = freeBytes()
        if (free < needed) return Request.Refused(Msg(R.string.push_no_space, Ui.mb(needed), Ui.mb(free)))
        val hasPkg = files.any { classify(it.first) != Kind.FILE }
        val hasFile = files.any { classify(it.first) == Kind.FILE }
        val batch: List<Push>
        synchronized(this) {
            // 推送前要在电视上确认（优先无障碍全局弹窗，未开启时回退 BB Cast 前台界面弹窗），都弹不出就不接收
            if (!BbAccessibilityService.canPrompt()) return Request.Refused(Msg(R.string.push_paused_a11y))
            if (confirming) return Request.Refused(Msg(R.string.push_busy))
            confirming = true
            val now = System.currentTimeMillis()
            batch = files.map { (name, size) ->
                Push(UUID.randomUUID().toString(), name, size, device.name, now, Status.CONFIRMING, Msg(R.string.push_waiting_tv),
                    kind = classify(name), token = device.token)
            }
            list.addAll(0, batch.reversed())
            changed()
        }
        var accepted: Boolean? = null
        try {
            val ctx = Lang.ctx(app, Lang.app(app))
            val title = when {
                files.size == 1 -> ctx.getString(R.string.push_prompt_one, files[0].first)
                hasPkg && hasFile -> ctx.getString(R.string.push_prompt_many_items, files.size)
                hasPkg -> ctx.getString(R.string.push_prompt_many, files.size)
                else -> ctx.getString(R.string.push_prompt_many_files, files.size)
            }
            val acceptLabel = ctx.getString(if (hasPkg) R.string.push_prompt_accept else R.string.push_prompt_accept_file)
            accepted = BbAccessibilityService.showPrompt(R.drawable.ic_pkg, Ui.INDIGO, title, ctx.getString(R.string.push_prompt_sub, Ui.mb(total), device.name), acceptLabel)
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

    private suspend fun streamTo(p: Push, input: ByteReadChannel, out: OutputStream) {
        val buf = ByteArray(256 * 1024)
        while (true) {
            // 手机断了 Wi-Fi 时连接不会关闭，读会一直等下去；30 秒没收到数据就算传输中断
            val n = withTimeoutOrNull(30_000) { input.readAvailable(buf, 0, buf.size) } ?: throw IOException("30 秒没有收到数据")
            if (n < 0) break
            out.write(buf, 0, n)
            p.received += n
            if (p.received > p.size) throw IOException("超过声明的大小")
        }
        if (p.received != p.size) throw IOException("只收到 ${p.received} / ${p.size} 字节")
    }

    private suspend fun receiveFile(p: Push, input: ByteReadChannel): Msg? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = app.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, p.name)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/BBCast")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return finish(p, Msg(R.string.push_save_failed, "MediaStore"))
            try {
                (resolver.openOutputStream(uri) ?: throw IOException("无法写入目标文件")).use { out ->
                    streamTo(p, input, out)
                }
                synchronized(this) {
                    if (p.status == Status.FAILED) {
                        resolver.delete(uri, null, null)
                        return p.note
                    }
                }
                resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
                val actualName = resolver.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                } ?: p.name
                val savedPath = "Download/BBCast/$actualName"
                synchronized(this) {
                    p.status = Status.SAVED
                    p.note = Msg(R.string.push_saved_to, savedPath)
                    changed()
                }
                Diag.log("已保存文件 ${p.name} → $savedPath")
                return null
            } catch (e: IOException) {
                resolver.delete(uri, null, null)
                Diag.log("保存文件 ${p.name} 失败：$e")
                return finish(p, Msg(if (e.message.orEmpty().contains("ENOSPC")) R.string.push_storage_full else R.string.push_interrupted))
            }
        }
        // Android 9 (API 28)：无需运行时存储权限，写入应用外部 Download 目录（Android 9 文件管理器与播放器可直接读取）
        val root = File(app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: File(app.filesDir, "Download"), "BBCast").apply { mkdirs() }
        val dst = uniqueFile(root, p.name)
        val tmp = File(root, ".${p.id}.part")
        try {
            tmp.outputStream().use { out -> streamTo(p, input, out) }
            synchronized(this) {
                if (p.status == Status.FAILED) {
                    tmp.delete()
                    return p.note
                }
            }
            if (!tmp.renameTo(dst)) {
                tmp.copyTo(dst, overwrite = true)
                tmp.delete()
            }
            val savedPath = "Android/data/${app.packageName}/files/Download/BBCast/${dst.name}"
            synchronized(this) {
                p.status = Status.SAVED
                p.note = Msg(R.string.push_saved_to, savedPath)
                changed()
            }
            Diag.log("已保存文件 ${p.name} → $savedPath")
            return null
        } catch (e: IOException) {
            tmp.delete()
            dst.delete()
            Diag.log("保存文件 ${p.name} 失败：$e")
            return finish(p, Msg(if (e.message.orEmpty().contains("ENOSPC")) R.string.push_storage_full else R.string.push_interrupted))
        }
    }

    private fun uniqueFile(dir: File, name: String): File {
        var f = File(dir, name)
        if (!f.exists()) return f
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var n = 1
        while (f.exists()) {
            f = File(dir, "$stem ($n)$ext")
            n++
        }
        return f
    }

    private fun receiveSplit(p: Push, archive: File): Msg? {
        val outDir = splitDir(p.id).apply { deleteRecursively(); mkdirs() }
        val extracted = ArrayList<Pair<String, File>>()
        try {
            val maxExtract = maxOf(p.size * 4L, 512L * 1024 * 1024)
            var totalOut = 0L
            ZipFile(archive).use { zip ->
                val entries = zip.entries()
                var idx = 0
                val buf = ByteArray(128 * 1024)
                while (entries.hasMoreElements()) {
                    val e = entries.nextElement()
                    if (e.isDirectory || !e.name.endsWith(".apk", ignoreCase = true) || e.name.startsWith("__MACOSX/")) continue
                    val target = File(outDir, "split_${idx++}.apk")
                    zip.getInputStream(e).use { zin ->
                        target.outputStream().use { out ->
                            while (true) {
                                val n = zin.read(buf)
                                if (n < 0) break
                                totalOut += n
                                if (totalOut > maxExtract) throw IOException("解压体积异常")
                                out.write(buf, 0, n)
                            }
                        }
                    }
                    extracted.add(e.name to target)
                }
            }
        } catch (e: Exception) {
            outDir.deleteRecursively()
            Diag.log("解包 ${p.name} 失败：$e")
            return finish(p, if (e.message.orEmpty().contains("ENOSPC")) Msg(R.string.push_storage_full) else Msg(R.string.push_not_apk))
        } finally {
            archive.delete()
        }
        if (extracted.isEmpty()) {
            outDir.deleteRecursively()
            return finish(p, Msg(R.string.push_split_empty))
        }
        var pkg = ""
        var version = 0L
        val parts = ArrayList<SplitPart>(extracted.size)
        for ((entryName, sf) in extracted) {
            val abis = try {
                ZipFile(sf).use { z ->
                    if (z.getEntry("AndroidManifest.xml") == null) {
                        outDir.deleteRecursively()
                        return finish(p, Msg(R.string.push_not_apk))
                    }
                    apkAbis(z.entries().asSequence().map { it.name })
                }
            } catch (_: Exception) {
                outDir.deleteRecursively()
                return finish(p, Msg(R.string.push_not_apk))
            }
            // getPackageArchiveInfo 仅对 base APK 返回 PackageInfo，对 split_config.*.apk 会返回 null（Android 系统限制）；
            // 子包与 base 的包名、版本号及签名一致性由 PackageInstaller 会话提交时由系统统一校验
            val info = app.packageManager.getPackageArchiveInfo(sf.path, 0)
            if (info != null) {
                if (pkg.isEmpty()) pkg = info.packageName
                else if (info.packageName != pkg) {
                    outDir.deleteRecursively()
                    return finish(p, Msg(R.string.push_split_mixed_pkg))
                }
                if (info.longVersionCode > version) version = info.longVersionCode
            }
            parts.add(SplitPart(entryName, abis, sf))
        }
        if (pkg.isEmpty()) {
            outDir.deleteRecursively()
            return finish(p, Msg(R.string.push_not_apk))
        }
        val plan = selectSplits(parts, Build.SUPPORTED_ABIS.asList())
        if (plan is SplitPlan.Failed) {
            outDir.deleteRecursively()
            return finish(p, plan.reason)
        }
        val keep = (plan as SplitPlan.Ready).parts.mapNotNull { it.file }.toHashSet()
        for ((_, sf) in extracted) if (sf !in keep) sf.delete()

        synchronized(this) {
            if (p.status == Status.FAILED) {
                outDir.deleteRecursively()
                return p.note
            }
            p.pkg = pkg
            p.version = version
            if (keep.size == 1) {
                val single = keep.first()
                val dst = apkFile(p.id)
                if (!single.renameTo(dst)) single.copyTo(dst, overwrite = true)
                outDir.deleteRecursively()
                p.kind = Kind.APK
            }
            p.status = Status.WAITING
            p.note = Msg(R.string.push_waiting_install_queue)
            commitNext()
            if (p.status == Status.FAILED) return p.note
        }
        Diag.log("已接收分包 ${p.name}（${p.pkg}，${keep.size} 个子包），交给系统安装")
        return null
    }

    /** 接收一个已确认文件的内容；安装包交给系统安装，普通文件落盘到 Download/BBCast/ */
    suspend fun receive(id: String, token: String, input: ByteReadChannel): Msg? {
        val p = synchronized(this) {
            val p = list.firstOrNull { it.id == id && it.token == token && it.status == Status.QUEUED } ?: return Msg(R.string.push_not_confirmed)
            p.status = Status.UPLOADING
            changed()
            p
        }
        if (p.kind == Kind.FILE) return receiveFile(p, input)
        // 按记录 id 命名，网页传来的文件名不参与路径
        val f = apkFile(id)
        try {
            // 边收边写，不把整个文件读进内存
            f.outputStream().use { out -> streamTo(p, input, out) }
        } catch (e: IOException) {
            f.delete()
            Diag.log("接收 ${p.name} 失败：$e")
            return finish(p, Msg(if (e.message.orEmpty().contains("ENOSPC")) R.string.push_storage_full else R.string.push_interrupted))
        }
        if (p.kind == Kind.SPLIT) return receiveSplit(p, f)
        val info = app.packageManager.getPackageArchiveInfo(f.path, 0) ?: run {
            f.delete()
            return finish(p, Msg(R.string.push_not_apk))
        }
        checkAbi(apkAbis(f), Build.SUPPORTED_ABIS.asList())?.let { mismatch ->
            f.delete()
            return finish(p, mismatch)
        }
        synchronized(this) {
            // 上传最后关头网页可能刚点了取消
            if (p.status == Status.FAILED) {
                f.delete()
                return p.note
            }
            p.pkg = info.packageName
            p.version = info.longVersionCode
            p.status = Status.WAITING
            p.note = Msg(R.string.push_waiting_install_queue)
            commitNext()
            if (p.status == Status.FAILED) return p.note
        }
        Diag.log("已接收 ${p.name}（${p.pkg} ${info.versionName}），交给系统安装")
        return null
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
        val dst = apkFile(p.id)
        try {
            if (!f.renameTo(dst)) {
                f.copyTo(dst, overwrite = true)
                f.delete()
            }
        } catch (e: IOException) {
            f.delete()
            dst.delete()
            Diag.log("准备安装包 $name 失败：$e")
            finish(p, if (e.message.orEmpty().contains("ENOSPC")) Msg(R.string.push_storage_full) else Msg(R.string.push_install_failed, "${e.message}"))
            return
        }
        synchronized(this) {
            p.status = Status.WAITING
            p.note = Msg(R.string.push_waiting_install_queue)
            commitNext()
        }
    }

    /** 部分定制 ROM（如小米电视 Android 14）阉割了 PackageInstaller 的 CONFIRM_INSTALL Activity，需回退 ACTION_VIEW */
    private fun canConfirmSession(): Boolean =
        !sessionConfirmBroken && app.packageManager.resolveActivity(Intent(ACTION_CONFIRM_INSTALL), 0) != null

    /**
     * 同一时间只让系统确认一个安装：两个会话同时提交时，系统安装确认页只弹出一个，另一个一直等不到结果（模拟器实测）。
     * 上一个有了结果再提交下一个。
     */
    private fun commitNext() {
        var installing = list.firstOrNull { it.status == Status.INSTALLING }
        while (installing == null) {
            val next = list.lastOrNull { it.status == Status.WAITING } ?: break
            try {
                if (canConfirmSession()) {
                    val installer = app.packageManager.packageInstaller
                    if (next.session < 0) {
                        val splitFiles = if (next.kind == Kind.SPLIT) {
                            splitDir(next.id).listFiles()?.filter { it.isFile && it.name.endsWith(".apk") }?.sortedBy { it.name }.orEmpty()
                        } else listOf(apkFile(next.id))
                        if (splitFiles.isEmpty() || splitFiles.any { !it.exists() }) {
                            fail(next, Msg(R.string.push_confirm_expired))
                            continue
                        }
                        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                            setAppPackageName(next.pkg)
                            setSize(splitFiles.sumOf { it.length() })
                        }
                        val sid = installer.createSession(params)
                        installer.openSession(sid).use { s ->
                            splitFiles.forEachIndexed { idx, sf ->
                                val partName = if (splitFiles.size == 1) "base.apk" else "part_$idx.apk"
                                s.openWrite(partName, 0, sf.length()).use { out -> sf.inputStream().use { it.copyTo(out) } }
                            }
                        }
                        next.session = sid
                    }
                    val pending = PendingIntent.getBroadcast(app, next.session, Intent(app, InstallReceiver::class.java), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                    installer.openSession(next.session).use { it.commit(pending.intentSender) }
                    next.status = Status.INSTALLING
                    next.note = Msg(R.string.push_waiting_confirm)
                    installing = next
                } else if (next.kind == Kind.SPLIT) {
                    fail(next, Msg(R.string.push_split_unsupported))
                } else {
                    Diag.log("系统无 CONFIRM_INSTALL 处理者，改走兼容安装入口：${next.name}")
                    if (startViewInstall(next)) installing = next
                }
            } catch (e: Exception) {
                Diag.log("提交等待中的安装 ${next.name} 失败：$e")
                if (next.session >= 0) try { app.packageManager.packageInstaller.abandonSession(next.session) } catch (_: Exception) {}
                next.session = -1
                val msg = if (e.message.orEmpty().contains("ENOSPC")) Msg(R.string.push_storage_full) else Msg(R.string.push_install_failed, "${e.message}")
                fail(next, msg)
            }
        }
        // 用户在安装确认页按了主页键：系统不会回传结果，后面的一直排着（模拟器实测）。有新的排上来时把那个确认页再弹出来
        val hasWaiting = list.any { it.status == Status.WAITING }
        if (hasWaiting && installing != null && BbAccessibilityService.instance?.foregroundPackage?.contains("installer", ignoreCase = true) != true) {
            val confirm = confirms[installing.session]
            if (confirm != null) {
                Diag.log("${installing.name} 的安装确认页已被关掉，重新弹出")
                startConfirmActivity(installing, confirm)
            } else if (installing.session < 0 && apkFile(installing.id).exists() && SystemClock.elapsedRealtime() - installing.viewShownAt > 2000L) {
                Diag.log("${installing.name} 的兼容安装确认页已被关掉，重新弹出")
                startViewInstall(installing)
            }
        }
        changed()
    }

    private fun startViewInstall(p: Push): Boolean {
        val f = apkFile(p.id)
        if (!f.exists()) {
            fail(p, Msg(R.string.push_confirm_expired))
            return false
        }
        p.status = Status.INSTALLING
        p.note = Msg(R.string.push_waiting_confirm)
        if (p.viewShownAt == 0L) p.beforeUpdate = installedUpdateTime(p.pkg) ?: -1L
        p.viewShownAt = SystemClock.elapsedRealtime()
        return try {
            app.startActivity(Intent(app, InstallBridgeActivity::class.java)
                .putExtra("id", p.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
            true
        } catch (e: Exception) {
            Diag.log("启动兼容安装桥接页失败 ${p.name}：$e")
            fail(p, Msg(R.string.push_install_failed, "${e.message}"))
            false
        }
    }

    private fun startConfirmActivity(p: Push, intent: Intent): Boolean = try {
        app.startActivity(intent)
        confirms[p.session] = intent
        // 会话确认页已成功拉起，后续重弹直接复用该 Intent，不再需要缓存安装包
        cleanupFiles(p.id)
        true
    } catch (e: Exception) {
        Diag.log("启动系统会话安装确认失败（${p.name}）：$e")
        confirms.remove(p.session)
        sessionConfirmBroken = true
        if (p.session >= 0) try { app.packageManager.packageInstaller.abandonSession(p.session) } catch (_: Exception) {}
        p.session = -1
        if (p.kind == Kind.APK && apkFile(p.id).exists()) {
            Diag.log("回退传统 ACTION_VIEW 安装入口：${p.name}")
            val ok = startViewInstall(p)
            changed()
            if (!ok) commitNext()
            ok
        } else {
            fail(p, if (p.kind == Kind.SPLIT) Msg(R.string.push_split_unsupported) else Msg(R.string.push_install_failed, "${e.message}"))
            changed()
            commitNext()
            false
        }
    }

    /** 记录上的“安装”：把被关掉的系统安装确认页再弹出来 */
    @Synchronized
    fun install(id: String): Msg {
        val p = list.firstOrNull { it.id == id && it.status == Status.INSTALLING } ?: return Msg(R.string.push_not_waiting)
        val confirm = confirms[p.session]
        if (confirm != null) {
            return if (startConfirmActivity(p, confirm)) {
                Diag.log("重新弹出 ${p.name} 的安装确认页")
                Msg(R.string.push_confirm_shown)
            } else p.note
        }
        if (p.session < 0 && apkFile(p.id).exists()) {
            return if (startViewInstall(p)) {
                Diag.log("重新弹出 ${p.name} 的兼容安装确认页")
                Msg(R.string.push_confirm_shown)
            } else {
                changed()
                commitNext()
                p.note
            }
        }
        return Msg(R.string.push_confirm_expired)
    }

    /** 系统安装确认页的 Intent，按会话保存，被关掉时可以再弹出来 */
    private val confirms = HashMap<Int, Intent>()

    @Synchronized
    fun confirm(session: Int, intent: Intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val p = list.firstOrNull { it.session == session }
        if (p == null) {
            try { app.packageManager.packageInstaller.abandonSession(session) } catch (_: Exception) {}
            return
        }
        startConfirmActivity(p, intent)
    }

    /** ACTION_VIEW 兼容模式下，收到系统包安装广播时立即更新成功状态（无需等用户退出“已完成/打开”页） */
    @Synchronized
    private fun onPackageAdded(pkg: String) {
        val p = list.firstOrNull { it.status == Status.INSTALLING && it.session < 0 && it.pkg == pkg } ?: return
        if (installedVersion(pkg) != p.version) return
        succeed(p)
        Diag.log("安装结果 ${p.name}：已安装（兼容模式）")
        if (bridge?.pushId == p.id) {
            bridge?.finish()
            bridge = null
        }
        commitNext()
    }

    /** ACTION_VIEW 兼容模式下，系统安装器关闭返回桥接页时兜底核对安装结果并推进队列 */
    @Synchronized
    internal fun onViewFinished(id: String, error: Exception?) {
        val p = list.firstOrNull { it.id == id && it.status == Status.INSTALLING && it.session < 0 } ?: return
        if (error != null) {
            Diag.log("调起系统安装器失败 ${p.name}：$error")
            fail(p, Msg(R.string.push_install_failed, "${error.message}"))
        } else {
            val ver = installedVersion(p.pkg)
            val upd = installedUpdateTime(p.pkg) ?: 0L
            if (ver == p.version && (p.beforeUpdate < 0L || upd > p.beforeUpdate)) {
                succeed(p)
                Diag.log("安装结果 ${p.name}：已安装（兼容模式）")
            } else {
                fail(p, Msg(R.string.push_install_unfinished))
                Diag.log("安装结果 ${p.name}：安装未完成（兼容模式）")
            }
        }
        commitNext()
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
            "NO_MATCHING_ABIS" in m -> when (Checks.archKind(Build.SUPPORTED_ABIS.asList())) {
                Checks.ArchKind.ARM_32_ONLY -> Msg(R.string.push_abi_64_on_32)
                Checks.ArchKind.ARM_64_ONLY -> Msg(R.string.push_abi_32_on_64)
                else -> Msg(R.string.push_incompatible)
            }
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
        list.removeAll { it.status == Status.INSTALLED || it.status == Status.SAVED || it.status == Status.FAILED }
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
        return Apps.open(app, pkg).second
    }

    private fun launchIntent(pkg: String): Intent? =
        app.packageManager.getLeanbackLaunchIntentForPackage(pkg) ?: app.packageManager.getLaunchIntentForPackage(pkg)

    private fun installedVersion(pkg: String): Long? = try {
        app.packageManager.getPackageInfo(pkg, 0).longVersionCode
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    private fun installedUpdateTime(pkg: String): Long? = try {
        app.packageManager.getPackageInfo(pkg, 0).lastUpdateTime
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    private fun installedSince(p: Push): Boolean =
        installedVersion(p.pkg) == p.version && (installedUpdateTime(p.pkg) ?: 0L) >= p.time - 2000

    private fun succeed(p: Push) {
        p.status = Status.INSTALLED
        p.note = NO_NOTE
        cleanupFiles(p.id)
        if (p.pkg != app.packageName) {
            Handler(Looper.getMainLooper()).post {
                val lctx = Lang.ctx(app, Lang.app(app))
                Toast.makeText(lctx, lctx.getString(R.string.push_installed_toast, p.name), Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun fail(p: Push, reason: Msg) {
        p.status = Status.FAILED
        p.note = reason
        cleanupFiles(p.id)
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
                .put("noteArgs", JSONArray(it.note.args.map { a -> a.toString() })).put("pkg", it.pkg).put("version", it.version)
                .put("session", it.session).put("kind", it.kind.name)
        }).toString())
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        try {
            val session = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
            val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
            if (status != PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Pushes.onResult(session, status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
                return
            }
            @Suppress("DEPRECATION")
            val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            if (confirm == null) {
                Pushes.onResult(session, PackageInstaller.STATUS_FAILURE, "Missing EXTRA_INTENT")
                return
            }
            Pushes.confirm(session, confirm)
            // 安装确认页没弹出来时，记录会一直停在“等待安装确认”；2 秒后看一眼前台，记进日志便于排查
            Handler(Looper.getMainLooper()).postDelayed({
                Diag.log("安装确认页：前台 ${BbAccessibilityService.instance?.foregroundPackage ?: "未知（无障碍未开启）"}")
            }, 2000)
        } catch (e: Exception) {
            Diag.log("InstallReceiver 处理安装回调异常：$e")
        }
    }
}

/** 透明无界面桥接页：为缺失 CONFIRM_INSTALL 的定制 ROM 拉起 ACTION_VIEW 安装器并在关闭返回后回收状态 */
class InstallBridgeActivity : Activity() {
    internal var pushId = ""
    private var launched = false
    private var left = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pushId = intent.getStringExtra("id") ?: run { finish(); return }
        Pushes.bridge = this
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pushId = intent.getStringExtra("id") ?: run { finish(); return }
        launched = false
        left = false
    }

    override fun onResume() {
        super.onResume()
        if (!launched) {
            launched = true
            val uri = Uri.Builder().scheme("content").authority("$packageName.apk").appendPath("$pushId.apk").build()
            val view = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            try {
                startActivity(view)
            } catch (e: Exception) {
                Pushes.onViewFinished(pushId, e)
                finish()
            }
            return
        }
        if (left) {
            Pushes.onViewFinished(pushId, null)
            finish()
        }
    }

    override fun onPause() {
        if (launched) left = true
        super.onPause()
    }

    override fun onDestroy() {
        if (Pushes.bridge === this) Pushes.bridge = null
        super.onDestroy()
    }
}

/** 零依赖只读 ContentProvider：仅将 cache/push/<id>.apk 暴露给通过 URI 临时授权的系统安装器 */
class ApkProvider : ContentProvider() {
    override fun onCreate() = true

    private fun resolve(uri: Uri): File {
        val name = uri.lastPathSegment ?: throw FileNotFoundException("$uri")
        if (!name.matches(Regex("[A-Za-z0-9-]+\\.apk"))) throw FileNotFoundException(name)
        val root = File(context!!.cacheDir, "push").canonicalFile
        val f = File(root, name).canonicalFile
        if (f.parentFile != root || !f.isFile) throw FileNotFoundException(name)
        return f
    }

    override fun getType(uri: Uri) = "application/vnd.android.package-archive"

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("Read-only provider")
        return ParcelFileDescriptor.open(resolve(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val f = resolve(uri)
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val row = Array<Any?>(cols.size) { i ->
            when (cols[i]) {
                OpenableColumns.DISPLAY_NAME -> Pushes.displayName(f.name)
                OpenableColumns.SIZE -> f.length()
                else -> null
            }
        }
        return MatrixCursor(cols, 1).apply { addRow(row) }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
}
