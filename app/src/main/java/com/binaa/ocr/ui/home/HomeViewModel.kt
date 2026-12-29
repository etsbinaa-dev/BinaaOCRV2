package com.binaa.ocr.ui.home

import android.app.Application
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.binaa.ocr.core.archive.PaymentRecord
import com.binaa.ocr.core.archive.PaymentStatus
import com.binaa.ocr.core.archive.PaymentStore
import com.binaa.ocr.guard.BankEntry
import com.binaa.ocr.guard.BankLedger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class HomeTab { PENDING, ARCHIVE }

data class HomeState(
    val pending: List<PaymentRecord> = emptyList(),
    val archived: List<PaymentRecord> = emptyList(),
    val tab: HomeTab = HomeTab.PENDING,
    /** صورة الإيصال المفتوحة (للعرض فقط، مصغّرة). */
    val viewing: Pair<PaymentRecord, ImageBitmap?>? = null,
    /** دفعة تنتظر تأكيد الحذف (ضغطة مطوّلة). */
    val deleting: PaymentRecord? = null,
    /** أيقونات تطبيقات الدفع المثبّتة على الهاتف. */
    val icons: Map<String, ImageBitmap> = emptyMap(),
    /** إيصالات لها سطر في «دفتر البنوك» (نفس المبلغ واليوم والبنك). */
    val inLedger: Set<String> = emptySet(),
    /** ⬆️ نسخة منشورة أحدث من التي على الهاتف، أو null. */
    val update: com.binaa.ocr.update.Release? = null,
)

/** «للإدخال» و«الأرشيف» من الأرشيف المحلي. كل قراءة وكتابة خارج الخيط الرئيسي. */
class HomeViewModel(app: Application) : AndroidViewModel(app) {

    private val store = PaymentStore(File(app.filesDir, PaymentStore.DIR_NAME))
    private val _state = MutableStateFlow(HomeState())
    val state: StateFlow<HomeState> = _state.asStateFlow()

    fun refresh() {
        viewModelScope.launch {
            if (_state.value.icons.isEmpty()) {
                val px = (28 * getApplication<Application>().resources.displayMetrics.density).toInt()
                val icons = withContext(Dispatchers.IO) { ProviderIcons.load(getApplication(), px) }
                _state.update { it.copy(icons = icons) }
            }
            val all = withContext(Dispatchers.IO) {
                runCatching { store.pruneArchived() }
                store.list()
            }
            val linked = withContext(Dispatchers.IO) { BankLedger.links(BankLedger.all(getApplication()), all).values.map { it.id }.toSet() }
            _state.update { s ->
                s.copy(pending = all.filter { it.status == PaymentStatus.PENDING }, archived = all.filter { it.status == PaymentStatus.ARCHIVED }, inLedger = linked)
            }
            PendingBadge.update(getApplication(), _state.value.pending.size)
            val update = withContext(Dispatchers.IO) { runCatching { com.binaa.ocr.update.UpdateCheck.newer(getApplication(), com.binaa.ocr.BuildConfig.VERSION_NAME, com.binaa.ocr.BuildConfig.VERSION_CODE) }.getOrNull() }
            _state.update { it.copy(update = update) }
        }
    }

    /** 🔄 «تحقق الآن» من الإعدادات: يسأل GitHub فورًا (بلا انتظار 3 ساعات). [done] = هل توجد نسخة أحدث. */
    fun checkUpdateNow(done: (Boolean) -> Unit) {
        viewModelScope.launch {
            val update = withContext(Dispatchers.IO) {
                runCatching { com.binaa.ocr.update.UpdateCheck.newer(getApplication(), com.binaa.ocr.BuildConfig.VERSION_NAME, com.binaa.ocr.BuildConfig.VERSION_CODE, force = true) }.getOrNull()
            }
            _state.update { it.copy(update = update) }
            done(update != null)
        }
    }

    fun selectTab(tab: HomeTab) = _state.update { it.copy(tab = tab) }

    /** «تم»: أُدخلت في المحاسبة ⇒ إلى الأرشيف، ويُغلق سطرها في «دفتر البنوك» إن وُجد. */
    fun markEntered(id: String) = change { store.markEntered(id); setLedger(id, BankEntry.OPEN, to = BankEntry.DONE) }

    /** إرجاع من الأرشيف إلى «للإدخال»، ويُعاد فتح سطرها في الدفتر إن أُغلق بـ«أدخلته». */
    fun renameReceipt(id: String, name: String) = change { store.rename(id, name) }

    fun markPending(id: String) = change { store.markPending(id); setLedger(id, BankEntry.DONE, BankEntry.AUTO, to = BankEntry.OPEN); setLedger(id, BankEntry.OUT_DONE, to = BankEntry.OUT) }

    private fun setLedger(receiptId: String, vararg from: String, to: String) {
        val app = getApplication<Application>()
        val entries = BankLedger.all(app)
        val entryId = BankLedger.links(entries, store.list()).entries.firstOrNull { it.value.id == receiptId }?.key ?: return
        val state = entries.firstOrNull { it.id == entryId }?.state ?: return
        if (state in from) BankLedger.setState(app, entryId, to)
    }

    /**
     * 💰 من إشعار الحارس: ينسخ صورة الإيصال ويحفظها في «للإدخال» بما قُرئ منها، بلا مراجعة. نفس الصورة محفوظة ⇒ لا شيء.
     * بعدها يعمل الربط بالدفتر كالعادة (📎، والبيع المباشر خلال ساعة يُغلق وحده).
     */
    fun saveFromGuard(uri: android.net.Uri, cents: Long, date: java.time.LocalDate, time: java.time.LocalTime?, provider: String?, direction: String?, name: String) {
        if (cents <= 0 || name.isBlank()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    val stored = com.binaa.ocr.intake.IntakeStore(app.filesDir, app.contentResolver).receive(uri)
                    if (stored !is com.binaa.ocr.intake.IntakeResult.Stored) return@runCatching
                    val file = stored.image.file
                    val sha = PaymentStore.sha256(file)
                    if (store.list().any { it.imageSha256 == sha }) { file.delete(); return@runCatching }
                    val p = provider?.takeIf { it in PaymentRecord.PROVIDERS }
                    val d = direction?.takeIf { it in PaymentRecord.DIRECTIONS }
                    runCatching { store.save(name.trim(), cents, date, time, p, d, file) }.onFailure { file.delete() }
                }
            }
            _state.update { it.copy(tab = HomeTab.PENDING) }
            refresh()
        }
    }

    /** ضغطة مطوّلة ⇒ سؤال تأكيد قبل الحذف. */
    fun requestDelete(record: PaymentRecord) = _state.update { it.copy(deleting = record) }

    fun cancelDelete() = _state.update { it.copy(deleting = null) }

    /** حذف نهائي للسجل وصورة إيصاله. */
    fun confirmDelete() {
        val record = _state.value.deleting ?: return
        _state.update { it.copy(deleting = null) }
        change { store.delete(record.id) }
    }

    fun open(record: PaymentRecord) {
        _state.update { it.copy(viewing = record to null) }
        viewModelScope.launch {
            val image = withContext(Dispatchers.IO) { decode(store.imageOf(record)) }
            _state.update { s -> if (s.viewing?.first?.id == record.id) s.copy(viewing = record to image) else s }
        }
    }

    fun closeImage() = _state.update { it.copy(viewing = null) }

    private fun change(action: () -> Unit) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { runCatching(action) }
            refresh()
        }
    }

    private fun decode(file: File): ImageBitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1600) sample *= 2
        BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
    }.getOrNull()
}
