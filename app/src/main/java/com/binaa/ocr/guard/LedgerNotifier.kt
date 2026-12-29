package com.binaa.ocr.guard

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.binaa.ocr.R
import java.time.Instant
import java.time.ZoneId

/**
 * 🔔 تنبيه لكل تحويل جديد في «دفتر البنوك» لم يُغلق (وارد، أو صادر ينتظر «أدخلته»). الضغط يفتح الدفتر.
 * يُسحب التنبيه وحده حين يُغلق السطر (أدخلته، شراء مباشر، تلقائي، مسجّل في تطبيق بناء، تسوية).
 */
object LedgerNotifier {

    private const val CHANNEL = "ledger_new"
    private const val BASE = 200_000

    fun idOf(entryId: String) = BASE + (entryId.hashCode() and 0x7fffffff) % 100_000

    fun post(context: Context, e: BankEntry) {
        if (e.state != BankEntry.OPEN && e.state != BankEntry.OUT) return
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.ledger_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
        val open = PendingIntent.getActivity(
            context, idOf(e.id),
            Intent(context, com.binaa.ocr.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val t = Instant.ofEpochMilli(e.at).atZone(ZoneId.systemDefault())
        val amount = "\u2066" + grouped(e.cents / 10) + " MRO\u2069"
        val title = context.getString(if (e.state == BankEntry.OUT) R.string.ledger_notify_out else R.string.ledger_notify_in, amount)
        val text = listOfNotNull(
            context.getString(providerRes(e.provider)),
            e.name ?: e.phone,
            "\u2066" + t.hour.toString().padStart(2, '0') + ":" + t.minute.toString().padStart(2, '0') + "\u2069",
        ).joinToString(" · ")
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(idOf(e.id), n) }
    }

    /** ⚠️ إشعار بنك فيه مبلغ لم يُفهم: يفتح التطبيق (الإعدادات ← «لم تُفهم» لنسخه، أو «أعد قراءتها» بعد التحديث). */
    fun postUnparsed(context: Context, provider: String?, n: UnparsedNotice) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.ledger_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
        val id = UNPARSED_ID
        val open = PendingIntent.getActivity(
            context, id,
            Intent(context, com.binaa.ocr.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val bank = context.getString(providerRes(provider.orEmpty()))
        val body = listOfNotNull(n.title, n.text).joinToString(" — ")
        val notif = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(context.getString(R.string.ledger_notify_unparsed, bank))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body + "\n" + context.getString(R.string.ledger_notify_unparsed_hint)))
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(id, notif) }
    }

    private const val UNPARSED_ID = 199_999

    fun cancel(context: Context, entryId: String) {
        runCatching { NotificationManagerCompat.from(context).cancel(idOf(entryId)) }
    }

    private fun grouped(n: Long): String = n.toString().reversed().chunked(3).joinToString(" ").reversed()

    private fun providerRes(p: String) = when (p) {
        "BANKILY" -> R.string.provider_bankily
        "BIMBANK" -> R.string.provider_bimbank
        "SEDAD" -> R.string.provider_sedad
        "BCIPAY" -> R.string.provider_bcipay
        "MASRVI" -> R.string.provider_masrvi
        "CLICK" -> R.string.provider_click
        else -> R.string.provider_other
    }
}
