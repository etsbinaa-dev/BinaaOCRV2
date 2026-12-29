package com.binaa.ocr.guard

import android.app.job.JobParameters
import android.app.job.JobService
import kotlin.concurrent.thread

/** يعمل حين تُضاف صورة إلى المعرض: يقرأ الصور الجديدة خارج الخيط الرئيسي، ثم يعيد الجدولة. */
class GuardJob : JobService() {

    @Volatile
    private var worker: Thread? = null

    override fun onStartJob(params: JobParameters): Boolean {
        worker = thread(name = "binaa-guard") {
            runCatching { WhatsAppNameListener.ensureConnected(applicationContext) } // 🔌 لا تضيع التحويلات إن قُطعت الخدمة
            runCatching { GuardScanner(applicationContext).scan() }
            runCatching { GuardScanner.morningReminder(applicationContext) }
            runCatching { BankSync.sync(applicationContext) } // ما فات (بلا شبكة) وما طابق
            jobFinished(params, false)
            // المهمة الدورية تعيد نفسها؛ مهمة «الصورة الجديدة» تُجدول من جديد.
            if (params.jobId == Guard.JOB_ID) Guard.schedule(applicationContext)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        worker?.interrupt()
        // أوقفه النظام قبل أن ينتهي: ما لم يُقرأ يُقرأ في التشغيل التالي (العلامة لا تتقدم قبل القراءة).
        if (params.jobId == Guard.JOB_ID) Guard.schedule(applicationContext)
        return params.jobId == Guard.PERIODIC_JOB_ID
    }
}
