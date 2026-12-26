package com.binaa.ocr.guard

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.binaa.ocr.R
import com.binaa.ocr.core.archive.PaymentRecord
import com.binaa.ocr.core.archive.PaymentStatus
import com.binaa.ocr.ui.theme.Binaa
import java.time.Instant
import java.time.ZoneId

/**
 * «دفتر البنوك» في الشاشة الرئيسية: التحويلات الواردة التي لم تُغلق بعد، الأحدث أولًا.
 * إن حُفظ إيصالها (من الحارس أو المشاركة) يظهر اسمه 📎. «أدخلته» أو «شراء مباشر» يُغلقها.
 * [receipts] = الإيصالات المحفوظة («للإدخال» والأرشيف)؛ «أدخلته» يؤرشف الإيصال المرتبط عبر [onReceiptEntered].
 * «المغلق» (آخر 7 أيام): «إعادة فتح» يعيد السطر، ويعيد إيصاله المرتبط إلى «للإدخال» عبر [onReceiptRestored].
 */
@Composable
fun BankLedgerCard(
    receipts: List<PaymentRecord> = emptyList(),
    onReceiptEntered: (String) -> Unit = {},
    onReceiptRestored: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val colors = Binaa.colors
    var entries by remember { mutableStateOf(BankLedger.all(context)) }
    var listening by remember { mutableStateOf(WhatsAppNameListener.enabled(context)) }
    var showAll by remember { mutableStateOf(false) }
    var showClosed by remember { mutableStateOf(false) }
    var settling by remember { mutableStateOf<String?>(null) }
    var selectedBank by remember { mutableStateOf<String?>(null) }
    var unparsed by remember { mutableStateOf(BankUnparsedLog.all(context)) }
    var showUnparsed by remember { mutableStateOf(false) }
    var synced by remember { mutableStateOf(BankSync.status(context)) }
    LifecycleResumeEffect(Unit) {
        BankSync.syncAsync(context)
        entries = BankLedger.all(context)
        synced = BankSync.status(context)
        listening = WhatsAppNameListener.enabled(context)
        unparsed = BankUnparsedLog.all(context)
        onPauseOrDispose { }
    }
    // «تم» على إيصال مرتبط يغيّر حالة سطره هنا: نعيد القراءة كلما تغيّرت الإيصالات.
    LaunchedEffect(receipts) { entries = BankLedger.all(context) }
    val open = entries.filter { it.state == BankEntry.OPEN }
    val links = remember(entries, receipts) { BankLedger.links(entries, receipts) }
    Column(
        Modifier
            .fillMaxWidth()
            .background(colors.card, MaterialTheme.shapes.large)
            .border(1.dp, colors.divider, MaterialTheme.shapes.large)
            .padding(12.dp)
            .testTag("bank-ledger"),
    ) {
        Text(
            stringResource(R.string.ledger_title, open.size),
            style = MaterialTheme.typography.titleMedium,
            color = colors.text,
        )
        // 🔗 الربط بتطبيق بناء: ما طابق فاتورة بنك يُغلق هنا وحده
        Text(
            when {
                !BankSync.linked(context) -> stringResource(R.string.ledger_sync_off)
                synced.second != null -> stringResource(R.string.ledger_sync_error, synced.second!!)
                synced.first > 0 -> stringResource(R.string.ledger_sync_on, timeText(synced.first))
                else -> stringResource(R.string.ledger_sync_pending)
            },
            style = MaterialTheme.typography.bodySmall,
            color = colors.textMuted,
        )
        if (!listening) {
            Text(stringResource(R.string.ledger_needs_listener), style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
            return@Column
        }
        val weekAgo = System.currentTimeMillis() - 7L * 86_400_000L
        // ↑ الصادر منك: بطاقة لكل مبلغ خرج، مع «أدخلته» (كل صادر يمر بالمحاسبة، حتى الشخصي). بعدها إلى «المغلق».
        val outs = entries.filter { it.state == BankEntry.OUT }.sortedByDescending { it.at }
        if (outs.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.ledger_out_title, outs.size, grouped(outs.sumOf { it.cents } / 100)),
                style = MaterialTheme.typography.titleSmall,
                color = colors.text,
            )
            outs.take(20).forEach { e ->
                val d = Instant.ofEpochMilli(e.at).atZone(ZoneId.systemDefault())
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .border(1.dp, colors.divider, MaterialTheme.shapes.medium)
                        .padding(10.dp)
                        .testTag("ledger-out-${e.id}"),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "↑ " + (e.name ?: e.phone ?: "—"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.text,
                            modifier = Modifier.weight(1f),
                        )
                        Text("\u2066" + grouped(e.cents / 100) + " MRU\u2069", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = colors.text)
                    }
                    Text(
                        providerName(e.provider) + " · \u2066" +
                            d.dayOfMonth.toString().padStart(2, '0') + "/" + d.monthValue.toString().padStart(2, '0') + " " +
                            d.hour.toString().padStart(2, '0') + ":" + d.minute.toString().padStart(2, '0') + "\u2069",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textMuted,
                    )
                    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { BankLedger.setState(context, e.id, BankEntry.OUT_DONE); entries = BankLedger.all(context) },
                            colors = ButtonDefaults.buttonColors(containerColor = colors.brand),
                            modifier = Modifier.testTag("ledger-out-done-${e.id}"),
                        ) { Text(stringResource(R.string.ledger_done), color = colors.onBrand) }
                    }
                }
            }
        }
        // ✓ المغلق (آخر 7 أيام): نوع الإغلاق، و«إعادة فتح» لضغطة بالخطأ. «مسجّل في تطبيق بناء» يُغلق من هناك، فلا يُعاد فتحه هنا.
        val closed = entries.filter { it.state in CLOSED && it.at >= weekAgo }.sortedByDescending { it.at }
        if (closed.isNotEmpty()) {
            OutlinedButton(onClick = { showClosed = !showClosed }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp).testTag("ledger-closed")) {
                Text(
                    stringResource(R.string.ledger_closed_title, closed.size) + if (showClosed) "  ▴" else "  ▾",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.text,
                )
            }
            if (showClosed) {
                closed.take(30).forEach { e ->
                    val d = Instant.ofEpochMilli(e.at).atZone(ZoneId.systemDefault())
                    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                (if (e.outgoing) "↑ " else "") + providerName(e.provider) + " · " + whoOf(e) + " · \u2066" +
                                    d.dayOfMonth.toString().padStart(2, '0') + "/" + d.monthValue.toString().padStart(2, '0') + " " +
                                    d.hour.toString().padStart(2, '0') + ":" + d.minute.toString().padStart(2, '0') + "\u2069",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textMuted,
                                modifier = Modifier.weight(1f),
                            )
                            Text("\u2066" + grouped(e.cents / 100) + " MRU\u2069", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = colors.text)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            // تلقائي: أي إيصال أغلقه («إيصال الحارس 13:35» أو «إيصال محفوظ: الاسم»)، لتعرف لماذا.
                            val reason = if (e.state == BankEntry.AUTO) BankLedger.autoReason(context, e.id) else null
                            Text(
                                when {
                                    reason?.startsWith("G|") == true -> stringResource(
                                        R.string.ledger_closed_auto_guard,
                                        reason.removePrefix("G|").toLongOrNull()?.let { timeText(it) } ?: "",
                                    )
                                    reason?.startsWith("S|") == true -> stringResource(R.string.ledger_closed_auto_saved, reason.removePrefix("S|"))
                                    else -> stringResource(
                                        when (e.state) {
                                            BankEntry.DONE -> R.string.ledger_closed_done
                                            BankEntry.DIRECT -> R.string.ledger_closed_direct
                                            BankEntry.AUTO -> R.string.ledger_closed_auto
                                            BankEntry.OUT_DONE -> R.string.ledger_closed_out_done
                                            BankEntry.OUT_SKIP -> R.string.ledger_closed_out_skip
                                            else -> R.string.ledger_closed_matched
                                        },
                                    )
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textMuted,
                                modifier = Modifier.weight(1f),
                            )
                            if (e.state != BankEntry.MATCHED) {
                                val reopenLabel = stringResource(R.string.ledger_reopen)
                                // «↩» صغير في آخر السطر (مثل الأرشيف)، لا زر كبير.
                                TextButton(
                                    onClick = {
                                        val receipt = links[e.id]
                                        val wasDone = e.state == BankEntry.DONE || e.state == BankEntry.AUTO
                                        BankLedger.setState(context, e.id, if (e.outgoing) BankEntry.OUT else BankEntry.OPEN)
                                        entries = BankLedger.all(context)
                                        if (wasDone && receipt?.status == PaymentStatus.ARCHIVED) onReceiptRestored(receipt.id)
                                    },
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                                    modifier = Modifier.testTag("ledger-reopen-${e.id}").semantics { contentDescription = reopenLabel },
                                ) { Text("↩", style = MaterialTheme.typography.titleMedium, color = colors.textMuted) }
                            }
                        }
                    }
                }
            }
        }
        // 🏦 كل بنك في خانة: المفتوح فيه، و«تسوية» تصفّره بعد ضبط حساباته (بلا أرشيف).
        val banks = entries.map { it.provider }.distinct().sortedBy { BANK_ORDER.indexOf(it).let { i -> if (i < 0) 99 else i } }
        // أزرار البنوك في الأعلى: الضغط يعرض دفعات ذلك البنك فقط. أول مرة: البنك صاحب أكثر دفعات مفتوحة.
        val selected = selectedBank?.takeIf { it in banks } ?: banks.maxByOrNull { b -> open.count { it.provider == b } }
        if (banks.size > 1) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                banks.forEach { b ->
                    FilterChip(
                        selected = b == selected,
                        onClick = { selectedBank = b; showAll = false },
                        label = { Text(providerName(b) + " " + open.count { it.provider == b }) },
                        modifier = Modifier.testTag("ledger-chip-$b"),
                    )
                }
            }
        }
        listOfNotNull(selected).forEach { bank ->
            // الأقدم أولًا: ما تأخر يُعالج قبل غيره.
            val bankOpen = open.filter { it.provider == bank }.sortedBy { it.at }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth().testTag("ledger-bank-$bank"), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    // العدد في العنوان وفي زر البنك أصلًا، فلا يُكرر هنا.
                    providerName(bank),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.text,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { settling = bank }, modifier = Modifier.testTag("ledger-settle-$bank")) { Text(stringResource(R.string.ledger_settle), color = colors.error) }
            }
            val shown = if (showAll) bankOpen else bankOpen.take(8)
            shown.forEachIndexed { i, e ->
                // فاصل رفيع بين الدفعات: لا يلتصق زر دفعة باسم التي بعدها.
                if (i > 0) Box(Modifier.fillMaxWidth().padding(vertical = 8.dp).height(1.dp).background(colors.divider))
                val day = Instant.ofEpochMilli(e.at).atZone(ZoneId.systemDefault())
                val match = links[e.id]
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            whoOf(e),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.text,
                            modifier = Modifier.weight(1f),
                        )
                        Text("\u2066" + grouped(e.cents / 100) + " MRU\u2069", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = colors.text)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "\u2066" + day.dayOfMonth.toString().padStart(2, '0') + "/" + day.monthValue.toString().padStart(2, '0') + " " +
                                day.hour.toString().padStart(2, '0') + ":" + day.minute.toString().padStart(2, '0') + "\u2069" +
                                (e.ref?.takeIf { e.name == null && e.phone == null }?.let { " · " + stringResource(R.string.ledger_ref_short, it.takeLast(4)) } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textMuted,
                        )
                        // ⏰ مفتوح منذ أكثر من 12 ساعة: علامة برتقالية.
                        val ageH = (System.currentTimeMillis() - e.at) / 3_600_000L
                        if (ageH >= 12) {
                            Text(
                                "  ⏰ " + if (ageH < 48) stringResource(R.string.ledger_age_hours, ageH) else stringResource(R.string.ledger_age_days, ageH / 24),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.uncertainBorder,
                                modifier = Modifier.testTag("ledger-age-${e.id}"),
                            )
                        }
                        // 💬 رقم المرسل ⇒ محادثة واتساب معه (أيقونة صغيرة في سطر الوقت).
                        e.phone?.takeIf { it.length == 8 && it.all(Char::isDigit) }?.let { phone ->
                            Text(
                                "  💬 " + phone,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.brand,
                                modifier = Modifier
                                    .clickable {
                                        runCatching {
                                            context.startActivity(
                                                android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://wa.me/222$phone"))
                                                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                                            )
                                        }
                                    }
                                    .padding(vertical = 6.dp)
                                    .testTag("ledger-wa-${e.id}"),
                            )
                        }
                    }
                    match?.let { m ->
                        Text(
                            stringResource(R.string.ledger_receipt_saved, m.name),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textMuted,
                            modifier = Modifier.testTag("ledger-receipt-${e.id}"),
                        )
                    }
                    // 🧠 عادة هذا الزبون: «💡 عادةً شراء مباشر (4 مرات)»، والزر المقترح هو الممتلئ.
                    val habit = remember(e.name, entries) { BankLedger.habitOf(context, e.name) }
                    val hint = BankLedger.suggestion(habit.first, habit.second)
                    if (hint != null) {
                        Text(
                            if (hint == BankEntry.DIRECT) stringResource(R.string.ledger_habit_direct, habit.second) else stringResource(R.string.ledger_habit_done, habit.first),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.brand,
                            modifier = Modifier.testTag("ledger-habit-${e.id}"),
                        )
                    }
                    val onDone = {
                        BankLedger.setState(context, e.id, BankEntry.DONE)
                        entries = BankLedger.all(context)
                        match?.takeIf { it.status == PaymentStatus.PENDING }?.let { onReceiptEntered(it.id) }
                        Unit
                    }
                    val onDirect = { BankLedger.setState(context, e.id, BankEntry.DIRECT); entries = BankLedger.all(context) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (hint == BankEntry.DIRECT) {
                            OutlinedButton(onClick = onDone) { Text(stringResource(R.string.ledger_done)) }
                            Button(onClick = onDirect, colors = ButtonDefaults.buttonColors(containerColor = colors.brand)) {
                                Text(stringResource(R.string.ledger_direct), color = colors.onBrand)
                            }
                        } else {
                            Button(onClick = onDone, colors = ButtonDefaults.buttonColors(containerColor = colors.brand)) {
                                Text(stringResource(R.string.ledger_done), color = colors.onBrand)
                            }
                            OutlinedButton(onClick = onDirect) { Text(stringResource(R.string.ledger_direct)) }
                        }
                    }
                }
            }
            if (bankOpen.size > shown.size) {
                TextButton(onClick = { showAll = true }) { Text(stringResource(R.string.ledger_more, bankOpen.size - shown.size)) }
            }
        }
        if (open.isEmpty()) {
            Text(stringResource(R.string.ledger_empty), style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
        }
        // 🔍 إشعارات بنوك لم تُفهم: «نسخ» ثم أرسلها لتُضاف صيغتها. «مسح» بعد الإرسال.
        if (unparsed.isNotEmpty()) {
            OutlinedButton(onClick = { showUnparsed = !showUnparsed }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp).testTag("ledger-unparsed")) {
                Text(
                    stringResource(R.string.ledger_unparsed_title, unparsed.size) + if (showUnparsed) "  ▴" else "  ▾",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textMuted,
                )
            }
            if (showUnparsed) {
                unparsed.take(10).forEach { n ->
                    Text(
                        (n.title?.let { "$it — " } ?: "") + n.text,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textMuted,
                        maxLines = 3,
                        modifier = Modifier.padding(vertical = 2.dp),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                        cm?.setPrimaryClip(android.content.ClipData.newPlainText("bank notices", BankUnparsedLog.asText(unparsed)))
                        android.widget.Toast.makeText(context, context.getString(R.string.ledger_unparsed_copied), android.widget.Toast.LENGTH_SHORT).show()
                    }, modifier = Modifier.testTag("ledger-unparsed-copy")) { Text(stringResource(R.string.ledger_unparsed_copy)) }
                    TextButton(onClick = { BankUnparsedLog.clear(context); unparsed = emptyList() }) {
                        Text(stringResource(R.string.ledger_unparsed_clear), color = colors.error)
                    }
                }
            }
        }
    }
    settling?.let { bank ->
        val inBank = entries.filter { it.provider == bank }
        val stillOpen = inBank.filter { it.state == BankEntry.OPEN }
        AlertDialog(
            onDismissRequest = { settling = null },
            title = { Text(stringResource(R.string.ledger_settle_title, providerName(bank))) },
            text = {
                Text(
                    stringResource(R.string.ledger_settle_body, inBank.size) +
                        if (stillOpen.isEmpty()) "" else "\n" + stringResource(R.string.ledger_settle_open_warning, stillOpen.size, grouped(stillOpen.sumOf { it.cents } / 100)),
                )
            },
            confirmButton = {
                TextButton(onClick = { BankLedger.settle(context, bank); entries = BankLedger.all(context); settling = null }, modifier = Modifier.testTag("ledger-settle-confirm")) {
                    Text(stringResource(R.string.ledger_settle_confirm), color = colors.error)
                }
            },
            dismissButton = { TextButton(onClick = { settling = null }) { Text(stringResource(R.string.intake_cancel), color = colors.text) } },
        )
    }
}

