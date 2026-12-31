package com.binaa.ocr.guard

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.binaa.ocr.R
import com.binaa.ocr.core.archive.PaymentStore
import com.binaa.ocr.core.receipt.FieldStatus
import com.binaa.ocr.core.receipt.Provider
import com.binaa.ocr.core.receipt.ReceiptReader
import com.binaa.ocr.core.receipt.ReceiptReading
import com.binaa.ocr.intake.IntakeActivity
import com.binaa.ocr.ocr.MlKitOcrAdapter

/**
 * يقرأ الصور التي أُضيفت إلى المعرض منذ آخر مرة، من مجلدين فقط:
 * - صور WhatsApp الواردة (لا «Sent»: ما أرسله المالك نفسه لا يدخل المعرض أصلًا).
 * - لقطات الشاشة.
 * إن كانت إيصال دفع معروفًا (تطبيق معروف ومبلغ): إشعار «إيصال جديد — لم يُدخل». غير ذلك يُتجاهل بلا أثر.
 * لا نسخ للصورة، ولا سجلات، ولا نص يُحفظ: فقط علامة «آخر صورة قُرئت».
 */
class GuardScanner(private val context: Context) {

    private enum class Source { WHATSAPP, SCREENSHOT }

    /** نتيجة آخر فحص، تُعرض في بطاقة الحارس للتشخيص (أعداد ومجلد فقط، لا صور ولا نصوص). */
    data class Stats(val at: Long, val images: Int, val matched: Int, val receipts: Int, val otherFolder: String?)

