package com.binaa.ocr.guard

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** إشعار من تطبيق بنك لم يفهمه الدفتر: يُحفظ نصه على الهاتف فقط، ليُنسخ ويُرسل فتُضاف صيغته. */
data class UnparsedNotice(val at: Long, val pkg: String, val title: String?, val text: String)

/** سجل محلي صغير (آخر 30، 7 أيام). لا إنترنت. نفس النص لا يتكرر. */
object BankUnparsedLog {

    private const val FILE = "bank_unparsed.json"
    private const val MAX = 30
    private const val KEEP_MS = 7L * 86_400_000L

    @Synchronized
    fun add(context: Context, n: UnparsedNotice) {
        val list = all(context)
        if (list.any { it.text == n.text && it.title == n.title }) return
        write(context, keep(list + n, System.currentTimeMillis()))
    }

    @Synchronized
    fun all(context: Context): List<UnparsedNotice> = runCatching {
        val f = File(context.filesDir, FILE)
        if (!f.exists()) return emptyList()
        val arr = JSONArray(f.readText())
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            UnparsedNotice(o.getLong("at"), o.getString("pkg"), o.optString("title").ifEmpty { null }, o.getString("text"))
        }
    }.getOrDefault(emptyList())

    @Synchronized
    fun clear(context: Context) {
        File(context.filesDir, FILE).delete()
    }

    /** الأحدث أولًا، آخر [MAX]، وما مضى عليه أكثر من 7 أيام يُحذف. */
    fun keep(list: List<UnparsedNotice>, now: Long): List<UnparsedNotice> =
        list.filter { now - it.at < KEEP_MS }.sortedByDescending { it.at }.take(MAX)

    /** للنسخ: كل إشعار بتطبيقه ووقته ونصه، مفصولة بسطر. */
    fun asText(list: List<UnparsedNotice>): String = list.joinToString("\n---\n") { n ->
        n.pkg + " @" + java.time.Instant.ofEpochMilli(n.at) + "\n" + listOfNotNull(n.title, n.text).joinToString("\n")
    }

    private fun write(context: Context, list: List<UnparsedNotice>) {
        val arr = JSONArray()
        list.forEach { n -> arr.put(JSONObject().put("at", n.at).put("pkg", n.pkg).put("title", n.title ?: "").put("text", n.text)) }
        val tmp = File(context.filesDir, "$FILE.tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(File(context.filesDir, FILE))
    }
}
