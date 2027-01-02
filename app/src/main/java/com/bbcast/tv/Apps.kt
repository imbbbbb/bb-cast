package com.bbcast.tv

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 电视已安装应用：列出可启动应用（含侧载手机应用）、提取图标、打开与调起系统卸载确认。 */
object Apps {
    data class Item(val pkg: String, val name: String, val version: String, val system: Boolean, val self: Boolean, val sizeBytes: Long = 0L) {
        fun json(): JSONObject = JSONObject()
            .put("pkg", pkg)
            .put("name", name)
            .put("version", version)
            .put("system", system)
            .put("self", self)
            .put("size", sizeBytes)
    }

    private val PKG_RE = Regex("[A-Za-z0-9._-]+")

    /** 已装应用变化计数器：仅在系统广播包增删/更新时自增，网页应用页据此按需无闪烁刷新 */
    @Volatile var generation: Int = 0
        private set

    fun bump() { generation++ }

    internal fun validPkg(pkg: String): Boolean = pkg.matches(PKG_RE)

    /** 同时检索电视桌面与普通手机桌面入口，使没有 TV Banner 的侧载应用也能一键打开 */
    fun list(ctx: Context): List<Item> {
        val pm = ctx.packageManager
        val pkgs = LinkedHashSet<String>()
        for (cat in arrayOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(cat)
            for (ri in pm.queryIntentActivities(intent, 0)) {
                pkgs.add(ri.activityInfo.packageName)
            }
        }
        return pkgs.mapNotNull { pkg ->
            try {
                val pi = pm.getPackageInfo(pkg, 0)
                val ai = pi.applicationInfo ?: return@mapNotNull null
                val name = pm.getApplicationLabel(ai).toString().ifBlank { pkg }
                val version = pi.versionName.orEmpty()
                val system = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                val sizeBytes = File(ai.sourceDir).length() + (ai.splitSourceDirs?.sumOf { File(it).length() } ?: 0L)
                Item(pkg, name, version, system, pkg == ctx.packageName, sizeBytes)
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
        }.sortedWith(compareBy<Item> { it.system }.thenBy { it.name.lowercase() }.thenBy { it.pkg })
    }

    fun listJson(ctx: Context): JSONArray = JSONArray(list(ctx).map { it.json() })

    /** 将应用图标渲染为 96×96 PNG 字节数组；查不到包时返回 null */
    fun icon(ctx: Context, pkg: String): ByteArray? {
        if (!validPkg(pkg)) return null
        val pm = ctx.packageManager
        val drawable = try {
            pm.getApplicationIcon(pkg)
        } catch (_: PackageManager.NameNotFoundException) {
            return null
        }
        val size = 96
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        return try {
            val canvas = Canvas(bmp)
            val iw = drawable.intrinsicWidth
            val ih = drawable.intrinsicHeight
            if (iw > 0 && ih > 0 && iw != ih) {
                val scale = size.toFloat() / maxOf(iw, ih)
                val w = (iw * scale).toInt().coerceAtLeast(1)
                val h = (ih * scale).toInt().coerceAtLeast(1)
                val l = (size - w) / 2
                val t = (size - h) / 2
                drawable.setBounds(l, t, l + w, t + h)
            } else {
                drawable.setBounds(0, 0, size, size)
            }
            drawable.draw(canvas)
            ByteArrayOutputStream().use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                out.toByteArray()
            }
        } finally {
            bmp.recycle()
        }
    }

    /** Android 10+ 后台启动限制（BAL）：无障碍已连接或 BB Cast 在前台时才可拉起电视页面，否则明确提示 */
    internal fun startTvActivity(ctx: Context, intent: Intent): Boolean {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (BbAccessibilityService.instance != null) {
            ctx.startActivity(intent)
            return true
        }
        val fg = App.topActivity
        if (fg != null && !fg.isFinishing && !fg.isDestroyed) {
            fg.startActivity(intent)
            return true
        }
        return false
    }