    fun scan(): Stats {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val since = prefs.getLong(KEY_SINCE, 0L)
        if (since <= 0L) { markBaseline(context); return save(prefs, Stats(System.currentTimeMillis(), 0, 0, 0, null)) }
        var images = 0
        var otherFolder: String? = null
        var receipts = 0
        val doneAtSince = prefs.getStringSet(KEY_DONE_IDS, emptySet()).orEmpty()

        data class Row(val id: Long, val added: Long, val source: Source)
        val rows = mutableListOf<Row>()
        val projection = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_ADDED, MediaStore.Images.Media.RELATIVE_PATH)
        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, projection,
            "${MediaStore.Images.Media.DATE_ADDED} >= ?", arrayOf(since.toString()),
            "${MediaStore.Images.Media.DATE_ADDED} ASC",
        )?.use { c ->
            while (c.moveToNext() && rows.size < MAX_PER_RUN) {
                val id = c.getLong(0)
                val added = c.getLong(1)
                if (added == since && id.toString() in doneAtSince) continue
                images++
                val path = c.getString(2).orEmpty()
                val source = sourceOf(path)
                if (source == null) { otherFolder = path; continue }
                rows += Row(id, added, source)
            }
        }
        if (rows.isEmpty()) return save(prefs, Stats(System.currentTimeMillis(), images, 0, 0, otherFolder))

        MlKitOcrAdapter().use { ocr ->
            for (row in rows) {
                if (Thread.currentThread().isInterrupted) break
                val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, row.id)
                // 👪 صورة من مجموعة واتساب (عائلة…): ليست دفعة زبون ⇒ لا حفظ ولا تنبيه.
                val group = row.source == Source.WHATSAPP && runCatching { WhatsAppNameListener.fromGroupOnly(context, row.added * 1000) }.getOrDefault(false)
                if (!group) read(ocr, uri, row.source)?.let { (it, toAccount) ->
                    receipts++
                    // صورة (واتساب أو لقطة) تطابق تحويلًا في الدفتر (نفس البنك والمبلغ، خلال ساعة): تنبيه الدفتر وصلك ⇒ لا تنبيه ثانٍ.
                    // لا إغلاق: نوع الدفعة تحدده فاتورة تطبيق بناء، لا الصورة (قاعدة المالك 26/12).
                    val direct = directKey(it, row.added * 1000)
                    if (direct != null && runCatching { BankLedger.hasMatch(context, direct.first, direct.second, direct.third) }.getOrDefault(false)) return@let
                    // نفس العملية محفوظة (للإدخال/الأرشيف) أو نُبّه عنها من قبل (صورة ثم لقطة لها): لا إشعار ثانٍ.
                    if (!alreadyKnown(prefs, it)) {
                        // 🏦 تحويل إلى رقم حساب بنكي (لا هاتف): لا يُنسب لآخر من أرسل صورة في واتساب، يبقى «من واتساب» (قرار المالك 31/12).
                        val name = if (row.source == Source.WHATSAPP && !toAccount) WhatsAppNameListener.nameNear(context, row.added * 1000) else null
                        // 📎 يُحفظ وحده في التطبيق (يظهر في الدفتر بلا ضغطة)، والإشعار للعلم (قرار المالك 28/12).
                        runCatching { autoSave(uri, it, row.source, name) }
                        notifyReceipt(row.id, uri, it, row.source, name)
                        // إن وصل إشعار البنك بعدها: يُغلق وحده ويُسحب هذا الإشعار.
                        if (direct != null) runCatching { BankLedger.rememberReceipt(context, direct.first, direct.second, direct.third, notificationId(row.id)) }
                    }
                }
                // العلامة تتقدم بعد قراءة كل صورة: لا تُقرأ مرتين، ولا تضيع إن توقف التشغيل في الوسط.
                val current = prefs.getLong(KEY_SINCE, 0L)
                val done = if (row.added == current) prefs.getStringSet(KEY_DONE_IDS, emptySet()).orEmpty() + row.id.toString() else setOf(row.id.toString())
                prefs.edit().putLong(KEY_SINCE, row.added).putStringSet(KEY_DONE_IDS, done).apply()
            }
        }
        return save(prefs, Stats(System.currentTimeMillis(), images, rows.size, receipts, otherFolder))
    }

    /**
     * مفتاح العملية: البنك + المبلغ + التاريخ + الوقت (HH:MM). الوقت يفرّق بين دفعتين بنفس المبلغ في اليوم نفسه
     * (زبونان دفعا 20,000 بنكيلي)، فلا تُخفى دفعة حقيقية. بلا مبلغ أو تاريخ ⇒ null (لا منع).
     */
    private fun keyOf(r: ReceiptReading): String? {
        val amount = (r.amount.value ?: r.amount.candidates.firstOrNull())?.cents ?: return null
        val date = (r.date.value ?: r.date.candidates.firstOrNull())?.date ?: return null
        val provider = (r.provider.value ?: r.provider.candidates.firstOrNull())?.name.orEmpty()
        val time = (r.date.value ?: r.date.candidates.firstOrNull())?.time
            ?.let { t -> t.hour.toString().padStart(2, '0') + ":" + t.minute.toString().padStart(2, '0') }.orEmpty()
        return "$provider|$amount|$date|$time"
    }

    /**
     * إيصال واضح (مبلغ مؤكد، وتاريخ، وبنك) ⇒ يُنسخ ويُحفظ في «للإدخال» كما قُرئ، فيظهر في الدفتر وحده.
     * نفس الصورة محفوظة ⇒ لا شيء. غير الواضح يبقى للمراجعة من الإشعار كما كان.
     */
    private fun autoSave(uri: Uri, r: ReceiptReading, source: Source, name: String?) {
        val amount = r.amount.value ?: return
        val date = r.date.value ?: r.date.candidates.firstOrNull() ?: return
        val provider = (r.provider.value ?: r.provider.candidates.firstOrNull())?.name ?: return
        val ext = when (context.contentResolver.getType(uri)) { "image/png" -> "png"; "image/webp" -> "webp"; else -> "jpg" }
        val dir = java.io.File(context.filesDir, "intake").apply { mkdirs() }
        val tmp = java.io.File(dir, "guard-" + java.util.UUID.randomUUID() + "." + ext)
        context.contentResolver.openInputStream(uri)?.use { input -> tmp.outputStream().use { input.copyTo(it) } } ?: return
        val store = PaymentStore(java.io.File(context.filesDir, PaymentStore.DIR_NAME))
        val sha = PaymentStore.sha256(tmp)
        if (store.list().any { it.imageSha256 == sha }) { tmp.delete(); return }
        val label = name ?: context.getString(if (source == Source.WHATSAPP) R.string.guard_source_whatsapp else R.string.guard_source_screenshot)
        runCatching {
            store.save(label.trim(), amount.cents, date.date, date.time, provider, if (source == Source.WHATSAPP) "INCOMING" else "OUTGOING", tmp)
        }.onFailure { tmp.delete() }
        runCatching { com.binaa.ocr.ui.home.PendingBadge.update(context, store.pending().size) }
    }

    /** البنك والمبلغ ووقت الإيصال (المقروء منه، وإلا وقت وصول الصورة)، أو null. */
    private fun directKey(r: ReceiptReading, addedMs: Long): Triple<String, Long, Long>? {
        val provider = (r.provider.value ?: r.provider.candidates.firstOrNull())?.name ?: return null
        val cents = r.amount.value?.cents ?: return null // مبلغ مؤكد فقط: الشك يبقى بإشعار
        val d = r.date.value ?: r.date.candidates.firstOrNull()
        val at = d?.let { pd -> pd.time?.let { t -> runCatching { pd.date.atTime(t).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull() } } ?: addedMs
        return Triple(provider, cents, at)
    }

    private fun alreadyKnown(prefs: android.content.SharedPreferences, r: ReceiptReading): Boolean {
        val key = keyOf(r) ?: return false
        if (isSaved(context, key)) return true
        val now = System.currentTimeMillis() / 1000
        // ما نُبّه عنه في آخر 7 أيام: "مفتاح@وقت"
        val recent = prefs.getStringSet(KEY_NOTIFIED, emptySet()).orEmpty()
            .filter { e -> e.substringAfterLast('@').toLongOrNull()?.let { now - it < 7 * 86_400 } == true }
        if (recent.any { it.substringBeforeLast('@') == key }) return true
        prefs.edit().putStringSet(KEY_NOTIFIED, (recent + "$key@$now").toSet()).apply()
        return false
    }

    private fun save(prefs: android.content.SharedPreferences, s: Stats): Stats {
        prefs.edit()
            .putLong(KEY_STAT_AT, s.at).putInt(KEY_STAT_IMAGES, s.images).putInt(KEY_STAT_MATCHED, s.matched)
            .putInt(KEY_STAT_RECEIPTS, s.receipts).putString(KEY_STAT_OTHER, s.otherFolder)
            .apply()
        return s
    }

    private fun sourceOf(path: String): Source? {
        val p = path.lowercase()
        return when {
            "whatsapp" in p && "images" in p && "/sent" !in p && "private" !in p -> Source.WHATSAPP
            "screenshots" in p -> Source.SCREENSHOT
            else -> null
        }
    }

    /** إيصال معروف (تطبيق + مبلغ، ولو غير مؤكد) أو null. أي فشل = ليس إيصالًا. */
    private fun read(ocr: MlKitOcrAdapter, uri: Uri, source: Source): Pair<ReceiptReading, Boolean>? {
        val bitmap = decode(uri) ?: return null
        return try {
            val document = ocr.read(bitmap)
            // لقطة للوحة الإشعارات أو لشاشات Binaa OCR (دليل يرسله المالك): ليست إيصالًا.
            if (source == Source.SCREENSHOT && NotAReceipt.matches(document.lines.map { it.text })) return null
            // لقطة الشاشة قد تحمل رأس WhatsApp (فيه تاريخ الرسالة): يُتجاهل أعلاها كما في الاستلام.
            val top = if (source == Source.SCREENSHOT) (bitmap.height * HEADER_FALLBACK).toInt() else 0
            ReceiptReader.read(document, top).takeIf {
                it.provider.status != FieldStatus.NOT_FOUND && it.amount.status != FieldStatus.NOT_FOUND
            }?.let { it to toBankAccount(document.lines.map { l -> l.text }) }
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        } finally {
            bitmap.recycle()
        }
    }

    private fun decode(uri: Uri): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) null else {
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888; inScaled = false }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        }
    } catch (e: Exception) {
        null
    } catch (e: OutOfMemoryError) {
        null
    }

    private fun notifyReceipt(id: Long, uri: Uri, reading: ReceiptReading, source: Source, name: String?) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.guard_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
        val amount = reading.amount.value
        val date = (reading.date.value ?: reading.date.candidates.firstOrNull())
        val provider = (reading.provider.value ?: reading.provider.candidates.firstOrNull())?.name
        val direction = if (source == Source.WHATSAPP) "INCOMING" else "OUTGOING"
        // المبلغ مؤكد والتاريخ والبنك معروفان ⇒ الضغط يحفظ الإيصال وحده ويفتح الدفتر. غير ذلك ⇒ المراجعة كما كانت.
        val quick = if (amount != null && date != null && provider != null) {
            Intent(context, com.binaa.ocr.MainActivity::class.java)
                .setAction(ACTION_SAVE)
                .setData(uri)
                .putExtra(EXTRA_CENTS, amount.cents)
                .putExtra(EXTRA_DATE, date.date.toString())
                .putExtra(EXTRA_TIME, date.time?.let { t -> t.hour.toString().padStart(2, '0') + ":" + t.minute.toString().padStart(2, '0') })
                .putExtra(EXTRA_PROVIDER, provider)
                .putExtra(EXTRA_DIRECTION, direction)
                .putExtra(EXTRA_NAME, name ?: context.getString(if (source == Source.WHATSAPP) R.string.guard_source_whatsapp else R.string.guard_source_screenshot))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        } else {
            null
        }
        // الضغط = نفس المراجعة التي تبدأ بالمشاركة اليدوية، على الصورة نفسها.
        val review = Intent(context, IntakeActivity::class.java)
            .setAction(Intent.ACTION_SEND)
            .setType("image/*")
            .putExtra(Intent.EXTRA_STREAM, uri)
            // صورة واتساب وصلتك = وارد؛ لقطة شاشة أخذتها أنت لترسلها = صادر (قاعدة المالك).
            .putExtra(EXTRA_DIRECTION, if (source == Source.WHATSAPP) "INCOMING" else "OUTGOING")
            .apply { if (name != null) putExtra(EXTRA_NAME, name) }
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val pending = PendingIntent.getActivity(context, id.toInt(), quick ?: review, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(context.getString(R.string.guard_notification_title))
            // المصدر أولًا: لا حاجة للبحث من أين جاءت الصورة.
            .setContentText(
                (name?.let { context.getString(R.string.guard_from_name, it) }
                    ?: context.getString(if (source == Source.WHATSAPP) R.string.guard_source_whatsapp else R.string.guard_source_screenshot)) +
                    " · " + summary(reading),
            )
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(notificationId(id), n) }
    }

    private fun summary(r: ReceiptReading): String {
        val provider = r.provider.value ?: r.provider.candidates.firstOrNull()
        val amount = r.amount.value ?: r.amount.candidates.firstOrNull()
        val date = r.date.value ?: r.date.candidates.firstOrNull()
        val uncertain = r.amount.status != FieldStatus.FOUND
        return buildList {
            provider?.let { add(context.getString(providerRes(it))) }
            amount?.let { a -> add((if (uncertain) "؟ " else "") + "\u2066" + grouped(a.cents / 10) + " MRO\u2069") }
            date?.let { d -> add("\u2066" + d.date.dayOfMonth.toString().padStart(2, '0') + "/" + d.date.monthValue.toString().padStart(2, '0') + (d.time?.let { t -> " " + t.hour.toString().padStart(2, '0') + ":" + t.minute.toString().padStart(2, '0') } ?: "") + "\u2069") }
        }.joinToString(" · ")
    }

    private fun grouped(n: Long): String = n.toString().reversed().chunked(3).joinToString(" ").reversed()

    private fun providerRes(p: Provider) = when (p) {
        Provider.BANKILY -> R.string.provider_bankily
        Provider.BIMBANK -> R.string.provider_bimbank
        Provider.SEDAD -> R.string.provider_sedad
        Provider.BCIPAY -> R.string.provider_bcipay
        Provider.MASRVI -> R.string.provider_masrvi
        Provider.CLICK -> R.string.provider_click
    }

    companion object {
        /** رقم حساب بنكي (RIB: 23 رقمًا) في الإيصال ⇒ تحويل إلى حساب لا إلى هاتف. معرّف بنكيلي 19 رقمًا فلا يُعدّ. */
        private val ACCOUNT = Regex("""\d(?: ?\d){19,}""")
        fun toBankAccount(lines: List<String>): Boolean = lines.any { ACCOUNT.containsMatchIn(it) }

        /** اتجاه الدفعة لمراجعة فُتحت من إشعار الحارس (الاسم لا يُقرأ من الصورة). */
        const val EXTRA_DIRECTION = "com.binaa.ocr.GUARD_DIRECTION"
        /** اسم المرسل من إشعار WhatsApp (إن طابق إشعار صورة واحد). */
        const val EXTRA_NAME = "com.binaa.ocr.GUARD_NAME"
        /** إشعار الحارس ⇒ حفظ الإيصال بما قُرئ منه وفتح الدفتر (بلا شاشة مراجعة). */
        const val ACTION_SAVE = "com.binaa.ocr.GUARD_SAVE"
        const val EXTRA_CENTS = "com.binaa.ocr.GUARD_CENTS"
        const val EXTRA_DATE = "com.binaa.ocr.GUARD_DATE"
        const val EXTRA_TIME = "com.binaa.ocr.GUARD_TIME"
        const val EXTRA_PROVIDER = "com.binaa.ocr.GUARD_PROVIDER"
        private const val PREFS = "guard"
        private const val KEY_SINCE = "since"
        private const val KEY_DONE_IDS = "done_ids"
        private const val KEY_NOTIFIED = "notified"
        private const val KEY_STAT_AT = "stat_at"
        private const val KEY_STAT_IMAGES = "stat_images"
        private const val KEY_STAT_MATCHED = "stat_matched"
        private const val KEY_STAT_RECEIPTS = "stat_receipts"
        private const val KEY_STAT_OTHER = "stat_other"

        /**
         * 🛒 بأثر رجعي: إيصالات نبّه عنها الحارس في آخر 7 أيام (البنك والمبلغ والوقت فقط) تُطابق السطور المفتوحة،
         * فما طابق (نفس البنك والمبلغ خلال ساعة) يُغلق «تلقائي». كل إيصال يُغلق سطرًا واحدًا على الأكثر.
         */
        fun closeDirectFromMemory(context: Context) {
            val items = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY_NOTIFIED, emptySet()).orEmpty()
            parseNotified(items, java.time.ZoneId.systemDefault()).forEach { (provider, cents, at) ->
                BankLedger.closeDirectOnce(context, provider, cents, at)
            }
        }

        /** «بنك|مبلغ|تاريخ|وقت@ثواني» ⇒ (بنك، مبلغ، وقت الإيصال): الوقت المقروء، وإلا وقت التنبيه. بلا بنك ⇒ يُتجاهل. */
        fun parseNotified(items: Set<String>, zone: java.time.ZoneId): List<Triple<String, Long, Long>> = items.mapNotNull { item ->
            val p = item.substringBeforeLast('@').split("|")
            val notifiedAt = item.substringAfterLast('@').toLongOrNull()?.times(1000) ?: return@mapNotNull null
            if (p.size < 3 || p[0].isEmpty()) return@mapNotNull null
            val cents = p[1].toLongOrNull() ?: return@mapNotNull null
            val time = p.getOrNull(3).orEmpty()
            val at = if (time.isEmpty()) notifiedAt else runCatching {
                java.time.LocalDateTime.parse(p[2] + "T" + time).atZone(zone).toInstant().toEpochMilli()
            }.getOrDefault(notifiedAt)
            Triple(p[0], cents, at)
        }

        /** آخر فحص (أو null قبل أي فحص). */
        fun lastStats(context: Context): Stats? {
            val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val at = p.getLong(KEY_STAT_AT, 0L).takeIf { it > 0 } ?: return null
            return Stats(at, p.getInt(KEY_STAT_IMAGES, 0), p.getInt(KEY_STAT_MATCHED, 0), p.getInt(KEY_STAT_RECEIPTS, 0), p.getString(KEY_STAT_OTHER, null))
        }
        private const val CHANNEL = "guard_receipts"
        private const val NOTIFICATION_BASE = 10_000

        fun notificationId(imageId: Long) = NOTIFICATION_BASE + (imageId % 100_000).toInt()
        private const val MAX_PER_RUN = 30
        private const val MAX_SIDE = 2_600
        private const val HEADER_FALLBACK = 0.09

        /** العملية (البنك|المبلغ|التاريخ) محفوظة في «للإدخال» أو «الأرشيف». */
        private fun isSaved(context: Context, key: String): Boolean {
            val parts = key.split("|")
            val provider = parts[0]
            val amount = parts[1].toLong()
            val date = parts[2]
            val time = parts.getOrNull(3).orEmpty()
            val saved = runCatching { PaymentStore(java.io.File(context.filesDir, PaymentStore.DIR_NAME)).list() }.getOrDefault(emptyList())
            // الوقت يجب أن يطابق (أو يغيب في الاثنين): الشك يعني إشعارًا مكررًا، لا دفعة مخفية.
            return saved.any {
                it.amountCents == amount && it.date == date && (it.time ?: "") == time &&
                    (it.provider == null || provider.isEmpty() || it.provider == provider)
            }
        }

        private const val KEY_REMINDED_DAY = "reminded_day"
        private const val REMINDER_HOUR = 9
        private const val REMINDER_ID = 9_999

        /**
         * تذكير الصباح (مرة في اليوم بعد الساعة 9:00، وأنت في المكتب، من الفحص الدوري): إيصالات نبّه عنها الحارس في آخر 24 ساعة ولم تُحفظ،
         * ودفعات في «للإدخال» لم تُدخل بعد. لا شيء ⇒ لا إشعار.
         */
        fun morningReminder(context: Context) {
            val now = java.time.LocalDateTime.now()
            if (now.hour < REMINDER_HOUR) return
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val today = now.toLocalDate().toString()
            if (prefs.getString(KEY_REMINDED_DAY, null) == today) return
            prefs.edit().putString(KEY_REMINDED_DAY, today).apply()
            if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
            val dayStart = now.minusHours(24).atZone(java.time.ZoneId.systemDefault()).toEpochSecond()
            val unsaved = prefs.getStringSet(KEY_NOTIFIED, emptySet()).orEmpty()
                .filter { e -> (e.substringAfterLast('@').toLongOrNull() ?: 0L) >= dayStart }
                .map { it.substringBeforeLast('@') }
                .distinct()
                .count { !isSaved(context, it) }
            val pending = runCatching { PaymentStore(java.io.File(context.filesDir, PaymentStore.DIR_NAME)).pending().size }.getOrDefault(0)
            val ledgerOpen = BankLedger.all(context).count { it.state == BankEntry.OPEN }
            if (unsaved == 0 && pending == 0 && ledgerOpen == 0) return
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.guard_channel), NotificationManager.IMPORTANCE_DEFAULT),
            )
            val open = PendingIntent.getActivity(
                context, REMINDER_ID,
                Intent(context, com.binaa.ocr.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val text = buildList {
                if (unsaved > 0) add(context.getString(R.string.guard_reminder_unsaved, unsaved))
                if (pending > 0) add(context.getString(R.string.guard_reminder_pending, pending))
                if (ledgerOpen > 0) add(context.getString(R.string.guard_reminder_ledger, ledgerOpen))
            }.joinToString(" · ")
            val n = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher_monochrome)
                .setContentTitle(context.getString(R.string.guard_reminder_title))
                .setContentText(text)
                .setAutoCancel(true)
                .setContentIntent(open)
                .build()
            runCatching { NotificationManagerCompat.from(context).notify(REMINDER_ID, n) }
        }

        /** «من الآن»: الصور القديمة في المعرض لا تُقرأ. */
        fun markBaseline(context: Context) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (prefs.getLong(KEY_SINCE, 0L) > 0L) return
            prefs.edit().putLong(KEY_SINCE, System.currentTimeMillis() / 1000).putStringSet(KEY_DONE_IDS, emptySet()).apply()
        }
    }
}
