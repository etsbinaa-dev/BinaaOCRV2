package com.binaa.ocr.guard

import android.app.Notification
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat

/**
 * «الحارس» يعرف اسم المرسل: يسمع إشعارات WhatsApp وWhatsApp Business فقط، ويحفظ لكل «📷 صورة» وصلت:
 * اسم المرسل ووقت الإشعار. لا نص رسائل ولا صور ولا أي تطبيق آخر. يُفعَّل من إعدادات Android بيد المالك.
 * الحارس يطابق صورة الإيصال الجديدة بإشعار صورة وصل قبلها بدقائق قليلة.
 */
class WhatsAppNameListener : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName !in PACKAGES) return
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        runCatching { record(applicationContext, sbn.postTime, n) }
    }

    companion object {
        private val PACKAGES = setOf("com.whatsapp", "com.whatsapp.w4b")
        private const val PREFS = "guard"
        private const val KEY_PHOTOS = "wa_photos"
        private const val KEEP_MS = 6 * 3_600_000L

        private fun record(context: Context, postTime: Long, n: Notification) {
            val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
            // محادثة مجموعة: المرسل ليس بالضرورة الزبون صاحب الحساب؛ لا اسم.
            if (style?.isGroupConversation == true) return
            val last = style?.messages?.lastOrNull()
            val text = (last?.text ?: n.extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
            if ("📷" !in text) return
            val name = (last?.person?.name ?: n.extras.getCharSequence(Notification.EXTRA_TITLE))?.toString()?.trim().orEmpty()
            if (name.isEmpty() || "|" in name) return
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()
            val kept = prefs.getStringSet(KEY_PHOTOS, emptySet()).orEmpty()
                .filter { now - (it.substringBefore('|').toLongOrNull() ?: 0L) < KEEP_MS }
            prefs.edit().putStringSet(KEY_PHOTOS, (kept + "$postTime|$name").toSet()).apply()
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

        fun enabled(context: Context): Boolean =
            androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    }
}
