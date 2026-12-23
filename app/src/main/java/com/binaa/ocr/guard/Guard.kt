package com.binaa.ocr.guard

import android.Manifest
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore

/**
 * «الحارس»: يلتقط وحده إيصالات الدفع التي تصل في WhatsApp (ولقطات الشاشة)، بلا مشاركة يدوية.
 *
 * - يعمل فقط بعد أن يمنح المالك إذن «الصور» (READ_MEDIA_IMAGES، Android 13+) من الشاشة الرئيسية.
 * - كل شيء على الهاتف: لا إنترنت. الصورة لا تُنسخ ولا تُحفظ؛ تُقرأ في الذاكرة فقط.
 * - لا يحفظ أي دفعة وحده: يرسل إشعارًا، والضغط عليه يفتح المراجعة المعتادة («حفظ» بيد المالك).
 *
 * التنبيه من Android نفسه: مهمة JobScheduler تنتظر أي صورة جديدة في المعرض، ثم يُعاد جدولتها بعد كل تشغيل.
 */
object Guard {

    const val JOB_ID = 4201
    /** احتياط: فحص كل 15 دقيقة، إن لم يُنبّه Android المهمة عند وصول الصورة. */
    const val PERIODIC_JOB_ID = 4202

    fun permitted(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED

    /** بعد منح الإذن: الصور الموجودة قبل الآن لا تُقرأ، فقط ما يصل بعده. */
    fun start(context: Context) {
        GuardScanner.markBaseline(context)
        scheduleIfMissing(context)
    }

    /** عند تشغيل التطبيق أو بعد إعادة تشغيل الهاتف أو التحديث. لا يلمس مهمة قائمة (قد تكون تعمل الآن). */
    fun scheduleIfMissing(context: Context) {
        if (!permitted(context)) return
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        if (scheduler.getPendingJob(PERIODIC_JOB_ID) == null) {
            runCatching {
                scheduler.schedule(
                    JobInfo.Builder(PERIODIC_JOB_ID, ComponentName(context, GuardJob::class.java))
                        .setPeriodic(PERIODIC_MS)
                        .setPersisted(true)
                        .build(),
                )
            }
        }
        if (scheduler.getPendingJob(JOB_ID) != null) return
        schedule(context)
    }

    /** بعد انتهاء كل تشغيل: مهام «المحتوى» تعمل مرة واحدة، فتُجدول من جديد. */
    fun schedule(context: Context) {
        if (!permitted(context)) return
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, GuardJob::class.java))
            .addTriggerContentUri(
                JobInfo.TriggerContentUri(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS),
            )
            .setTriggerContentUpdateDelay(UPDATE_DELAY_MS)
            .setTriggerContentMaxDelay(MAX_DELAY_MS)
            .build()
        runCatching { scheduler.schedule(job) }
    }

    private const val PERIODIC_MS = 15 * 60_000L
    private const val UPDATE_DELAY_MS = 3_000L
    private const val MAX_DELAY_MS = 30_000L
}
