package com.binaa.ocr.guard

import android.content.Context
import com.binaa.ocr.core.archive.PaymentRecord
import com.binaa.ocr.core.archive.PaymentStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** تحويل وارد واحد كما أعلنه تطبيق البنك في إشعاره. */
data class BankEntry(
    val id: String,
    val at: Long,
    val provider: String,
    val cents: Long,
    val name: String?,
    val phone: String?,
    val ref: String?,
    /** OPEN = لم يُغلق؛ DONE = دين أُدخل في المحاسبة؛ DIRECT = شراء مباشر؛ MATCHED = طابق فاتورة بنك في تطبيق بناء (مسجّل مسبقًا)؛ OUT = مبلغ خرج منك ينتظر «أدخلته» (OUT_DONE) أو «شخصي» (OUT_SKIP)؛ AUTO = شراء مباشر أُغلق وحده (إيصال مطابق خلال ساعة). */
    val state: String = OPEN,
) {
    /** مبلغ خرج منك (لم يُغلق، أو «أدخلته»، أو «شخصي»): لا يُطابق إيصالًا ولا يُرسل إلى تطبيق بناء. */
    val outgoing: Boolean get() = state == OUT || state == OUT_DONE || state == OUT_SKIP || state == OUT_SWAP

    companion object {
        const val OPEN = "OPEN"
        const val DONE = "DONE"
        const val DIRECT = "DIRECT"
        const val MATCHED = "MATCHED"
        const val OUT = "OUT"
        const val OUT_DONE = "OUT_DONE"
        const val OUT_SKIP = "OUT_SKIP"
        const val AUTO = "AUTO"
        /** 🔄 تبديل بين بنكين (قيد OD واحد في المحاسبة): الوارد SWAP والصادر OUT_SWAP، يُغلقان ويُعادان معًا. */
        const val SWAP = "SWAP"
        const val OUT_SWAP = "OUT_SWAP"
    }
}

/**
 * «دفتر البنوك»: كل تحويل يصلك (بنكيلي، BIM، السداد، مصرفي، Click، BCI) من إشعار تطبيقه، في قائمة واحدة على الهاتف.
 * يبقى «لم يُغلق» حتى تضغط «أدخلته» أو «شراء مباشر». لا إنترنت. يُحذف ما مضى عليه 30 يومًا.
 * الإرسال منك، والمشتريات، وشحن البطاقة لا تدخل الدفتر.
 */
object BankLedger {

    private const val FILE = "bank_ledger.json"
    private const val SETTLED = "bank_ledger_settled"
    private const val MEMORY = "bank_ledger_memory"
    private const val AUTO_REASONS = "bank_ledger_auto_reasons"
    private const val ALIASES = "bank_ledger_aliases"
    private const val SWAPS = "bank_ledger_swaps"
    private const val AUTO_SEEN = "auto_seen"
    private const val GUARD_RECEIPTS = "guard_receipts"
    private const val GUARD_USED = "guard_used"
    const val AUTO_WINDOW_MS = 60L * 60_000L
    private const val KEEP_MS = 30L * 86_400_000L

    private val PACKAGES = mapOf(
        "mr.bpm.digitalbanking.consumer" to "BANKILY",
        // تطبيق بنكيلي الجديد.
        "com.a2a.bea_wallet" to "BANKILY",
        "mr.digi.sedad" to "SEDAD",
        "com.tagpay.mwallet.masrvi" to "MASRVI",
        "com.tagpay.mwallet.bnm.click" to "CLICK",
        "mr.next.bcipaymr" to "BCIPAY",
    )

    /** رسالة SMS من بنك (المرسل في عنوان الإشعار): «BMCI» = مصرفي. */
    fun smsProvider(title: String?): String? = when (title?.trim()?.uppercase()) {
        "BMCI", "MASRVI" -> "MASRVI"
        // «BCI PAY»: رسائل بصيغة السداد («أرسلتم مبلغ … لصالح …»).
        "BCI PAY", "BCIPAY", "BCI" -> "BCIPAY"
        else -> null
    }

