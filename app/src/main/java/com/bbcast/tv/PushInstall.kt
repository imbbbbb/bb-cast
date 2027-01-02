package com.bbcast.tv

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/** PackageInstaller 会话结果与确认弹窗回调接收器 */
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

/** 零依赖只读 ContentProvider：将 cache/push/<id>.apk（以及 Android 9 的 Download/BBCast 文件）通过临时授权暴露给系统应用 */
class ApkProvider : ContentProvider() {
    override fun onCreate() = true

    private fun resolve(uri: Uri): File {
        val segs = uri.pathSegments
        if (segs.size == 2 && segs[0] == "saved") {
            return PushFiles.resolveLegacyFile(context!!, segs[1]) ?: throw FileNotFoundException("$uri")
        }
        val name = uri.lastPathSegment ?: throw FileNotFoundException("$uri")
        if (!name.matches(Regex("[A-Za-z0-9-]+\\.apk"))) throw FileNotFoundException(name)
        val root = File(context!!.cacheDir, "push").canonicalFile
        val f = File(root, name).canonicalFile
        if (f.parentFile != root || !f.isFile) throw FileNotFoundException(name)
        return f
    }

    override fun getType(uri: Uri): String {
        val name = uri.lastPathSegment.orEmpty()
        if (name.endsWith(".apk", ignoreCase = true)) return "application/vnd.android.package-archive"
        val ext = name.substringAfterLast('.', "").lowercase()
        return android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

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
