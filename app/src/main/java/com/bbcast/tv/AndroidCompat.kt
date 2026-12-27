package com.bbcast.tv

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.provider.Settings
import java.net.URLConnection
import java.util.Locale

/** Compatibility helpers for the app's Android 6 (API 23) minimum. */
object AndroidCompat {
    fun versionCode(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode
        else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }

    fun canRequestPackageInstalls(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.packageManager.canRequestPackageInstalls()
        else Settings.Secure.getInt(ctx.contentResolver, Settings.Secure.INSTALL_NON_MARKET_APPS, 0) == 1

    fun installSettingsIntent(ctx: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS)
        }

    fun startForegroundService(ctx: Context, intent: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(intent)
        else ctx.startService(intent)
    }

    fun contentLength(connection: URLConnection): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) connection.contentLengthLong
        else connection.contentLength.toLong()

    fun systemLocale(configuration: Configuration): Locale =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) configuration.locales[0]
        else {
            @Suppress("DEPRECATION")
            configuration.locale ?: Locale.getDefault()
        }

    fun localeTags(configuration: Configuration): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) configuration.locales.toLanguageTags()
        else systemLocale(configuration).toLanguageTag()
}
