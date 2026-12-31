package com.binaa.ocr.guard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** بعد إعادة تشغيل الهاتف أو تحديث التطبيق: مهمة الحارس لا تبقى وحدها، فتُجدول من جديد. */
class GuardBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                Guard.scheduleIfMissing(context)
                // 🔌 التحديث يقطع سماع الإشعارات أحيانًا ولا يعود وحده.
                runCatching { WhatsAppNameListener.ensureConnected(context) }
            }
        }
    }
}
