package com.binaa.ocr.guard

import android.app.Notification
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat

/**
 * يسمع إشعارات تطبيقات البنوك (⇒ «دفتر البنوك»: كل تحويل وارد) وإشعارات WhatsApp/Business فقط. من واتساب يحفظ لكل «📷 صورة» وصلت:
 * اسم المرسل ووقت الإشعار. لا نص رسائل ولا صور. من أي تطبيق آخر: فقط إشعار فيه مبلغ (MRU)، يُحفظ نصه على الهاتف في «لم تُفهم» (تطبيق بنك جديد؟). يُفعَّل من إعدادات Android بيد المالك.
 * الحارس يطابق صورة الإيصال الجديدة بإشعار صورة وصل قبلها بدقائق قليلة.
 */
class WhatsAppNameListener : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName !in PACKAGES) {
            runCatching { recordBank(applicationContext, sbn) }.onFailure { e ->
                heard(applicationContext, sbn.postTime, sbn.packageName, null, ListenLog.ERROR + ": " + e.javaClass.simpleName + " " + e.message.orEmpty().take(60))
            }
            return
        }
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        runCatching { record(applicationContext, sbn.postTime, n) }
    }

    /** عند التفعيل أو إعادة الاتصال: ما في لوحة الإشعارات الآن من تطبيقات البنوك يدخل الدفتر. */
    override fun onListenerConnected() {
        setConnected(applicationContext, true)
        val active = runCatching { activeNotifications }.getOrNull()
        heard(applicationContext, System.currentTimeMillis(), "Binaa OCR", "🔌 ${active?.size ?: 0}", ListenLog.CONNECTED)
        runCatching { active?.forEach { recordBank(applicationContext, it) } }
    }

    /** 🔌 قطعه أندرويد (تحديث، توفير بطارية): يُطلب الاتصال من جديد فورًا، والحارس يعيد المحاولة دوريًا. */
    override fun onListenerDisconnected() {
        setConnected(applicationContext, false)
        rebind(applicationContext)
    }

    companion object {
        /** «دفتر البنوك»: إشعار تطبيق بنك (فقط) ⇒ تحويل وارد في الدفتر. */
        private fun recordBank(context: Context, sbn: StatusBarNotification) {
            val n = sbn.notification ?: return
            // 📩 SMS من بنك (مثل «BMCI» = مصرفي): يُقرأ كإشعار تطبيقه.
            val sms = if (BankLedger.providerOf(sbn.packageName) == null && isSmsApp(sbn.packageName)) BankLedger.smsProvider(n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()) else null
            if (BankLedger.providerOf(sbn.packageName) == null && sms == null) {
                // 🔍 تطبيق غير معروف بإشعار فيه مبلغ (تطبيق بنك جديد؟): يُحفظ في «لم تُفهم» مع اسم حزمته، لتُضاف.
                if (unknownMoney(sbn.packageName, n)) {
                    val t = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
                    val x = (n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: n.extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
                    runCatching { BankUnparsedLog.add(context, UnparsedNotice(sbn.postTime, sbn.packageName, t, x)) }
                    heard(context, sbn.postTime, sbn.packageName, listOfNotNull(t, x).joinToString(" — "), ListenLog.UNKNOWN_APP)
                }
                return
            }
            val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) { heard(context, sbn.postTime, sbn.packageName, title, ListenLog.SUMMARY); return }
            val text = (n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: n.extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()
                ?: run { heard(context, sbn.postTime, sbn.packageName, title, ListenLog.NO_TEXT); return }
            val said = listOfNotNull(title, text).joinToString(" — ")
            val entry = BankLedger.parse(sbn.packageName, title, text, sbn.postTime, sms)
            // 🔍 لم يُفهم: يُحفظ نصه في «إشعارات بنوك لم تُفهم» لتُضاف صيغته.
            if (entry == null) heard(context, sbn.postTime, sbn.packageName, said, ListenLog.UNPARSED)
            if (entry == null) runCatching {
                val notice = UnparsedNotice(sbn.postTime, sbn.packageName, title, text)
                // ⚠️ إشعار من بنك معروف فيه مبلغ ولم يُفهم: تنبيه فورًا (لا يضيع وارد بصمت كما حدث مع السداد).
                if (BankUnparsedLog.add(context, notice) && MONEY.containsMatchIn(listOfNotNull(title, text).joinToString(" "))) {
                    LedgerNotifier.postUnparsed(context, sms ?: BankLedger.providerOf(sbn.packageName), notice)
                }
            }
            entry?.let {
                val added = BankLedger.add(context, it)
                heard(context, sbn.postTime, sbn.packageName, said, if (!added) ListenLog.DUPLICATE else if (it.outgoing) ListenLog.ADDED_OUT else ListenLog.ADDED)
                // 🛒 إيصال نبّه عنه الحارس قبل هذا الإشعار ⇒ يُغلق ويُسحب إشعار الحارس.
                runCatching { BankLedger.matchRememberedReceipts(context).forEach { id -> androidx.core.app.NotificationManagerCompat.from(context).cancel(id) } }
                // 🔔 جديد وما زال مفتوحًا (ليس بيعًا مباشرًا أُغلق وحده): تنبيه يفتح الدفتر.
                if (added) BankLedger.all(context).firstOrNull { e -> e.id == it.id }?.let { e -> LedgerNotifier.post(context, e) }
                BankSync.syncAsync(context) // إلى تطبيق بناء فورًا (إن كان مربوطًا)
            }
        }

        /** 📡 «سجل السماع»: لا يُوقف شيئًا إن فشل. */
        private fun heard(context: Context, at: Long, pkg: String, text: String?, result: String) {
            runCatching { ListenLog.add(context, Heard(at, pkg, text.orEmpty(), result)) }
        }

        private val PACKAGES = setOf("com.whatsapp", "com.whatsapp.w4b")
        // البريد الإلكتروني (Samsung Email، Gmail، Outlook): نسخة من إشعار تطبيق البنك نفسه، لا تطبيق بنك جديد.
        private val NOT_BANKS = listOf("messaging", "mms", "sms", "truecaller", "dialer", "telecom", "contacts", "email", "mail", "com.google.android.gm", "outlook")
        private val MONEY = Regex("""\d[\d\s.,]*\s*(?:MRU|أوقية)""", RegexOption.IGNORE_CASE)

        private fun isSmsApp(pkg: String) = pkg.lowercase().let { "messaging" in it || "mms" in it || "sms" in it }

        /** إشعار فيه مبلغ (MRU/أوقية) من تطبيق ليس بنكًا معروفًا، وليس تطبيقاتنا (Binaa OCR، تطبيق بناء) ولا المتصفح ولا الرسائل القصيرة وكاشف المتصل. */
        /** الرسائل القصيرة وكاشف المتصل والبريد الإلكتروني: ليست تطبيقات بنوك. */
        fun notBank(pkg: String): Boolean = pkg.lowercase().let { p -> NOT_BANKS.any { it in p } }

        fun unknownMoney(pkg: String, n: Notification): Boolean {
            val p = pkg.lowercase()
            if ("binaa" in p || "webapk" in p || "chrome" in p || p == "android") return false
            // الرسائل القصيرة وكاشف المتصل: إعلانات الاتصالات (باقات بالأوقية)، ليست تطبيقات بنوك.
            if (notBank(p)) return false
            if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return false
            val text = listOfNotNull(
                n.extras.getCharSequence(Notification.EXTRA_TITLE),
                n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: n.extras.getCharSequence(Notification.EXTRA_TEXT),
            ).joinToString(" ")
            return MONEY.containsMatchIn(text)
        }
        private const val PREFS = "guard"
        private const val KEY_PHOTOS = "wa_photos"
        private const val KEY_GROUP_PHOTOS = "wa_group_photos"
        private const val KEEP_MS = 6 * 3_600_000L

        private fun record(context: Context, postTime: Long, n: Notification) {
            val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
            val last = style?.messages?.lastOrNull()
            val text = (last?.text ?: n.extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
            if ("📷" !in text) return
            // 👪 صورة في مجموعة (عائلة…): الزبائن لا يرسلون في المجموعات (المالك 28/12) ⇒ يُحفظ وقتها فقط، ليتجاهلها الحارس.
            if (style?.isGroupConversation == true) { keep(context, KEY_GROUP_PHOTOS, postTime.toString()); return }
            val name = (last?.person?.name ?: n.extras.getCharSequence(Notification.EXTRA_TITLE))?.toString()?.trim().orEmpty()
            if (name.isEmpty() || "|" in name) return
            keep(context, KEY_PHOTOS, "$postTime|$name")
        }

        private fun keep(context: Context, key: String, value: String) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()
            val kept = prefs.getStringSet(key, emptySet()).orEmpty()
                .filter { now - (it.substringBefore('|').toLongOrNull() ?: 0L) < KEEP_MS }
            prefs.edit().putStringSet(key, (kept + value).toSet()).apply()
        }

        private fun timesOf(context: Context, key: String): List<Long> =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(key, emptySet()).orEmpty()
                .mapNotNull { it.substringBefore('|').toLongOrNull() }

        /** صورة واتساب وصلت عند [addedMillis] من مجموعة فقط (لا صورة من محادثة فردية في النافذة نفسها) ⇒ يتجاهلها الحارس. */
        fun fromGroupOnly(context: Context, addedMillis: Long): Boolean =
            groupOnly(timesOf(context, KEY_PHOTOS), timesOf(context, KEY_GROUP_PHOTOS), addedMillis)

        /** نافذة [nameNear] نفسها. صورة فردية قريبة ⇒ لا تجاهل (لا يضيع إيصال زبون). */
        fun groupOnly(individual: Collection<Long>, group: Collection<Long>, addedMillis: Long): Boolean {
            fun near(t: Long) = addedMillis - t in -30_000L..180_000L
            return group.any(::near) && individual.none(::near)
        }

        /**
         * اسم مرسل صورة WhatsApp وصلت بين 3 دقائق قبل [addedMillis] و30 ثانية بعده، إن كان اسمًا واحدًا فقط.
         * أكثر من اسم في النافذة نفسها ⇒ null (لا تخمين).
         */
        fun nameNear(context: Context, addedMillis: Long): String? {
            val names = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getStringSet(KEY_PHOTOS, emptySet()).orEmpty()
                .mapNotNull { e ->
                    val t = e.substringBefore('|').toLongOrNull() ?: return@mapNotNull null
                    e.substringAfter('|').takeIf { addedMillis - t in -30_000L..180_000L }
                }
                .distinct()
            return names.singleOrNull()
        }

        /**
         * لنافذة اسم الإيصال: من أرسلوا صورًا في محادثات فردية خلال ساعة قبل [atMillis] أو 10 دقائق بعده،
         * الأقرب أولًا، كل اسم مرة واحدة (بأقرب وقت له)، 4 على الأكثر.
         */
        fun namesAround(context: Context, atMillis: Long): List<Pair<String, Long>> =
            nearest(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY_PHOTOS, emptySet()).orEmpty(), atMillis)

        fun nearest(entries: Collection<String>, atMillis: Long): List<Pair<String, Long>> =
            entries.mapNotNull { e ->
                val t = e.substringBefore('|').toLongOrNull() ?: return@mapNotNull null
                val name = e.substringAfter('|', "").trim()
                if (name.isEmpty() || atMillis - t !in -600_000L..3_600_000L) null else name to t
            }
                .sortedBy { kotlin.math.abs(atMillis - it.second) }
                .distinctBy { it.first }
                .take(4)

        private const val KEY_CONNECTED = "listener_connected"

        private fun setConnected(context: Context, on: Boolean) =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_CONNECTED, on).apply()

        fun rebind(context: Context) {
            runCatching { requestRebind(android.content.ComponentName(context, WhatsAppNameListener::class.java)) }
        }

        /**
         * عند فتح التطبيق، وبعد تحديثه أو إعادة تشغيل الهاتف، ومن الحارس: طلب إعادة الاتصال دائمًا إن كان الإذن مُعطى.
         * لا يُعتمد على علامة «متصل»: إن قتل أندرويد العملية بلا إشعار قطع تبقى العلامة «متصل» كذبًا وتضيع التحويلات (31/12).
         * الخدمة المتصلة لا يضرها الطلب؛ والمنقطعة تعود وتقرأ ما في لوحة الإشعارات فيدخل الدفتر.
         */
        fun ensureConnected(context: Context) {
            if (enabled(context)) rebind(context)
        }

        fun enabled(context: Context): Boolean =
            androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    }
}
