package com.bbcast.tv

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

/** 电视已安装应用：列出可启动应用（含侧载手机应用）、提取图标、打开与调起系统卸载确认。 */
object Apps {
    data class Item(val pkg: String, val name: String, val version: String, val system: Boolean, val self: Boolean) {
        fun json(): JSONObject = JSONObject()
            .put("pkg", pkg)
            .put("name", name)
            .put("version", version)
            .put("system", system)
            .put("self", self)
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
                Item(pkg, name, version, system, pkg == ctx.packageName)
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
    private fun startTvActivity(ctx: Context, intent: Intent): Boolean {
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
}
