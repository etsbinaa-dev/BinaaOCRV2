package com.binaa.ocr.guard

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import kotlin.concurrent.thread

/**
 * 🔗 إرسال «دفتر البنوك» إلى تطبيق بناء (قرار المالك 24/12 — الإنترنت لهذا فقط):
 * التحويلات الواردة (البنك، المبلغ، اسم المرسل ورقمه، المرجع، الوقت) — بلا صور ولا أي شيء آخر.
 * تطبيق بناء يطابقها مع فواتير البنوك؛ ما طابق يعود في الرد فيُغلق هنا «مسجّل مسبقًا» (MATCHED).
 * الربط بلمسة من تطبيق بناء: binaaocr://link?t=<رمز>&u=<عنوان التطبيق>.
 */
object BankSync {

    private const val PREFS = "bank_sync"
    private const val KEY_TOKEN = "token"
    private const val KEY_URL = "url"
    private const val KEY_LAST = "last_ok"
    private const val KEY_ERROR = "last_error"
    private const val WINDOW_MS = 7L * 86_400_000L

    @Volatile
    private var running = false

    fun link(context: Context, token: String, url: String): Boolean {
        if (!Regex("^[0-9a-f]{64}$").matches(token)) return false
        if (!url.startsWith("https://")) return false
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_TOKEN, token).putString(KEY_URL, url.trimEnd('/')).remove(KEY_ERROR).apply()
        syncAsync(context)
        return true
    }

    fun linked(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TOKEN, null) != null

    /** آخر مزامنة ناجحة (ms) أو 0، وآخر خطأ إن وُجد */
    fun status(context: Context): Pair<Long, String?> {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return p.getLong(KEY_LAST, 0L) to p.getString(KEY_ERROR, null)
    }

    fun syncAsync(context: Context) {
        val app = context.applicationContext
        thread(name = "bank-sync", isDaemon = true) { runCatching { sync(app) } }
    }

    /** يرسل تحويلات آخر 7 أيام (الخادم يتجاهل المكرر)، ويغلق ما طابق فاتورة. */
    fun sync(context: Context) {
        if (running) return
        running = true
        try {
            val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val token = p.getString(KEY_TOKEN, null) ?: return
            val base = p.getString(KEY_URL, null) ?: return
            val now = System.currentTimeMillis()
            val entries = BankLedger.all(context).filter { now - it.at < WINDOW_MS && !it.outgoing && it.state != BankEntry.SWAP }
            val arr = JSONArray()
            entries.forEach { e ->
                arr.put(
                    JSONObject()
                        .put("source_id", e.id)
                        .put("provider", e.provider)
                        .put("amount_mru", e.cents / 100.0)
                        .put("sender_name", e.name ?: "")
                        .put("sender_phone", e.phone ?: "")
                        .put("ref", e.ref ?: "")
                        .put("received_at", Instant.ofEpochMilli(e.at).toString()),
                )
            }
            val conn = (URL("$base/api/public/hooks/bank-transfer").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 30_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("x-bank-token", token)
            }
            try {
                conn.outputStream.use { it.write(JSONObject().put("transfers", arr).toString().toByteArray()) }
                val code = conn.responseCode
                if (code == 401) {
                    p.edit().putString(KEY_ERROR, "الربط مرفوض — أعد الربط من تطبيق بناء").apply()
                    return
                }
                if (code !in 200..299) {
                    p.edit().putString(KEY_ERROR, "خطأ $code").apply()
                    return
                }
                val resp = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                val closed = resp.optJSONArray("closed") ?: JSONArray()
                val ids = (0 until closed.length()).map { closed.getString(it) }.toSet()
                entries.filter { it.id in ids && it.state == BankEntry.OPEN }
                    .forEach { BankLedger.setState(context, it.id, BankEntry.MATCHED) }
                p.edit().putLong(KEY_LAST, System.currentTimeMillis()).remove(KEY_ERROR).apply()
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_ERROR, "لا اتصال").apply()
        } finally {
            running = false
        }
    }
}