    fun providerOf(pkg: String): String? = PACKAGES[pkg] ?: if ("bim" in pkg.lowercase()) "BIMBANK" else null

    // استلام (من عيّنات حقيقية لكل تطبيق)
    private val SENDER_BANKILY = Regex("""(?:Exp[ée]diteur|المرسل)\s*:\s*([^,\n]+),\s*(\d+)""")
    private val WASALAKUM = Regex("""وصلكم\s+من\s+(.+?)\s*\(\s*(\d+)\s*\)\s*مبلغ""")
    private val VOUS_A_ENVOYE = Regex("""(?:^|\n)\s*(.+?)\s+vous\s+a\s+envoy[ée]""", RegexOption.IGNORE_CASE)
    // السداد: «Vous avez reçu 164900.0 MRU de NOM ( 12345678 )» ⇒ وارد.
    private val RECU_DE = Regex("""Vous\s+avez\s+re[çc]u\s+[\d\s.,]+(?:MRU|أوقية)\s+de\s+(.+?)\s*\(\s*(\d{8})\s*\)""", RegexOption.IGNORE_CASE)
    private val ARSALA_LAKA = Regex("""أرسل\s+لك\s+(.+?)\s+(?:[\d.,]+\s*MRU|المبلغ)""")
    // السداد: «تم تعبئة رصيدكم بمبلغ … من الحساب البنكي رقم … (BMI)» ⇒ وارد إلى السداد من حساب بنكي
    private val RECHARGE = Regex("""تعبئة\s+رصيد""")
    private val RECHARGE_BANK = Regex("""الحساب\s+البنكي[^()\n]*\(\s*([A-Za-z]{2,10})\s*\)""")
    private val DEPOSIT = Regex("""يضاف\s+إلى\s+حسابك|إيداع\s+(?:نقود|مبلغ)""")
    // إرسال منك / مشتريات / شحن: لا تدخل الدفتر
    private val NBSP = Regex("[\u00A0\u2007\u202F]")
    private val OUTGOING = Regex("""B[ée]n[ée]ficiaire|المستفيد|تسديد\s+مشتريات|أرسلت|قمتم|Vous\s+avez\s+envoy|Vous\s+avez\s+pay|دفعتم""", RegexOption.IGNORE_CASE)
    private val AMOUNT = Regex("""(\d[\d\s]*(?:[.,]\d+)?)\s*(?:MRU|أوقية)""", RegexOption.IGNORE_CASE)
    private val REF = Regex("""REF\s*(\d+)|المرجع\s*[:(]?\s*(\d+)|معرف\s+المعاملة\s*:?\s*(\d+)""", RegexOption.IGNORE_CASE)
    // الصادر: اسم المستفيد إن وُجد
    private val BENEFICIARY = Regex("""(?:B[ée]n[ée]ficiaire|المستفيد)\s*:?\s*([^,\n:]+?)(?:\s*,\s*(\d+))?\s*(?:\n|$|,|\.)""", RegexOption.IGNORE_CASE)
    private val TO_NAME = Regex("""(?:إلى|à)\s+([^\d\n.,]{2,40}?)\s*(?:\(?\s*(\d{8})\s*\)?)""", RegexOption.IGNORE_CASE)
    // السداد: «أرسلتم مبلغ 400.0 أوقية جديدة لصالح الاسم ( 12345678 )»
    private val LISALIH = Regex("""لصالح\s+([^()\n]{2,60}?)\s*\(\s*(\d{8})\s*\)""")
    // السداد «PAIEMENT»: «Vous avez payé 1850.0 MRU à NOM DU COMMERCE» ⇒ صادر، الاسم = التاجر.
    private val PAYE_A = Regex("""pay[ée]\s+[\d\s.,]+(?:MRU|أوقية)\s+(?:à|a)\s+([^\n.]{2,60}?)\s*(?:\.|\n|$)""", RegexOption.IGNORE_CASE)
    // السداد «PAIEMENT» بالعربية: «دفعتم مبلغ 173.0 أوقية جديدة لصالح NOM» (تاجر، بلا رقم).
    private val LISALIH_NAME = Regex("""لصالح\s+([^()\n.]{2,60}?)\s*(?:\.|\n|$)""")
    private val PURCHASE = Regex("""تسديد\s+مشتريات|paiement""", RegexOption.IGNORE_CASE)
    private val TOPUP = Regex("""شحن\s+بطاق""")
    private val TASHKEEL = Regex("[\u064B-\u065F\u0670]")

