package com.binaa.ocr.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * ⬆️ تحديث بضغطتين: ينزّل نسخة التحديث داخل التطبيق ثم يفتح نافذة أندرويد «تثبيت».
 * أندرويد لا يسمح بالتثبيت الصامت خارج المتجر: «تثبيت» تبقى ضغطة المالك (قرار المالك 27/12).
 */
object UpdateInstaller {

    /** ينزّل الـAPK إلى cache/updates. يُستدعى خارج الخيط الرئيسي. @return الملف، أو null عند الفشل. */
    fun download(context: Context, url: String): File? = runCatching {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val target = File(dir, "binaa-update.apk")
        val part = File(dir, "binaa-update.part")
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "BinaaOCR")
        }
        try {
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.use { input -> part.outputStream().use { input.copyTo(it) } }
        } finally {
            conn.disconnect()
        }
        if (part.length() < 1_000_000L || !part.renameTo(target)) { part.delete(); return null }
        target
    }.getOrNull()

    /** يمكن التثبيت؟ وإلا تُفتح صفحة «السماح بتثبيت التطبيقات» لـBinaa OCR (مرة واحدة). */
    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun openPermissionSettings(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    /** يفتح نافذة أندرويد «تثبيت» للملف المنزّل. */
    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".updates", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