    /** 在电视上打开 http/https 链接（浏览器或对应 App） */
    fun openUrl(ctx: Context, rawUrl: String): Pair<Boolean, Msg> {
        val uri = try { URI(rawUrl.trim()) } catch (_: Exception) { return false to Msg(R.string.url_invalid) }
        val scheme = uri.scheme?.lowercase()
        if ((scheme != "http" && scheme != "https") || uri.host.isNullOrBlank()) return false to Msg(R.string.url_invalid)
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(rawUrl.trim()))
        return try {
            if (!startTvActivity(ctx, intent)) return false to Msg(R.string.apps_need_a11y_or_fg)
            Diag.log("已在电视打开链接：${uri.host}")
            true to Msg(R.string.url_opened)
        } catch (_: ActivityNotFoundException) {
            false to Msg(R.string.url_no_app)
        }
    }

    data class ExportSpec(val fileName: String, val contentType: String, val files: List<File>) {
        val isSplit get() = files.size > 1
        fun writeTo(out: OutputStream) {
            if (!isSplit) {
                files[0].inputStream().use { it.copyTo(out, 128 * 1024) }
                return
            }
            ZipOutputStream(out).use { zos ->
                // 子 APK 本身已是 ZIP，使用不压缩级别可瞬时打包且极低 CPU 占用
                zos.setLevel(Deflater.NO_COMPRESSION)
                files.forEachIndexed { idx, f ->
                    val entryName = if (idx == 0) "base.apk" else f.name
                    zos.putNextEntry(ZipEntry(entryName))
                    f.inputStream().use { it.copyTo(zos, 128 * 1024) }
                    zos.closeEntry()
                }
            }
        }
    }

    /** 构造应用导出清单（单包输出 .apk，多 Split 输出 .apks） */
    fun exportSpec(ctx: Context, pkg: String): ExportSpec? {
        if (!validPkg(pkg)) return null
        val pm = ctx.packageManager
        val pi = try { pm.getPackageInfo(pkg, 0) } catch (_: PackageManager.NameNotFoundException) { return null }
        val ai = pi.applicationInfo ?: return null
        val base = File(ai.sourceDir).takeIf { it.isFile && it.canRead() } ?: return null
        val splits = ai.splitSourceDirs?.map { File(it) }?.filter { it.isFile && it.canRead() }.orEmpty()
        val all = listOf(base) + splits
        val rawLabel = pm.getApplicationLabel(ai).toString().ifBlank { pkg }
            .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").trim('_').ifEmpty { pkg }
        val ver = pi.versionName?.replace(Regex("[^A-Za-z0-9._-]+"), "").orEmpty()
        val suffix = if (all.size > 1) ".apks" else ".apk"
        val fileName = if (ver.isNotEmpty()) "${rawLabel}_$ver$suffix" else "$rawLabel$suffix"
        val mime = if (all.size > 1) "application/octet-stream" else "application/vnd.android.package-archive"
        return ExportSpec(fileName, mime, all)
    }

    /** 将本机已装应用直接推送给局域网里另一台 BB Cast 电视（严格走目标电视的授权与接收确认流程，并校验目标在 Peers 列表内防 SSRF） */
    fun sendToPeer(ctx: Context, pkg: String, peerUrl: String): Pair<Boolean, Msg> {
        val peer = Peers.list().firstOrNull { it.url == peerUrl } ?: return false to Msg(R.string.peer_not_found)
        val spec = exportSpec(ctx, pkg) ?: return false to Msg(R.string.apps_not_found)
        val base = peer.url.trimEnd('/')
        val tmp = if (spec.isSplit) File(ctx.cacheDir, "export_${System.currentTimeMillis()}.apks") else null
        try {
            val payload = if (tmp != null) {
                tmp.outputStream().use { spec.writeTo(it) }
                tmp
            } else spec.files[0]

            val token = obtainPeerToken(ctx, base) ?: return false to Msg(R.string.peer_auth_failed, peer.name)
            // 1. 请求目标电视确认接收
            val reqConn = (URL("$base/api/push").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8000
                readTimeout = 70_000
                doOutput = true
                setRequestProperty("X-BB-Token", token)
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", "BB-Cast-TV/${TvState.tvName(ctx)}")
            }
            val pushBody = JSONObject().put("files", JSONArray().put(JSONObject().put("name", spec.fileName).put("size", payload.length())))
            reqConn.outputStream.use { it.write(pushBody.toString().toByteArray()) }
            val reqCode = reqConn.responseCode
            val reqResp = (if (reqCode in 200..299) reqConn.inputStream else reqConn.errorStream)?.use { it.readBytes().decodeToString() }.orEmpty()
            reqConn.disconnect()
            if (reqCode !in 200..299) {
                val reason = runCatching { JSONObject(reqResp).optString("reason") }.getOrDefault("").ifEmpty { "HTTP $reqCode" }
                return false to Msg(R.string.peer_send_failed, reason)
            }
            val pushId = JSONObject(reqResp).getJSONArray("ids").getString(0)

            // 2. 流式上传安装包到目标电视
            val upConn = (URL("$base/api/push/$pushId").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8000
                readTimeout = 120_000
                doOutput = true
                setFixedLengthStreamingMode(payload.length())
                setRequestProperty("X-BB-Token", token)
                setRequestProperty("Content-Type", "application/octet-stream")
            }
            payload.inputStream().use { inp -> upConn.outputStream.use { out -> inp.copyTo(out, 128 * 1024) } }
            val upCode = upConn.responseCode
            val upResp = (if (upCode in 200..299) upConn.inputStream else upConn.errorStream)?.use { it.readBytes().decodeToString() }.orEmpty()
            upConn.disconnect()
            if (upCode !in 200..299) {
                val reason = runCatching { JSONObject(upResp).optString("reason") }.getOrDefault("").ifEmpty { "HTTP $upCode" }
                return false to Msg(R.string.peer_send_failed, reason)
            }
            Diag.log("已迁移应用 ${spec.fileName} 到 ${peer.name}")
            return true to Msg(R.string.peer_sent, peer.name)
        } catch (e: IOException) {
            Diag.log("跨电视推送失败：$e")
            return false to Msg(R.string.peer_send_failed, e.message ?: "IO")
        } finally {
            tmp?.delete()
        }
    }

    private fun obtainPeerToken(ctx: Context, base: String): String? {
        val prefs = ctx.getSharedPreferences("bbcast", Context.MODE_PRIVATE)
        val key = "peerToken_${URI(base).host}"
        val saved = prefs.getString(key, null)
        if (!saved.isNullOrEmpty()) {
            val check = runCatching {
                (URL("$base/api/whoami").openConnection() as HttpURLConnection).run {
                    connectTimeout = 4000
                    readTimeout = 4000
                    setRequestProperty("X-BB-Token", saved)
                    val ok = responseCode == 200
                    disconnect()
                    ok
                }
            }.getOrDefault(false)
            if (check) return saved
        }
        val conn = (URL("$base/api/pair/request").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 8000
            readTimeout = 70_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("User-Agent", "BB-Cast-TV")
        }
        conn.outputStream.use { it.write(JSONObject().put("clientId", "tv-${android.os.Build.MODEL}").toString().toByteArray()) }
        val code = conn.responseCode
        val resp = (if (code in 200..299) conn.inputStream else conn.errorStream)?.use { it.readBytes().decodeToString() }.orEmpty()
        conn.disconnect()
        if (code !in 200..299) return null
        val token = runCatching { JSONObject(resp).optString("token") }.getOrDefault("")
        if (token.isEmpty()) return null
        prefs.edit().putString(key, token).apply()
        return token
    }

    fun open(ctx: Context, pkg: String): Pair<Boolean, Msg> {
        if (!validPkg(pkg)) return false to Msg(R.string.apps_not_found)
        val pm = ctx.packageManager
        val intent = pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg)
            ?: return false to Msg(R.string.push_no_launcher)
        if (!startTvActivity(ctx, intent)) return false to Msg(R.string.apps_need_a11y_or_fg)
        Diag.log("已打开应用 $pkg")
        return true to Msg(R.string.push_opened)
    }

    /** 调起 Android 原生卸载确认弹窗，绝不静默卸载；禁止卸载 BB Cast 自身与系统应用 */
    fun uninstall(ctx: Context, pkg: String): Pair<Boolean, Msg> {
        if (!validPkg(pkg)) return false to Msg(R.string.apps_not_found)
        if (pkg == ctx.packageName) return false to Msg(R.string.apps_uninstall_self)
        val ai = try {
            ctx.packageManager.getApplicationInfo(pkg, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            return false to Msg(R.string.apps_not_found)
        }
        if ((ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0) return false to Msg(R.string.apps_uninstall_system)
        val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg"))
        if (!startTvActivity(ctx, intent)) return false to Msg(R.string.apps_need_a11y_or_fg)
        Diag.log("已弹出卸载确认：$pkg")
        return true to Msg(R.string.apps_uninstall_shown)
    }

    /** 仅增强 · ADB 模式可用：强行停止卡死的应用（禁止停止 BB Cast 自身） */
    fun forceStop(ctx: Context, pkg: String): Pair<Boolean, Msg> {
        if (!validPkg(pkg)) return false to Msg(R.string.apps_not_found)
        if (pkg == ctx.packageName) return false to Msg(R.string.apps_self_forbidden)
        if (Remote.mode() != Remote.Mode.ADB || Remote.error != null) return false to Msg(R.string.apps_need_adb)
        return try {
            Adb.forceStop(ctx, pkg)
            Diag.log("已强行停止应用：$pkg")
            true to Msg(R.string.apps_stopped)
        } catch (e: KeyFailed) {
            false to e.msg
        } catch (e: Exception) {
            false to Msg(R.string.raw, e.message ?: e.toString())
        }
    }

    /** 仅增强 · ADB 模式可用：清除指定用户应用的数据与缓存（禁止操作自身与系统应用） */
    fun clearData(ctx: Context, pkg: String): Pair<Boolean, Msg> {
        if (!validPkg(pkg)) return false to Msg(R.string.apps_not_found)
        if (pkg == ctx.packageName) return false to Msg(R.string.apps_self_forbidden)
        val ai = try { ctx.packageManager.getApplicationInfo(pkg, 0) } catch (_: PackageManager.NameNotFoundException) {
            return false to Msg(R.string.apps_not_found)
        }
        if ((ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0) return false to Msg(R.string.apps_system_forbidden)
        if (Remote.mode() != Remote.Mode.ADB || Remote.error != null) return false to Msg(R.string.apps_need_adb)
        return try {
            Adb.clearApp(ctx, pkg)
            Diag.log("已清除应用数据：$pkg")
            true to Msg(R.string.apps_cleared)
        } catch (e: KeyFailed) {
            false to e.msg
        } catch (e: Exception) {
            false to Msg(R.string.raw, e.message ?: e.toString())
        }
    }
}