    /** تحويل وارد من نص إشعار تطبيق بنك، أو null (ليس واردًا، أو صيغة غير معروفة). */
    fun parse(pkg: String, title: String?, text: String, postTime: Long, providerOverride: String? = null): BankEntry? {
        val provider = providerOverride ?: providerOf(pkg) ?: return null
        // المسافة الضيقة/غير المنكسرة بين الآلاف («450 000 MRU» في رسائل SMS) ⇒ مسافة عادية، وإلا قُرئ المبلغ «000».
        val t = (listOfNotNull(title, text).joinToString("\n")).replace(TASHKEEL, "").replace(NBSP, " ")
        var name: String? = null
        var phone: String? = null
        val incoming = when {
            SENDER_BANKILY.find(t)?.also { name = it.groupValues[1].trim(); phone = it.groupValues[2] } != null -> true
            WASALAKUM.find(t)?.also { name = it.groupValues[1].trim(); phone = it.groupValues[2] } != null -> true
            RECU_DE.find(t)?.also { name = it.groupValues[1].trim(); phone = it.groupValues[2] } != null -> true
            VOUS_A_ENVOYE.find(t)?.also { name = it.groupValues[1].trim() } != null -> true
            ARSALA_LAKA.find(t)?.also { name = it.groupValues[1].trim() } != null -> true
            RECHARGE.containsMatchIn(t) -> { name = "تعبئة" + (RECHARGE_BANK.find(t)?.let { " من " + it.groupValues[1] } ?: ""); true }
            DEPOSIT.containsMatchIn(t) -> true
            OUTGOING.containsMatchIn(t) -> false
            // بنكيلي يكتب أحيانًا «تحويل أموال — المبلغ» فقط: نعدّه واردًا (الشك = سطر زائد تغلقه، لا دفعة ضائعة).
            provider == "BANKILY" && "تحويل" in t -> true
            else -> false
        }
        if (!incoming) {
            // مبلغ خرج منك: يُحفظ للعرض فقط (لا يُرسل إلى تطبيق بناء ولا يُحسب في «لم يُغلق»).
            if (!OUTGOING.containsMatchIn(t)) return null
            val outCents = AMOUNT.find(t)?.groupValues?.get(1)?.replace(" ", "")?.replace(',', '.')?.toDoubleOrNull()
                ?.let { Math.round(it * 100) }?.takeIf { it > 0 } ?: return null
            var outName: String? = null
            var outPhone: String? = null
            when {
                PAYE_A.find(t)?.also { outName = it.groupValues[1].trim() } != null -> Unit
                BENEFICIARY.find(t)?.also { outName = it.groupValues[1].trim(); outPhone = it.groupValues[2].ifEmpty { null } } != null -> Unit
                TO_NAME.find(t)?.also { outName = it.groupValues[1].trim(); outPhone = it.groupValues[2].ifEmpty { null } } != null -> Unit
                LISALIH.find(t)?.also { outName = it.groupValues[1].trim(); outPhone = it.groupValues[2] } != null -> Unit
                LISALIH_NAME.find(t)?.also { outName = it.groupValues[1].trim() } != null -> Unit
                TOPUP.containsMatchIn(t) -> outName = "شحن بطاقة"
                PURCHASE.containsMatchIn(t) -> outName = "مشتريات"
            }
            val outRef = REF.find(t)?.let { m -> m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }.orEmpty() }?.takeIf { it.isNotEmpty() }
            val outId = "OUT|$provider|$outCents|" + (outRef ?: (postTime / 60_000).toString())
            return BankEntry(outId, postTime, provider, outCents, outName?.take(60), outPhone, outRef, BankEntry.OUT)
        }
        val cents = AMOUNT.find(t)?.groupValues?.get(1)?.replace(" ", "")?.replace(',', '.')?.toDoubleOrNull()
            ?.let { Math.round(it * 100) }?.takeIf { it > 0 } ?: return null
        val ref = REF.find(t)?.let { m -> m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }.orEmpty() }?.takeIf { it.isNotEmpty() }
        val id = "$provider|$cents|" + (ref ?: (postTime / 60_000).toString())
        return BankEntry(id, postTime, provider, cents, name?.take(60), phone, ref)
    }

    /**
     * ربط الدفتر بالإيصالات المحفوظة: سطر وارد (ليس OUT) وإيصال ليس «صادر» بنفس المبلغ بالضبط ونفس اليوم ونفس البنك إن عُرف.
     * كل سطر يأخذ إيصالًا واحدًا على الأكثر، وكل إيصال سطرًا واحدًا (الأقدم مع الأقدم).
     * @return معرّف سطر الدفتر ← الإيصال المرتبط به.
     */
    fun links(entries: List<BankEntry>, receipts: List<PaymentRecord>, zone: ZoneId = ZoneId.systemDefault()): Map<String, PaymentRecord> {
        val free = receipts.sortedBy { it.savedAtMillis }.toMutableList()
        val out = LinkedHashMap<String, PaymentRecord>()
        // الاتجاه نفسه: الوارد مع إيصال وارد، والصادر (OUT) مع لقطة إيصال صادر — فلا تظهر اللقطة بطاقة ثانية لنفس الدفعة.
        entries.sortedBy { it.at }.forEach { e ->
            val day = Instant.ofEpochMilli(e.at).atZone(zone).toLocalDate().toString()
            val match = free.firstOrNull { (it.direction == "OUTGOING") == e.outgoing && it.amountCents == e.cents && it.date == day && (it.provider == null || it.provider == e.provider) }
            if (match != null) { free.remove(match); out[e.id] = match }
        }
        return out
    }

    /**
     * بيع مباشر: سطر مفتوح وإيصاله المرتبط (نفس المبلغ والبنك) بين وقتيهما ساعة على الأكثر.
     * وقت الإيصال = التاريخ والساعة المقروءان منه، وإلا وقت حفظه.
     */
    fun autoMatches(entries: List<BankEntry>, receipts: List<PaymentRecord>, zone: ZoneId = ZoneId.systemDefault(), windowMs: Long = AUTO_WINDOW_MS): Map<String, PaymentRecord> {
        val byId = entries.associateBy { it.id }
        return links(entries, receipts, zone).filter { (id, r) ->
            val e = byId.getValue(id)
            val receiptAt = r.time?.let { t -> runCatching { LocalDateTime.parse(r.date + "T" + t).atZone(zone).toInstant().toEpochMilli() }.getOrNull() } ?: r.savedAtMillis
            e.state == BankEntry.OPEN && abs(receiptAt - e.at) <= windowMs
        }
    }

    /**
     * يُغلق وحده كل بيع مباشر ([autoMatches]) بحالة AUTO، مرة واحدة لكل سطر: ما أعدت فتحه بيدك لا يُغلق ثانية.
     * @return معرّفات الإيصالات المرتبطة بما أُغلق الآن (لتُنقل إلى الأرشيف).
     */
    @Synchronized
    fun autoClose(context: Context, receipts: List<PaymentRecord>): List<String> {
        val prefs = context.getSharedPreferences(SETTLED, Context.MODE_PRIVATE)
        val seen = prefs.getStringSet(AUTO_SEEN, emptySet()).orEmpty()
        val matches = autoMatches(all(context), receipts).filterKeys { it !in seen }
        if (matches.isEmpty()) return emptyList()
        write(context, all(context).map { if (it.id in matches) it.copy(state = BankEntry.AUTO) else it })
        matches.keys.forEach { LedgerNotifier.cancel(context, it) }
        all(context).filter { it.id in matches }.forEach { countHabit(context, it, BankEntry.AUTO, +1) }
        prefs.edit().putStringSet(AUTO_SEEN, seen + matches.keys).apply()
        matches.forEach { (id, r) -> setAutoReason(context, id, "S|" + r.name) }
        return matches.values.map { it.id }
    }

    /** أقرب سطر مفتوح لبيع مباشر: نفس البنك والمبلغ، والفرق ساعة على الأكثر، ولم يُعد فتحه بيدك. */
    fun directMatch(entries: List<BankEntry>, provider: String, cents: Long, at: Long, seen: Set<String> = emptySet(), windowMs: Long = AUTO_WINDOW_MS): BankEntry? =
        entries.filter { it.state == BankEntry.OPEN && it.id !in seen && it.provider == provider && it.cents == cents && abs(it.at - at) <= windowMs }
            .minByOrNull { abs(it.at - at) }

    /**
     * إيصال قرأه الحارس (صورة واتساب) يطابق سطرًا مفتوحًا ⇒ بيع مباشر: يُغلق السطر (AUTO) بلا إشعار.
     * @return true إن أُغلق سطر (فلا حاجة لإشعار الحارس).
     */
    @Synchronized
    fun closeDirect(context: Context, provider: String, cents: Long, at: Long): Boolean {
        val prefs = context.getSharedPreferences(SETTLED, Context.MODE_PRIVATE)
        val seen = prefs.getStringSet(AUTO_SEEN, emptySet()).orEmpty()
        val match = directMatch(all(context), provider, cents, at, seen) ?: return false
        setState(context, match.id, BankEntry.AUTO)
        prefs.edit().putStringSet(AUTO_SEEN, seen + match.id).apply()
        setAutoReason(context, match.id, "G|$at")
        return true
    }

    /** لماذا أُغلق «تلقائي»: S|اسم الإيصال المحفوظ، أو G|وقت إيصال الحارس (ملّي ثانية). يُعرض في «المغلق». */
    private fun setAutoReason(context: Context, id: String, reason: String) {
        context.getSharedPreferences(AUTO_REASONS, Context.MODE_PRIVATE).edit().putString(id, reason).apply()
    }

    fun autoReason(context: Context, id: String): String? =
        context.getSharedPreferences(AUTO_REASONS, Context.MODE_PRIVATE).getString(id, null)

    /** سطر مفتوح (وارد أو صادر) بنفس البنك والمبلغ، والفرق ساعة على الأكثر: الأقرب وقتًا. لا يغيّر شيئًا. */
    fun findMatch(entries: List<BankEntry>, provider: String, cents: Long, at: Long, windowMs: Long = AUTO_WINDOW_MS): BankEntry? =
        entries.filter { (it.state == BankEntry.OPEN || it.state == BankEntry.OUT) && it.provider == provider && it.cents == cents && abs(it.at - at) <= windowMs }
            .minByOrNull { abs(it.at - at) }

    /** صورة إيصال لها تحويل في الدفتر؟ (لإسكات تنبيه الحارس المكرر فقط، بلا إغلاق.) */
    fun hasMatch(context: Context, provider: String, cents: Long, at: Long): Boolean = findMatch(all(context), provider, cents, at) != null

    /** إيصال نبّه عنه الحارس قبل وصول إشعار البنك: يُحفظ ساعتين، فإن وصل الإشعار المطابق يُغلق ويُسحب إشعار الحارس. */
    @Synchronized
    fun rememberReceipt(context: Context, provider: String, cents: Long, at: Long, notificationId: Int) {
        val prefs = context.getSharedPreferences(SETTLED, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val kept = prefs.getStringSet(GUARD_RECEIPTS, emptySet()).orEmpty().filter { fresh(it, now) }
        prefs.edit().putStringSet(GUARD_RECEIPTS, (kept + "$provider|$cents|$at|$notificationId").toSet()).apply()
    }

    /**
     * بعد وصول إشعار بنك: كل إيصال حارس محفوظ يطابق سطرًا مفتوحًا ⇒ يُسحب تنبيه الحارس المكرر (بلا إغلاق: تنبيه الدفتر يكفي).
     * @return معرّفات إشعارات الحارس التي يجب سحبها.
     */
    @Synchronized
    fun matchRememberedReceipts(context: Context): List<Int> {
        val prefs = context.getSharedPreferences(SETTLED, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val cancelled = mutableListOf<Int>()
        val left = prefs.getStringSet(GUARD_RECEIPTS, emptySet()).orEmpty().filter { fresh(it, now) }.filterNot { item ->
            val p = item.split("|")
            val closed = p.size == 4 && hasMatch(context, p[0], p[1].toLong(), p[2].toLong())
            if (closed) cancelled += p[3].toInt()
            closed
        }
        prefs.edit().putStringSet(GUARD_RECEIPTS, left.toSet()).apply()
        return cancelled
    }

    /**
     * [closeDirect] مرة واحدة لكل إيصال (البنك والمبلغ والدقيقة): إيصال أغلق سطرًا لا يُغلق سطرًا ثانيًا بنفس المبلغ.
     */
    @Synchronized
    fun closeDirectOnce(context: Context, provider: String, cents: Long, at: Long): Boolean {
        val prefs = context.getSharedPreferences(SETTLED, Context.MODE_PRIVATE)
        val key = "$provider|$cents|${at / 60_000}"
        val used = prefs.getStringSet(GUARD_USED, emptySet()).orEmpty()
        if (key in used) return false
        if (!closeDirect(context, provider, cents, at)) return false
        prefs.edit().putStringSet(GUARD_USED, used + key).apply()
        return true
    }

    private fun fresh(item: String, now: Long) = item.split("|").getOrNull(2)?.toLongOrNull()?.let { now - it < 2 * AUTO_WINDOW_MS } == true

    /** [autoClose] على الإيصالات المحفوظة في الهاتف، وأرشفة إيصال كل ما أُغلق (يُستدعى عند وصول إشعار بنك). */
    fun autoCloseSaved(context: Context) {
        val store = PaymentStore(File(context.filesDir, PaymentStore.DIR_NAME))
        autoClose(context, store.list()).forEach { store.markEntered(it) }
    }

    @Synchronized
    fun all(context: Context): List<BankEntry> = runCatching {
        val f = File(context.filesDir, FILE)
        if (!f.exists()) return emptyList()
        val arr = JSONArray(f.readText())
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            BankEntry(
                o.getString("id"), o.getLong("at"), o.getString("provider"), o.getLong("cents"),
                o.optString("name").ifEmpty { null }, o.optString("phone").ifEmpty { null }, o.optString("ref").ifEmpty { null },
                o.optString("state", BankEntry.OPEN),
            )
        }
    }.getOrDefault(emptyList())

    /** @return true إن أُضيف سطر جديد (لا مكرر). */
    @Synchronized
    fun add(context: Context, entry: BankEntry): Boolean {
        val list = all(context)
        if (list.any { it.id == entry.id }) return false
        // ✏️ اسم كتبته من قبل لنفس الحساب (البنك + الرقم) يحلّ محل اسم الإشعار.
        val e = withAlias(entry, aliasOf(context, entry))
        write(context, list + e)
        return true
    }

    /** مفتاح الحساب: البنك + الرقم. بلا رقم ⇒ null (لا تذكّر: الاسم وحده قد يحمله غيره). */
    fun aliasKey(provider: String, phone: String?): String? = phone?.trim()?.takeIf { it.isNotEmpty() }?.let { "$provider|$it" }

    /** القيمة المحفوظة: «الاسم المكتوب\nالاسم الأصلي». */
    fun withAlias(e: BankEntry, stored: String?): BankEntry =
        stored?.substringBefore('\n')?.takeIf { it.isNotBlank() }?.let { e.copy(name = it) } ?: e

    private fun aliasOf(context: Context, e: BankEntry): String? =
        aliasKey(e.provider, e.phone)?.let { context.getSharedPreferences(ALIASES, Context.MODE_PRIVATE).getString(it, null) }

    /**
     * 🧠 ذاكرة الزبون: لكل اسم مرسل، كم مرة أُغلق «دين أُدخل» وكم مرة «شراء مباشر» (والتلقائي).
     * إعادة الفتح تُنقص ما زيد. على الهاتف فقط.
     */
    private fun countHabit(context: Context, e: BankEntry, state: String, delta: Int) {
        val name = e.name?.takeIf { !e.outgoing } ?: return
        val kind = when (state) { BankEntry.DONE -> 0; BankEntry.DIRECT, BankEntry.AUTO -> 1; else -> return }
        val prefs = context.getSharedPreferences(MEMORY, Context.MODE_PRIVATE)
        val key = habitKey(name)
        val c = prefs.getString(key, "0,0")!!.split(",").map { it.toIntOrNull() ?: 0 }.toMutableList()
        while (c.size < 2) c += 0
        c[kind] = (c[kind] + delta).coerceAtLeast(0)
        prefs.edit().putString(key, c.joinToString(",")).apply()
    }

    /** (دين، شراء مباشر) لهذا الاسم. */
    fun habitOf(context: Context, name: String?): Pair<Int, Int> {
        name ?: return 0 to 0
        val c = context.getSharedPreferences(MEMORY, Context.MODE_PRIVATE).getString(habitKey(name), null)?.split(",")?.map { it.toIntOrNull() ?: 0 }
        return (c?.getOrNull(0) ?: 0) to (c?.getOrNull(1) ?: 0)
    }

    /**
     * 🔄 الطرف الآخر لتبديل محتمل: وارد مفتوح ⇄ صادر مفتوح، بالمبلغ نفسه، في اليوم نفسه، من بنك آخر. الأقرب وقتًا
     * (التبديل عادة في الساعة نفسها، ويتأخر أحيانًا لعطل في أحد التطبيقات). لا يغيّر شيئًا.
     */
    fun swapPartner(entries: List<BankEntry>, e: BankEntry, zone: ZoneId = ZoneId.systemDefault()): BankEntry? {
        if (e.state != BankEntry.OPEN && e.state != BankEntry.OUT) return null
        val want = if (e.state == BankEntry.OPEN) BankEntry.OUT else BankEntry.OPEN
        val day = Instant.ofEpochMilli(e.at).atZone(zone).toLocalDate()
        return entries.filter {
            it.state == want && it.cents == e.cents && it.provider != e.provider &&
                Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() == day
        }.minByOrNull { abs(it.at - e.at) }
    }

    /** 🔄 «تبديل (OD)»: يُغلق الوارد والصادر معًا، ويُحفظ أنهما زوج (لإعادتهما معًا). */
    @Synchronized
    fun swap(context: Context, inId: String, outId: String) {
        val list = all(context)
        val a = list.firstOrNull { it.id == inId && it.state == BankEntry.OPEN } ?: return
        val b = list.firstOrNull { it.id == outId && it.state == BankEntry.OUT } ?: return
        write(context, list.map { when (it.id) { a.id -> it.copy(state = BankEntry.SWAP); b.id -> it.copy(state = BankEntry.OUT_SWAP); else -> it } })
        context.getSharedPreferences(SWAPS, Context.MODE_PRIVATE).edit().putString(a.id, b.id).putString(b.id, a.id).apply()
        LedgerNotifier.cancel(context, a.id)
        LedgerNotifier.cancel(context, b.id)
    }

    fun swapPartnerId(context: Context, id: String): String? =
        context.getSharedPreferences(SWAPS, Context.MODE_PRIVATE).getString(id, null)

    /** ↩ إعادة تبديل: يعود الطرفان معًا (الوارد مفتوحًا، والصادر ينتظر). */
    @Synchronized
    fun unswap(context: Context, id: String) {
        val prefs = context.getSharedPreferences(SWAPS, Context.MODE_PRIVATE)
        val ids = setOfNotNull(id, prefs.getString(id, null))
        write(context, all(context).map {
            when {
                it.id !in ids -> it
                it.state == BankEntry.SWAP -> it.copy(state = BankEntry.OPEN)
                it.state == BankEntry.OUT_SWAP -> it.copy(state = BankEntry.OUT)
                else -> it
            }
        })
        prefs.edit().apply { ids.forEach { remove(it) } }.apply()
    }

    fun habitKey(name: String) = name.trim().replace(Regex("\\s+"), " ").lowercase()

    /** اقتراح من العادة: 3 مرات على الأقل، وأكثر من الخيار الآخر. DIRECT أو DONE أو null. */
    fun suggestion(done: Int, direct: Int): String? = when {
        direct >= 3 && direct > done -> BankEntry.DIRECT
        done >= 3 && done > direct -> BankEntry.DONE
        else -> null
    }

    @Synchronized
    fun setState(context: Context, id: String, state: String) {
        val before = all(context)
        write(context, before.map { if (it.id == id) it.copy(state = state) else it })
        before.firstOrNull { it.id == id }?.let { prev -> countHabit(context, prev, prev.state, -1); countHabit(context, prev, state, +1) }
        if (state != BankEntry.OPEN && state != BankEntry.OUT) LedgerNotifier.cancel(context, id)
    }

    /** ✏️ اسم يكتبه المالك بيده (إيداع بلا اسم، أو تصحيح). فارغ ⇒ بلا اسم. */
    @Synchronized
    fun setName(context: Context, id: String, name: String) {
        val clean = name.trim().replace(Regex("\\s+"), " ").take(60).ifEmpty { null }
        val list = all(context)
        val target = list.firstOrNull { it.id == id } ?: return
        val key = aliasKey(target.provider, target.phone)
        if (key == null) { write(context, list.map { if (it.id == id) it.copy(name = clean) else it }); return }
        // 🧠 الحساب له رقم: يُتذكّر الاسم لكل تحويل قادم من نفس البنك والرقم، ويُطبّق على ما في الدفتر منه الآن.
        val prefs = context.getSharedPreferences(ALIASES, Context.MODE_PRIVATE)
        val stored = prefs.getString(key, null)
        val original = stored?.substringAfter('\n', "")?.ifEmpty { null } ?: target.name
        val newName = if (clean == null || clean == original) {
            prefs.edit().remove(key).apply()
            original // مسح الاسم ⇒ يعود الاسم الأصلي ولا يُتذكّر شيء
        } else {
            prefs.edit().putString(key, clean + "\n" + original.orEmpty()).apply()
            clean
        }
        write(context, list.map { if (aliasKey(it.provider, it.phone) == key) it.copy(name = newName) else it })
    }

    private fun write(context: Context, list: List<BankEntry>) {
        val now = System.currentTimeMillis()
        val arr = JSONArray()
        list.filter { now - it.at < KEEP_MS }.sortedByDescending { it.at }.forEach { e ->
            arr.put(
                JSONObject().put("id", e.id).put("at", e.at).put("provider", e.provider).put("cents", e.cents)
                    .put("name", e.name ?: "").put("phone", e.phone ?: "").put("ref", e.ref ?: "").put("state", e.state),
            )
        }
        val f = File(context.filesDir, FILE)
        val tmp = File(context.filesDir, "$FILE.tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(f)
    }
}
