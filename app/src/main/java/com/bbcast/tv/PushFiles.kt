package com.bbcast.tv

import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.OutputStream

/** 普通推送文件落盘与管理（Download/BBCast/）：Android 10+ 走 MediaStore.Downloads，Android 9 走应用外部 Download 目录 */
object PushFiles {
    data class SavedFile(val id: String, val name: String, val size: Long, val time: Long) {
        fun json(): JSONObject = JSONObject().put("id", id).put("name", name).put("size", size).put("time", time)
    }

    /** 将流写入 Download/BBCast/；返回可读保存路径，若中途被取消则删除半成品并返回 null */
    suspend fun saveStream(
        app: Context,
        id: String,
        name: String,
        isCancelled: () -> Boolean,
        writeTo: suspend (OutputStream) -> Unit,
    ): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = app.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/BBCast")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("MediaStore")
            try {
                (resolver.openOutputStream(uri) ?: throw IOException("无法写入目标文件")).use { out ->
                    writeTo(out)
                }
                if (isCancelled()) {
                    resolver.delete(uri, null, null)
                    return null
                }
                resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
                val actualName = resolver.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                } ?: name
                return "Download/BBCast/$actualName"
            } catch (e: IOException) {
                resolver.delete(uri, null, null)
                throw e
            }
        }
        val root = legacyDir(app)
        val dst = uniqueFile(root, name)
        val tmp = File(root, ".$id.part")
        try {
            tmp.outputStream().use { out -> writeTo(out) }
            if (isCancelled()) {
                tmp.delete()
                return null
            }
            if (!tmp.renameTo(dst)) {
                tmp.copyTo(dst, overwrite = true)
                tmp.delete()
            }
            return "Android/data/${app.packageName}/files/Download/BBCast/${dst.name}"
        } catch (e: IOException) {
            tmp.delete()
            dst.delete()
            throw e
        }
    }

    /** 列出 Download/BBCast/ 内已保存的普通文件（按修改时间倒序） */
    fun list(app: Context): List<SavedFile> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val out = ArrayList<SavedFile>()
            val cols = arrayOf(
                MediaStore.Downloads._ID,
                MediaStore.Downloads.DISPLAY_NAME,
                MediaStore.Downloads.SIZE,
                MediaStore.Downloads.DATE_MODIFIED,
            )
            val sel = "${MediaStore.Downloads.RELATIVE_PATH} LIKE ? AND ${MediaStore.Downloads.IS_PENDING} = 0"
            val args = arrayOf("${Environment.DIRECTORY_DOWNLOADS}/BBCast%")
            app.contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                cols,
                sel,
                args,
                "${MediaStore.Downloads.DATE_MODIFIED} DESC",
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0).toString()
                    val name = c.getString(1) ?: continue
                    val size = c.getLong(2)
                    val time = c.getLong(3) * 1000L
                    out.add(SavedFile(id, name, size, time))
                }
            }
            return out
        }
        return legacyDir(app).listFiles()
            ?.filter { it.isFile && !it.name.startsWith('.') }
            ?.sortedByDescending { it.lastModified() }
            ?.map { SavedFile(it.name, it.name, it.length(), it.lastModified()) }
            .orEmpty()
    }

    fun listJson(app: Context): JSONArray = JSONArray(list(app).map { it.json() })

    /** 在电视上调用系统应用打开已保存的文件 */
    fun open(app: Context, id: String): Pair<Boolean, Msg> {
        val (uri, name) = resolveSaved(app, id) ?: return false to Msg(R.string.files_not_found)
        val ext = name.substringAfterLast('.', "").lowercase()
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return try {
            if (!Apps.startTvActivity(app, intent)) return false to Msg(R.string.apps_need_a11y_or_fg)
            Diag.log("已在电视打开文件：$name")
            true to Msg(R.string.files_opened)
        } catch (_: ActivityNotFoundException) {
            false to Msg(R.string.files_no_app)
        }
    }

    /** 删除 Download/BBCast/ 内指定文件 */
    fun delete(app: Context, id: String): Pair<Boolean, Msg> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val rowId = id.toLongOrNull() ?: return false to Msg(R.string.files_not_found)
            val uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, rowId)
            val sel = "${MediaStore.Downloads.RELATIVE_PATH} LIKE ?"
            val args = arrayOf("${Environment.DIRECTORY_DOWNLOADS}/BBCast%")
            val deleted = app.contentResolver.delete(uri, sel, args)
            if (deleted <= 0) return false to Msg(R.string.files_not_found)
            Diag.log("已删除保存文件 id=$id")
            return true to Msg(R.string.files_deleted)
        }
        val f = resolveLegacyFile(app, id) ?: return false to Msg(R.string.files_not_found)
        if (!f.delete()) return false to Msg(R.string.files_not_found)
        Diag.log("已删除保存文件：${f.name}")
        return true to Msg(R.string.files_deleted)
    }

    private fun resolveSaved(app: Context, id: String): Pair<Uri, String>? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val rowId = id.toLongOrNull() ?: return null
            val uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, rowId)
            val name = app.contentResolver.query(
                uri,
                arrayOf(MediaStore.Downloads.DISPLAY_NAME, MediaStore.Downloads.RELATIVE_PATH),
                null,
                null,
                null,
            )?.use { c ->
                if (!c.moveToFirst()) return@use null
                val rel = c.getString(1).orEmpty()
                if (!rel.startsWith("${Environment.DIRECTORY_DOWNLOADS}/BBCast")) return@use null
                c.getString(0)
            } ?: return null
            return uri to name
        }
        val f = resolveLegacyFile(app, id) ?: return null
        val uri = Uri.Builder().scheme("content").authority("${app.packageName}.apk").appendPath("saved").appendPath(f.name).build()
        return uri to f.name
    }

    internal fun resolveLegacyFile(app: Context, name: String): File? {
        if (name.isEmpty() || name.contains('/') || name.contains('\\') || name.startsWith('.')) return null
        val root = legacyDir(app).canonicalFile
        val f = File(root, name).canonicalFile
        return if (f.parentFile == root && f.isFile) f else null
    }

    internal fun legacyDir(app: Context): File =
        File(app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: File(app.filesDir, "Download"), "BBCast").apply { mkdirs() }

    internal fun uniqueFile(dir: File, name: String): File {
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
}