/** من؟ الاسم، وإلا الرقم، وإلا «💵 إيداع» (إيداع من نقطة البنك بلا مرسل) مع رقم المعاملة إن وُجد. */
@Composable
private fun whoOf(e: BankEntry): String = e.name ?: e.phone ?: stringResource(R.string.ledger_deposit)

private val BANK_ORDER = listOf("BANKILY", "MASRVI", "SEDAD", "BIMBANK", "CLICK", "BCIPAY")

private val CLOSED = setOf(BankEntry.DONE, BankEntry.DIRECT, BankEntry.AUTO, BankEntry.MATCHED, BankEntry.OUT_DONE, BankEntry.OUT_SKIP)

private fun grouped(n: Long): String = n.toString().reversed().chunked(3).joinToString(" ").reversed()

@Composable
private fun providerName(p: String): String = stringResource(
    when (p) {
        "BANKILY" -> R.string.provider_bankily
        "BIMBANK" -> R.string.provider_bimbank
        "SEDAD" -> R.string.provider_sedad
        "BCIPAY" -> R.string.provider_bcipay
        "MASRVI" -> R.string.provider_masrvi
        "CLICK" -> R.string.provider_click
        else -> R.string.provider_other
    },
)

private fun timeText(ms: Long): String {
    val t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    return "\u2066" + t.hour.toString().padStart(2, '0') + ":" + t.minute.toString().padStart(2, '0') + "\u2069"
}
