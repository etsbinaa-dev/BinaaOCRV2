package com.binaa.ocr.guard

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** سطر في «سجل السماع»: إشعار سمعه التطبيق (من بنك أو فيه مبلغ) وماذا حدث له. */
data class Heard(val at: Long, val pkg: String, val text: String, val result: String)

/**
 * 📡 «سجل السماع» للتشخيص: آخر 30 إشعارًا من بنك أو فيه مبلغ، مع النتيجة (دخل، مكرر، لم يُفهم، تطبيق غير معروف…).
 * على الهاتف فقط، لا إنترنت. يبيّن أين يضيع تحويل: لم يصل إلى التطبيق أصلًا، أم وصل ولم يدخل الدفتر.
 */
object ListenLog {

    private const val FILE = "listen_log.json"
    private const val MAX = 30

    const val ADDED = "ADDED"
    const val ADDED_OUT = "ADDED_OUT"
    const val DUPLICATE = "DUPLICATE"
    const val UNPARSED = "UNPARSED"
    const val UNKNOWN_APP = "UNKNOWN_APP"
    const val SUMMARY = "SUMMARY"
    const val NO_TEXT = "NO_TEXT"
    const val CONNECTED = "CONNECTED"
    const val ERROR = "ERROR"

    @Synchronized
    fun add(context: Context, h: Heard) {
        write(context, keep(all(context) + h.copy(text = h.text.replace('\n', ' ').take(120))))
    }

    @Synchronized
    fun all(context: Context): List<Heard> = runCatching {
        val f = File(context.filesDir, FILE)
        if (!f.exists()) return emptyList()
        val arr = JSONArray(f.readText())
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Heard(o.getLong("at"), o.getString("pkg"), o.optString("text"), o.getString("result"))
        }
    }.getOrDefault(emptyList())

    @Synchronized
    fun clear(context: Context) {
        File(context.filesDir, FILE).delete()
    }

    /** الأحدث أولًا، 30 على الأكثر. */
    fun keep(list: List<Heard>): List<Heard> = list.sortedByDescending { it.at }.take(MAX)

    /** للنسخ: سطر لكل إشعار (الوقت، التطبيق، النتيجة، النص). */
    fun asText(list: List<Heard>): String = list.joinToString("\n") { h ->
        java.time.Instant.ofEpochMilli(h.at).toString() + " | " + h.pkg + " | " + h.result + " | " + h.text
    }

    private fun write(context: Context, list: List<Heard>) {
        val arr = JSONArray()
        list.forEach { h -> arr.put(JSONObject().put("at", h.at).put("pkg", h.pkg).put("text", h.text).put("result", h.result)) }
        val tmp = File(context.filesDir, "$FILE.tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(File(context.filesDir, FILE))
    }
}
