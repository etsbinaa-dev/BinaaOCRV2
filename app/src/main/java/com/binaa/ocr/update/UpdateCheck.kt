package com.binaa.ocr.update

import android.content.Context
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

/** نسخة منشورة: رقم البناء، وبصمة الكود (7 أحرف)، ورابط تنزيل الـAPK. */
data class Release(val build: Int, val sha: String, val url: String)

/**
 * ⬆️ «نسخة جديدة جاهزة»: يقرأ قائمة النسخ المنشورة (العامة) على GitHub، مرة كل 3 ساعات على الأكثر.
 * لا يُرسل شيئًا من بيانات المالك ولا من الدفتر (قرار المالك 26/12). أي فشل ⇒ لا شريط.
 */
object UpdateCheck {

    private const val API = "https://api.github.com/repos/etsbinaa-dev/BinaaOCRV2/releases?per_page=10"
    private const val PREFS = "update_check"
    private const val EVERY_MS = 3 * 3_600_000L
    private val TAG = Regex("""v2-build-(\d+)""")
    private val ASSET = Regex("""binaa-ocr-v2-([0-9a-f]{7})\.apk""")

    /** «2.0.0-alpha1+0a931b0» أو «…-debug» ⇒ «0a931b0»؛ بناء محلي ⇒ null. */
    fun currentSha(versionName: String): String? =
        versionName.substringAfter('+', "").substringBefore('-').takeIf { it.length == 7 && it.all { c -> c.isLetterOrDigit() } }

    /** من (وسم، اسم الملف، رابط): أحدث بناء له APK. */
    fun pickLatest(items: List<Triple<String, String, String>>): Release? = items.mapNotNull { (tag, asset, url) ->
        val n = TAG.find(tag)?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
        val sha = ASSET.find(asset)?.groupValues?.get(1) ?: return@mapNotNull null
        Release(n, sha, url)
    }.maxByOrNull { it.build }

    /**
     * أحدث نسخة إن كان رقم بنائها أكبر من الذي على الهاتف ([versionCode] = رقم البناء نفسه)، وإلا null.
     * يُستدعى خارج الخيط الرئيسي.
     */
    fun newer(context: Context, versionName: String, versionCode: Int, now: Long = System.currentTimeMillis(), force: Boolean = false): Release? {
        val mine = currentSha(versionName) ?: return null
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        var latest = cached(prefs)
        if (force || latest == null || now - prefs.getLong("at", 0L) > EVERY_MS) {
            fetch()?.let { r ->
                latest = r
                prefs.edit().putLong("at", now).putInt("build", r.build).putString("sha", r.sha).putString("url", r.url).apply()
            }
        }
        return latest?.takeIf { isNewer(it, mine, versionCode) }
    }

    /** أحدث فعلًا: بناء أكبر وبصمة مختلفة (لا يُعرض شريط لنسخة أقدم أو للنسخة نفسها). */
    fun isNewer(r: Release, mineSha: String, mineBuild: Int) = r.sha != mineSha && r.build > mineBuild

    private fun cached(prefs: android.content.SharedPreferences): Release? {
        val sha = prefs.getString("sha", null) ?: return null
        val url = prefs.getString("url", null) ?: return null
        return Release(prefs.getInt("build", 0), sha, url)
    }

    private fun fetch(): Release? = runCatching {
        val conn = (URL(API).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "BinaaOCR")
        }
        try {
            if (conn.responseCode !in 200..299) return null
            val arr = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
            val items = (0 until arr.length()).mapNotNull { i ->
                val o = arr.getJSONObject(i)
                if (o.optBoolean("draft")) return@mapNotNull null
                val asset = o.optJSONArray("assets")?.optJSONObject(0) ?: return@mapNotNull null
                Triple(o.optString("tag_name"), asset.optString("name"), asset.optString("browser_download_url"))
            }
            pickLatest(items)
        } finally {
            conn.disconnect()
        }
    }.getOrNull()
}
