package com.binaa.ocr.ui.main

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.binaa.ocr.BuildConfig
import com.binaa.ocr.R
import com.binaa.ocr.core.archive.PaymentRecord
import com.binaa.ocr.core.archive.PaymentStatus
import com.binaa.ocr.guard.BankEntry
import com.binaa.ocr.guard.BankLedger
import com.binaa.ocr.guard.BankSync
import com.binaa.ocr.guard.BankUnparsedLog
import com.binaa.ocr.guard.GuardCard
import com.binaa.ocr.guard.WhatsAppNameListener
import com.binaa.ocr.intake.displayName
import com.binaa.ocr.intake.providerLabel
import com.binaa.ocr.ui.home.HomeState
import com.binaa.ocr.ui.theme.Binaa
import java.time.Instant
import kotlinx.coroutines.launch
import java.time.ZoneId

/** الصفحات الثلاث في أسفل الشاشة. */
enum class Page { LEDGER, CLOSED, SETTINGS }

/**
 * Binaa OCR بثلاث صفحات: «الدفتر» (كل ما ينتظرك: تحويلات واردة وصادرة، وإيصالات بلا تحويل — قائمة واحدة)،
 * و«المغلق» (ما أُغلق، وسببه، و↩)، و«الإعدادات» (الحارس، الربط، التسوية، لم تُفهم).
 * المحرك كما هو: BankLedger وPaymentStore والحارس والمزامنة.
 */
@Composable
fun MainScreen(
    state: HomeState,
    onEntered: (String) -> Unit,
    onRestore: (String) -> Unit,
    onOpen: (PaymentRecord) -> Unit,
    onCloseImage: () -> Unit,
    onDelete: (PaymentRecord) -> Unit,
    onConfirmDelete: () -> Unit,
    onCancelDelete: () -> Unit,
    onCheckUpdate: ((Boolean) -> Unit) -> Unit = {},
    onRename: (String, String) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val colors = Binaa.colors
    var page by rememberSaveable { mutableStateOf(Page.LEDGER) }
    var entries by remember { mutableStateOf(BankLedger.all(context)) }
    var listening by remember { mutableStateOf(WhatsAppNameListener.enabled(context)) }
    var synced by remember { mutableStateOf(BankSync.status(context)) }
    var unparsed by remember { mutableStateOf(BankUnparsedLog.all(context)) }
    LifecycleResumeEffect(Unit) {
        BankSync.syncAsync(context)
        entries = BankLedger.all(context)
        listening = WhatsAppNameListener.enabled(context)
        synced = BankSync.status(context)
        unparsed = BankUnparsedLog.all(context)
        onPauseOrDispose { }
    }
    // «تم» على إيصال مرتبط يغيّر سطره في الدفتر: نعيد القراءة كلما تغيّرت الإيصالات.
    LaunchedEffect(state.pending, state.archived) { entries = BankLedger.all(context) }
    val reload = { entries = BankLedger.all(context) }
    val receipts = state.pending + state.archived
    val links = remember(entries, receipts) { BankLedger.links(entries, receipts) }
    val waiting = entries.count { it.state == BankEntry.OPEN || it.state == BankEntry.OUT } +
        state.pending.count { r -> links.values.none { it.id == r.id } }

    Scaffold(
        containerColor = colors.background,
        bottomBar = {
            NavigationBar(containerColor = colors.card) {
                NavigationBarItem(
                    selected = page == Page.LEDGER,
                    onClick = { page = Page.LEDGER },
                    icon = { Text("📒") },
                    label = { Text(stringResource(R.string.v3_tab_ledger, waiting)) },
                    modifier = Modifier.testTag("nav-ledger"),
                )
                NavigationBarItem(
                    selected = page == Page.CLOSED,
                    onClick = { page = Page.CLOSED },
                    icon = { Text("✓") },
                    label = { Text(stringResource(R.string.v3_tab_closed)) },
                    modifier = Modifier.testTag("nav-closed"),
                )
                NavigationBarItem(
                    selected = page == Page.SETTINGS,
                    onClick = { page = Page.SETTINGS },
                    icon = { Text(if (!listening) "⚠️" else "⚙️") },
                    label = { Text(stringResource(R.string.v3_tab_settings)) },
                    modifier = Modifier.testTag("nav-settings"),
                )
            }
        },
    ) { inner ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(inner)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp),
        ) {
            Spacer(Modifier.height(14.dp))
            Header(state, synced, listening, onSettingsPage = page == Page.SETTINGS) { page = Page.SETTINGS }
            Spacer(Modifier.height(10.dp))
            when (page) {
                Page.LEDGER -> LedgerPage(state, entries, links, reload, onEntered, onOpen, onDelete, onRename)
                Page.CLOSED -> ClosedPage(state, entries, links, reload, onRestore, onOpen, onDelete)
                Page.SETTINGS -> SettingsPage(entries, unparsed, synced, listening, reload, onCheckUpdate) { unparsed = BankUnparsedLog.all(context); reload() }
            }
            Spacer(Modifier.height(20.dp))
        }
    }

    state.deleting?.let { record ->
        AlertDialog(
            onDismissRequest = onCancelDelete,
            title = { Text(stringResource(R.string.home_delete_title)) },
            text = { Text(stringResource(R.string.home_delete_body, displayName(record.name), grouped(record.amountCents / 10), record.date)) },
            confirmButton = {
                TextButton(onClick = onConfirmDelete, modifier = Modifier.testTag("delete-confirm")) { Text(stringResource(R.string.home_delete), color = colors.error) }
            },
            dismissButton = { TextButton(onClick = onCancelDelete) { Text(stringResource(R.string.intake_cancel), color = colors.text) } },
        )
    }
    state.viewing?.let { (record, image) ->
        AlertDialog(
            onDismissRequest = onCloseImage,
            confirmButton = { TextButton(onClick = onCloseImage) { Text(stringResource(R.string.intake_close), color = colors.text) } },
            title = { Text(displayName(record.name)) },
            text = {
                if (image != null) {
                    Image(bitmap = image, contentDescription = stringResource(R.string.intake_preview_description), contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp))
                } else {
                    Text(stringResource(R.string.home_image_loading), color = colors.textMuted)
                }
            },
        )
    }
}

/** العنوان، وسطر حالة صغير، وشريط «نسخة جديدة» إن وُجدت. */
@Composable
private fun Header(state: HomeState, synced: Pair<Long, String?>, listening: Boolean, onSettingsPage: Boolean = false, onSettings: () -> Unit) {
    val colors = Binaa.colors
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.v3_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = colors.text, modifier = Modifier.weight(1f))
        // 💱 الوحدة مرة واحدة هنا، والبطاقات أرقام فقط (الاسم يتسع في سطر واحد).
        Text(stringResource(R.string.v3_unit_mro), style = MaterialTheme.typography.labelMedium, color = colors.textMuted)
    }
    // حالة في سطر واحد؛ ما يحتاج إجراء يظهر هنا ويفتح الإعدادات.
    val guardOff = !com.binaa.ocr.guard.Guard.permitted(context)
    val status = when {
        guardOff -> stringResource(R.string.v3_status_guard_off)
        !listening -> stringResource(R.string.v3_status_listener_off)
        !BankSync.linked(context) -> stringResource(R.string.v3_status_not_linked)
        synced.second != null -> stringResource(R.string.ledger_sync_error, synced.second!!)
        synced.first > 0 -> stringResource(R.string.ledger_sync_on, clock(synced.first))
        else -> stringResource(R.string.ledger_sync_pending)
    }
    val warn = guardOff || !listening || !BankSync.linked(context) || synced.second != null
    // في الإعدادات بطاقة «تطبيق بناء» تقول الحالة نفسها: لا تكرار (إلا تنبيه يحتاج إجراء).
    if (warn || !onSettingsPage) Text(
        status,
        style = MaterialTheme.typography.bodySmall,
        color = if (warn) colors.uncertainBorder else colors.textMuted,
        modifier = if (warn) Modifier.clickable(onClick = onSettings).padding(vertical = 4.dp) else Modifier.padding(vertical = 4.dp),
    )
    state.update?.let { u ->
        // ⬆️ ضغطة: ينزّل التحديث داخل التطبيق ثم نافذة «تثبيت». فشل التنزيل ⇒ يفتح الرابط في المتصفح كما كان.
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        var downloading by remember { mutableStateOf(false) }
        val allowFirst = stringResource(R.string.update_allow_first)
        Spacer(Modifier.height(6.dp))
        Text(
            if (downloading) stringResource(R.string.update_downloading) else stringResource(R.string.update_banner, u.build),
            style = MaterialTheme.typography.titleSmall,
            color = colors.onBrand,
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.brand, MaterialTheme.shapes.medium)
                .clickable(enabled = !downloading) {
                    if (!com.binaa.ocr.update.UpdateInstaller.canInstall(context)) {
                        android.widget.Toast.makeText(context, allowFirst, android.widget.Toast.LENGTH_LONG).show()
                        com.binaa.ocr.update.UpdateInstaller.openPermissionSettings(context)
                        return@clickable
                    }
                    downloading = true
                    scope.launch {
                        val apk = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.binaa.ocr.update.UpdateInstaller.download(context, u.url) }
                        downloading = false
                        if (apk != null) {
                            runCatching { com.binaa.ocr.update.UpdateInstaller.install(context, apk) }
                        } else {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        }
                    }
                }
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .testTag("update-banner"),
        )
    }
}

/** عنصر في الدفتر: تحويل من إشعار بنك، أو إيصال محفوظ ليس له تحويل. */
private sealed interface Item {
    val at: Long
    val provider: String?

    data class Entry(val e: BankEntry) : Item {
        override val at get() = e.at
        override val provider get() = e.provider
    }

    data class Receipt(val r: PaymentRecord) : Item {
        override val at get() = r.savedAtMillis
        override val provider get() = r.provider
    }
}

/** «الدفتر»: كل ما ينتظرك في قائمة واحدة، الأقدم أولًا، مع تصفية بالبنك. */
@Composable
private fun LedgerPage(
    state: HomeState,
    entries: List<BankEntry>,
    links: Map<String, PaymentRecord>,
    reload: () -> Unit,
    onEntered: (String) -> Unit,
    onOpen: (PaymentRecord) -> Unit,
    onDelete: (PaymentRecord) -> Unit,
    onRename: (String, String) -> Unit,
) {
    val colors = Binaa.colors
    val linked = links.values.map { it.id }.toSet()
    val items: List<Item> = (
        entries.filter { it.state == BankEntry.OPEN || it.state == BankEntry.OUT }.map { Item.Entry(it) } +
            state.pending.filter { it.id !in linked }.map { Item.Receipt(it) }
        ).sortedByDescending { it.at } // الأحدث أولًا
    var bank by rememberSaveable { mutableStateOf<String?>(null) }
    val banks = items.mapNotNull { it.provider }.distinct().sortedBy { BANK_ORDER.indexOf(it).let { i -> if (i < 0) 99 else i } }
    if (banks.size > 1) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            FilterChip(selected = bank == null, onClick = { bank = null }, label = { Text(stringResource(R.string.v3_all, items.size), style = MaterialTheme.typography.labelMedium) }, modifier = Modifier.testTag("chip-all"))
            banks.forEach { b ->
                FilterChip(
                    selected = bank == b,
                    onClick = { bank = b },
                    label = { Text(providerLabel(b) + " " + items.count { it.provider == b }, style = MaterialTheme.typography.labelMedium) },
                    modifier = Modifier.testTag("chip-$b"),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
    }
    val shown = items.filter { bank == null || it.provider == bank }
    if (shown.isEmpty()) {
        Text(
            stringResource(R.string.v3_nothing_waiting),
            style = MaterialTheme.typography.titleMedium,
            color = colors.found,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp).testTag("ledger-empty"),
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        shown.forEach { item ->
            when (item) {
                is Item.Entry -> EntryCard(item.e, links[item.e.id], state.icons[item.e.provider], reload, onEntered, onOpen, BankLedger.swapPartner(entries, item.e))
                is Item.Receipt -> ReceiptCard(item.r, state.icons[item.r.provider], onEntered, onOpen, onDelete, onRename)
            }
        }
    }
}

/** بطاقة تحويل: البنك والوقت والمبلغ، ثم الاسم، ثم التفاصيل، ثم الأزرار. */
@Composable
private fun EntryCard(e: BankEntry, receipt: PaymentRecord?, icon: androidx.compose.ui.graphics.ImageBitmap?, reload: () -> Unit, onEntered: (String) -> Unit, onOpen: (PaymentRecord) -> Unit, partner: BankEntry? = null) {
    val context = LocalContext.current
    val colors = Binaa.colors
    val out = e.state == BankEntry.OUT
    val t = Instant.ofEpochMilli(e.at).atZone(ZoneId.systemDefault())
    val ageH = (System.currentTimeMillis() - e.at) / 3_600_000L
    val habit = remember(e.name, e.state) { BankLedger.habitOf(context, e.name) }
    val hint = if (out) null else BankLedger.suggestion(habit.first, habit.second)
    // بنظرة واحدة: الشريط وأيقونة البنك بلونه الرسمي = أي بنك؛ الخلفية والشارة = وارد (أبيض، أخضر) أم صادر (رمادي).
    val bank = bankColor(e.provider, icon)
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(MaterialTheme.shapes.large)
            .background(if (out) OUT_BG else colors.card)
            .border(1.dp, if (ageH >= 12) colors.uncertainBorder else colors.divider, MaterialTheme.shapes.large)
            .testTag("entry-${e.id}"),
    ) {
    Box(Modifier.width(7.dp).fillMaxHeight().background(bank))
    Column(
        Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        // بطاقة مضغوطة: السطر الأول البنك والاسم والمبلغ؛ الثاني الاتجاه والوقت؛ ثم الأزرار.
        var editing by remember { mutableStateOf(false) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            BankMark(providerLabel(e.provider), icon, bank)
            Spacer(Modifier.width(8.dp))
            Text(
                (e.name?.replace(Regex("\\s+"), " ") ?: e.phone?.let { "\u2066$it\u2069" } ?: stringResource(if (e.outgoing) R.string.v3_transfer_no_name else R.string.ledger_deposit)) +
                    if (e.name == null) "  ✏️" else "",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = colors.text,
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).clickable { editing = true }.testTag("name-${e.id}"),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                // الاتجاه في المبلغ نفسه (مثل كشف الحساب): وارد «+» أخضر، صادر «−» أحمر.
                "\u2066" + (if (out) "− " else "+ ") + grouped(e.cents / 10) + "\u2069",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (out) OUT_AMOUNT else IN_AMOUNT,
            )
        }
        if (editing) {
            var text by remember { mutableStateOf(e.name.orEmpty()) }
            AlertDialog(
                onDismissRequest = { editing = false },
                title = { Text(stringResource(R.string.v3_name_title)) },
                text = {
                    androidx.compose.material3.OutlinedTextField(
                        value = text,
                        onValueChange = { text = it.take(60) },
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.v3_name_hint)) },
                        modifier = Modifier.testTag("name-field"),
                    )
                },
                confirmButton = {
                    TextButton(onClick = { BankLedger.setName(context, e.id, text); editing = false; reload() }, modifier = Modifier.testTag("name-save")) {
                        Text(stringResource(R.string.v3_name_save), color = colors.brand)
                    }
                },
                dismissButton = { TextButton(onClick = { editing = false }) { Text(stringResource(R.string.intake_cancel), color = colors.text) } },
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "\u2066" + t.dayOfMonth.toString().padStart(2, '0') + "/" + t.monthValue.toString().padStart(2, '0') + " " +
                    t.hour.toString().padStart(2, '0') + ":" + t.minute.toString().padStart(2, '0') + "\u2069" +
                    (e.ref?.takeIf { e.name == null && e.phone == null }?.let { " · " + stringResource(R.string.ledger_ref_short, it.takeLast(4)) } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textMuted,
            )
            if (ageH >= 12) {
                Text(
                    "  ⏰ " + if (ageH < 48) stringResource(R.string.ledger_age_hours, ageH) else stringResource(R.string.ledger_age_days, ageH / 24),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.uncertainBorder,
                )
            }
            Spacer(Modifier.weight(1f))
            e.phone?.takeIf { it.length == 8 && it.all(Char::isDigit) }?.let { phone ->
                Text(
                    "💬 \u2066$phone\u2069",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.brand,
                    modifier = Modifier
                        .clickable {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/222$phone")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        }
                        .padding(vertical = 4.dp)
                        .testTag("wa-${e.id}"),
                )
            }
        }
        receipt?.let { r ->
            Text(
                stringResource(R.string.ledger_receipt_saved, r.name),
                style = MaterialTheme.typography.bodySmall,
                color = colors.brand,
                modifier = Modifier.clickable { onOpen(r) }.padding(vertical = 2.dp),
            )
        }
        if (hint != null) {
            Text(
                if (hint == BankEntry.DIRECT) stringResource(R.string.ledger_habit_direct, habit.second) else stringResource(R.string.ledger_habit_done, habit.first),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.brand,
            )
        }
        // ✓ «قيّدتها» يسأل أولًا أيضًا: لا تختفي دفعة بضغطة خاطئة (المالك 31/12).
        var askDone by remember(e.id) { mutableStateOf(false) }
        val done = { askDone = true }
        if (askDone) {
            ConfirmClose(
                body = stringResource(R.string.ledger_done_confirm_body, "\u2066" + grouped(e.cents / 10) + "\u2069", e.name ?: e.phone ?: stringResource(R.string.ledger_deposit)),
                tag = "done-confirm-${e.id}",
                onDismiss = { askDone = false },
            ) {
                askDone = false
                BankLedger.setState(context, e.id, if (out) BankEntry.OUT_DONE else BankEntry.DONE)
                reload()
                receipt?.takeIf { it.status == PaymentStatus.PENDING }?.let { onEntered(it.id) }
            }
        }
        // 🛒 لا يُغلق شيء إلا بإذن صريح (المالك 31/12): «شراء مباشر» يسأل أولًا.
        var askDirect by remember(e.id) { mutableStateOf(false) }
        val direct = { askDirect = true }
        if (askDirect) {
            AlertDialog(
                onDismissRequest = { askDirect = false },
                title = { Text(stringResource(R.string.ledger_direct_confirm_title)) },
                text = { Text(stringResource(R.string.ledger_direct_confirm_body, "\u2066" + grouped(e.cents / 10) + "\u2069", e.name ?: e.phone ?: stringResource(R.string.ledger_deposit))) },
                confirmButton = {
                    TextButton(onClick = { askDirect = false; BankLedger.setState(context, e.id, BankEntry.DIRECT); reload() }, modifier = Modifier.testTag("direct-confirm-${e.id}")) {
                        Text(stringResource(R.string.ledger_direct_confirm_yes), color = colors.brand)
                    }
                },
                dismissButton = { TextButton(onClick = { askDirect = false }) { Text(stringResource(R.string.intake_cancel), color = colors.text) } },
            )
        }
        // الزران ثابتان: «✓ قيّدتها» الأخضر دائمًا، و«شراء مباشر» بإطار (العادة تُكتب نصًا فقط).
        Row(Modifier.fillMaxWidth().padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (out) {
                // «أدخلته» بلون المبلغ: أحمر للصادر، أخضر للوارد.
                Secondary(stringResource(R.string.ledger_done), done, Modifier.weight(1f).testTag("done-${e.id}"), compact = true, tint = OUT_AMOUNT)
            } else {
                Primary(stringResource(R.string.ledger_done), done, Modifier.weight(1f).testTag("done-${e.id}"), compact = true, color = IN_AMOUNT)
                Secondary(stringResource(R.string.ledger_direct), direct, Modifier.weight(1f).testTag("direct-${e.id}"), compact = true)
            }
        }
        // 🔄 تبديل محتمل (وارد ⇄ صادر بالمبلغ نفسه، في اليوم نفسه، من بنك آخر): قيد OD واحد يغلقهما معًا، بعد سؤال.
        if (partner != null) {
            var askSwap by remember(e.id, partner.id) { mutableStateOf(false) }
            val inE = if (out) partner else e
            val outE = if (out) e else partner
            val pair = providerLabel(outE.provider) + " −" + grouped(e.cents / 10) + " ⇄ " + providerLabel(inE.provider) + " +" + grouped(e.cents / 10)
            Text(
                stringResource(R.string.ledger_swap_hint, "\u2066" + pair + "\u2069", partner.name ?: partner.phone ?: ""),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.brand,
                modifier = Modifier.padding(top = 4.dp),
            )
            Secondary(stringResource(R.string.ledger_swap), { askSwap = true }, Modifier.fillMaxWidth().padding(top = 3.dp).testTag("swap-${e.id}"), compact = true)
            if (askSwap) {
                AlertDialog(
                    onDismissRequest = { askSwap = false },
                    title = { Text(stringResource(R.string.ledger_swap)) },
                    text = { Text(stringResource(R.string.ledger_swap_confirm_body, "\u2066" + pair + "\u2069")) },
                    confirmButton = {
                        TextButton(onClick = { askSwap = false; BankLedger.swap(context, inE.id, outE.id); reload() }, modifier = Modifier.testTag("swap-confirm-${e.id}")) {
                            Text(stringResource(R.string.ledger_swap_confirm_yes), color = colors.brand)
                        }
                    },
                    dismissButton = { TextButton(onClick = { askSwap = false }) { Text(stringResource(R.string.intake_cancel), color = colors.text) } },
                )
            }
        }
    }
    }
}

/** إيصال محفوظ ليس له تحويل في الدفتر (نقدًا، أو من هاتف آخر): «أدخلته» يؤرشفه. لمسة = الصورة، مطوّلة = حذف. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ReceiptCard(
    r: PaymentRecord,
    icon: androidx.compose.ui.graphics.ImageBitmap?,
    onEntered: (String) -> Unit,
    onOpen: (PaymentRecord) -> Unit,
    onDelete: (PaymentRecord) -> Unit,
    onRename: (String, String) -> Unit,
) {
    val colors = Binaa.colors
    val out = r.direction == "OUTGOING"
    var editing by remember { mutableStateOf(false) }
    if (editing) {
        val context = LocalContext.current
        // ✏️ مثل بطاقة التحويل، ومعه أسماء من أرسلوا صورًا في واتساب قرب وقت الإيصال (لمسة = الاسم).
        val names = remember(r.id) { runCatching { com.binaa.ocr.guard.WhatsAppNameListener.namesAround(context, r.savedAtMillis) }.getOrDefault(emptyList()) }
        val placeholders = setOf(stringResource(R.string.guard_source_whatsapp), stringResource(R.string.guard_source_screenshot))
        var text by remember { mutableStateOf(if (r.name in placeholders) "" else r.name) }
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text(stringResource(R.string.v3_name_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (names.isNotEmpty()) {
                        Text(stringResource(R.string.v3_receipt_name_whatsapp), style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
                        names.forEach { (n, t) ->
                            val hm = java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneId.systemDefault()).toLocalTime()
                            androidx.compose.material3.FilterChip(
                                selected = text == n,
                                onClick = { text = n },
                                label = { Text(n + " · \u2066" + hm.hour.toString().padStart(2, '0') + ":" + hm.minute.toString().padStart(2, '0') + "\u2069", maxLines = 1) },
                            )
                        }
                    }
                    androidx.compose.material3.OutlinedTextField(
                        value = text,
                        onValueChange = { text = it.take(60) },
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.v3_name_hint)) },
                        modifier = Modifier.testTag("receipt-name-field"),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { onRename(r.id, text); editing = false }, enabled = text.isNotBlank(), modifier = Modifier.testTag("receipt-name-save")) {
                    Text(stringResource(R.string.v3_name_save), color = colors.brand)
                }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text(stringResource(R.string.intake_cancel), color = colors.text) } },
        )
    }
    // 🎨 الشريط بلون البنك كبطاقة التحويل (بلا بنك معروف ⇒ بلا شريط).
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(MaterialTheme.shapes.large)
            .background(colors.card)
            .border(1.dp, colors.divider, MaterialTheme.shapes.large)
            .combinedClickable(onClick = { onOpen(r) }, onLongClick = { onDelete(r) })
            .testTag("receipt-${r.id}"),
    ) {
    r.provider?.let { p -> Box(Modifier.width(7.dp).fillMaxHeight().background(bankColor(p, icon))) }
    Column(
        Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        // مثل بطاقة التحويل: أيقونة البنك والاسم والمبلغ (بإشارته ولونه) في سطر؛ ثم «📎 إيصال بلا تحويل» والوقت.
        Row(verticalAlignment = Alignment.CenterVertically) {
            r.provider?.let { p ->
                if (icon != null) {
                    Image(bitmap = icon, contentDescription = providerLabel(p), modifier = Modifier.height(26.dp).width(26.dp).clip(MaterialTheme.shapes.small))
                } else {
                    Badge(providerLabel(p), badgeColor(p))
                }
                Spacer(Modifier.width(8.dp))
            }
            Text(
                displayName(r.name),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = colors.text,
                maxLines = 2,
                modifier = Modifier.weight(1f).clickable { editing = true }.testTag("receipt-name-${r.id}"),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "\u2066" + (if (out) "− " else "+ ") + grouped(r.amountCents / 10) + "\u2069",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (out) OUT_AMOUNT else IN_AMOUNT,
                maxLines = 1,
                softWrap = false,
            )
        }
        Text(
            stringResource(R.string.v3_receipt_only) + " · \u2066" + r.date.substring(8, 10) + "/" + r.date.substring(5, 7) + (r.time?.let { " $it" } ?: "") + "\u2069 · " + stringResource(R.string.v3_tap_image),
            style = MaterialTheme.typography.bodySmall,
            color = colors.textMuted,
        )
        // «✓ أدخلته» كبطاقة التحويل: إطار أحمر للصادر، أخضر ممتلئ للوارد.
        val m = Modifier.fillMaxWidth().padding(top = 3.dp).testTag("entered-${r.id}")
        var askDone by remember(r.id) { mutableStateOf(false) }
        if (askDone) {
            ConfirmClose(
                body = stringResource(R.string.ledger_done_confirm_body, "\u2066" + grouped(r.amountCents / 10) + "\u2069", r.name),
                tag = "entered-confirm-${r.id}",
                onDismiss = { askDone = false },
            ) { askDone = false; onEntered(r.id) }
        }
        if (out) Secondary(stringResource(R.string.ledger_done), { askDone = true }, m, compact = true, tint = OUT_AMOUNT)
        else Primary(stringResource(R.string.ledger_done), { askDone = true }, m, compact = true, color = IN_AMOUNT)
    }
    }
}

/** «المغلق»: آخر 7 أيام من الدفتر، والإيصالات المؤرشفة. كل سطر: من؟ كم؟ لماذا أُغلق؟ و↩. */
@Composable
private fun ClosedPage(
    state: HomeState,
    entries: List<BankEntry>,
    links: Map<String, PaymentRecord>,
    reload: () -> Unit,
    onRestore: (String) -> Unit,
    onOpen: (PaymentRecord) -> Unit,
    onDelete: (PaymentRecord) -> Unit,
) {
    val context = LocalContext.current
    val colors = Binaa.colors
    val weekAgo = System.currentTimeMillis() - 7L * 86_400_000L
    val closed = entries.filter { it.state in CLOSED && it.at >= weekAgo }.sortedByDescending { it.at }
    if (closed.isEmpty() && state.archived.isEmpty()) {
        Text(stringResource(R.string.v3_closed_empty), color = colors.textMuted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp))
        return
    }
    Section {
        closed.forEachIndexed { i, e ->
            if (i > 0) Divider()
            val t = Instant.ofEpochMilli(e.at).atZone(ZoneId.systemDefault())
            val reason = if (e.state == BankEntry.AUTO) BankLedger.autoReason(context, e.id) else null
            val swapped = e.state == BankEntry.SWAP || e.state == BankEntry.OUT_SWAP
            val other = if (swapped) BankLedger.swapPartnerId(context, e.id)?.let { id -> entries.firstOrNull { it.id == id } } else null
            ClosedRow(
                title = (if (e.outgoing) "↑ " else "") + (e.name ?: e.phone ?: stringResource(if (e.outgoing) R.string.v3_transfer_no_name else R.string.ledger_deposit)),
                amount = e.cents,
                detail = providerLabel(e.provider) + " · \u2066" + t.dayOfMonth.toString().padStart(2, '0') + "/" + t.monthValue.toString().padStart(2, '0') + " " +
                    t.hour.toString().padStart(2, '0') + ":" + t.minute.toString().padStart(2, '0') + "\u2069 · " + when {
                        swapped -> stringResource(R.string.ledger_closed_swap, other?.let { providerLabel(it.provider) } ?: "")
                        reason?.startsWith("G|") == true -> stringResource(R.string.ledger_closed_auto_guard, reason.removePrefix("G|").toLongOrNull()?.let { clock(it) } ?: "")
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
                tag = "closed-${e.id}",
                onReopen = if (e.state == BankEntry.MATCHED) null else if (swapped) ({ BankLedger.unswap(context, e.id); reload() }) else ({
                    val r = links[e.id]
                    val wasDone = e.state == BankEntry.DONE || e.state == BankEntry.AUTO
                    BankLedger.setState(context, e.id, if (e.outgoing) BankEntry.OUT else BankEntry.OPEN)
                    reload()
                    if (wasDone && r?.status == PaymentStatus.ARCHIVED) onRestore(r.id)
                }),
            )
        }
    }
    if (state.archived.isNotEmpty()) {
        Spacer(Modifier.height(14.dp))
        Text(stringResource(R.string.v3_archived_receipts, state.archived.size), style = MaterialTheme.typography.titleSmall, color = colors.text)
        Spacer(Modifier.height(6.dp))
        Section {
            state.archived.forEachIndexed { i, r ->
                if (i > 0) Divider()
                ClosedRow(
                    title = (if (r.direction == "OUTGOING") "↑ " else "") + displayName(r.name),
                    amount = r.amountCents,
                    detail = (r.provider?.let { providerLabel(it) + " · " } ?: "") + "\u2066" + r.date.substring(8, 10) + "/" + r.date.substring(5, 7) + "\u2069 · " + stringResource(R.string.v3_tap_image),
                    tag = "archived-${r.id}",
                    onClick = { onOpen(r) },
                    onLongClick = { onDelete(r) },
                    onReopen = { onRestore(r.id) },
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ClosedRow(
    title: String,
    amount: Long,
    detail: String,
    tag: String,
    onReopen: (() -> Unit)?,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val colors = Binaa.colors
    val reopen = stringResource(R.string.ledger_reopen)
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick) else Modifier)
            .padding(vertical = 8.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.bodyLarge, color = colors.text, maxLines = 2, modifier = Modifier.weight(1f))
                Text("\u2066" + grouped(amount / 10) + "\u2069", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold, color = colors.text)
            }
            Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
        }
        if (onReopen != null) {
            TextButton(
                onClick = onReopen,
                contentPadding = PaddingValues(horizontal = 10.dp),
                modifier = Modifier.semantics { contentDescription = reopen }.testTag("$tag-reopen"),
            ) { Text("↩", style = MaterialTheme.typography.titleLarge, color = colors.textMuted) }
        }
    }
}

/** «الإعدادات»: الحارس، وقراءة الإشعارات، والربط بتطبيق بناء، والتسوية لكل بنك، و«لم تُفهم». */
@Composable
private fun SettingsPage(
    entries: List<BankEntry>,
    unparsed: List<com.binaa.ocr.guard.UnparsedNotice>,
    synced: Pair<Long, String?>,
    listening: Boolean,
    reload: () -> Unit,
    onCheckUpdate: ((Boolean) -> Unit) -> Unit,
    onClearUnparsed: () -> Unit,
) {
    val context = LocalContext.current
    val colors = Binaa.colors

    GuardCard()
    Spacer(Modifier.height(12.dp))

    Section {
        SectionTitle(stringResource(R.string.v3_settings_notices))
        Text(
            stringResource(if (listening) R.string.v3_listener_on else R.string.ledger_needs_listener),
            style = MaterialTheme.typography.bodySmall,
            color = if (listening) colors.textMuted else colors.uncertainBorder,
        )
        if (!listening) {
            Primary(stringResource(R.string.guard_names_enable), {
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }, Modifier.padding(top = 6.dp))
        }
    }
    Spacer(Modifier.height(12.dp))

    Section {
        SectionTitle(stringResource(R.string.v3_settings_binaa))
        Text(
            when {
                !BankSync.linked(context) -> stringResource(R.string.ledger_sync_off)
                synced.second != null -> stringResource(R.string.ledger_sync_error, synced.second!!)
                synced.first > 0 -> stringResource(
                    R.string.v3_binaa_status,
                    clock(synced.first),
                    entries.count { it.state == BankEntry.MATCHED && it.at >= java.time.LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() },
                )
                else -> stringResource(R.string.ledger_sync_pending)
            },
            style = MaterialTheme.typography.bodySmall,
            color = colors.textMuted,
        )
    }
    Spacer(Modifier.height(12.dp))

    Section {
        SectionTitle(stringResource(R.string.ledger_unparsed_title, unparsed.size))
        if (unparsed.isEmpty()) {
            Text(stringResource(R.string.v3_unparsed_none), style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
        } else {
            unparsed.take(10).forEach { n ->
                Text((n.title?.let { "$it — " } ?: "") + n.text, style = MaterialTheme.typography.bodySmall, color = colors.textMuted, maxLines = 3, modifier = Modifier.padding(vertical = 2.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                Secondary(stringResource(R.string.ledger_unparsed_copy), {
                    context.getSystemService(android.content.ClipboardManager::class.java)
                        ?.setPrimaryClip(android.content.ClipData.newPlainText("bank notices", BankUnparsedLog.asText(unparsed)))
                    android.widget.Toast.makeText(context, context.getString(R.string.ledger_unparsed_copied), android.widget.Toast.LENGTH_SHORT).show()
                }, Modifier)
                // 🔄 ما صار مفهومًا (صيغة أُضيفت بعد وصوله) يدخل الدفتر بوقته الأصلي.
                TextButton(onClick = {
                    val added = BankUnparsedLog.reparse(context)
                    onClearUnparsed()
                    android.widget.Toast.makeText(context, context.getString(R.string.ledger_unparsed_reparsed, added), android.widget.Toast.LENGTH_LONG).show()
                }, modifier = Modifier.testTag("unparsed-reparse")) { Text(stringResource(R.string.ledger_unparsed_reparse), color = colors.brand) }
                TextButton(onClick = { BankUnparsedLog.clear(context); onClearUnparsed() }) { Text(stringResource(R.string.ledger_unparsed_clear), color = colors.error) }
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    // 📡 سجل السماع: كل إشعار بنك (أو فيه مبلغ) وصل إلى التطبيق، وماذا حدث له — لمعرفة أين يضيع تحويل.
    var heard by remember { mutableStateOf(com.binaa.ocr.guard.ListenLog.all(context)) }
    Section {
        SectionTitle(stringResource(R.string.listen_log_title, heard.size))
        if (heard.isEmpty()) {
            Text(stringResource(R.string.listen_log_none), style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
        } else {
            heard.forEach { h ->
                Text(
                    clock(h.at) + " · " + (com.binaa.ocr.guard.BankLedger.providerOf(h.pkg)?.let { providerLabel(it) } ?: h.pkg) + " → " + listenResult(h.result) + "\n" + h.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textMuted,
                    maxLines = 3,
                    modifier = Modifier.padding(vertical = 2.dp),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                Secondary(stringResource(R.string.ledger_unparsed_copy), {
                    context.getSystemService(android.content.ClipboardManager::class.java)
                        ?.setPrimaryClip(android.content.ClipData.newPlainText("listen log", com.binaa.ocr.guard.ListenLog.asText(heard)))
                    android.widget.Toast.makeText(context, context.getString(R.string.ledger_unparsed_copied), android.widget.Toast.LENGTH_SHORT).show()
                }, Modifier.testTag("listen-log-copy"))
                TextButton(onClick = { heard = com.binaa.ocr.guard.ListenLog.all(context) }) { Text(stringResource(R.string.listen_log_refresh), color = colors.brand) }
                TextButton(onClick = { com.binaa.ocr.guard.ListenLog.clear(context); heard = emptyList() }) { Text(stringResource(R.string.ledger_unparsed_clear), color = colors.error) }
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    // 🔄 تحقق من التحديث الآن: إن وُجد يظهر الشريط في الأعلى؛ وإلا رسالة «نسختك الأحدث».
    val upToDate = stringResource(R.string.update_none)
    val found = stringResource(R.string.update_found)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("\u2066" + BuildConfig.VERSION_NAME + "\u2069", style = MaterialTheme.typography.labelSmall, color = colors.textMuted, modifier = Modifier.weight(1f))
        TextButton(onClick = {
            onCheckUpdate { newer -> android.widget.Toast.makeText(context, if (newer) found else upToDate, android.widget.Toast.LENGTH_LONG).show() }
        }, modifier = Modifier.testTag("check-update")) { Text(stringResource(R.string.update_check_now), color = colors.brand) }
    }
}

/** سؤال «✓ قيّدتها؟» قبل أن تختفي الدفعة من الدفتر. */
@Composable
private fun ConfirmClose(body: String, tag: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val colors = Binaa.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ledger_done_confirm_title)) },
        text = { Text(body) },
        confirmButton = { TextButton(onClick = onConfirm, modifier = Modifier.testTag(tag)) { Text(stringResource(R.string.ledger_done_confirm_yes), color = colors.brand) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.intake_cancel), color = colors.text) } },
    )
}

@Composable
private fun listenResult(result: String): String = when {
    result == com.binaa.ocr.guard.ListenLog.ADDED -> stringResource(R.string.listen_added)
    result == com.binaa.ocr.guard.ListenLog.ADDED_OUT -> stringResource(R.string.listen_added_out)
    result == com.binaa.ocr.guard.ListenLog.DUPLICATE -> stringResource(R.string.listen_duplicate)
    result == com.binaa.ocr.guard.ListenLog.UNPARSED -> stringResource(R.string.listen_unparsed)
    result == com.binaa.ocr.guard.ListenLog.UNKNOWN_APP -> stringResource(R.string.listen_unknown_app)
    result == com.binaa.ocr.guard.ListenLog.SUMMARY -> stringResource(R.string.listen_summary)
    result == com.binaa.ocr.guard.ListenLog.NO_TEXT -> stringResource(R.string.listen_no_text)
    result == com.binaa.ocr.guard.ListenLog.CONNECTED -> stringResource(R.string.listen_connected)
    else -> "⚠️ $result"
}

@Composable
private fun Section(content: @Composable () -> Unit) {
    val colors = Binaa.colors
    Column(
        Modifier
            .fillMaxWidth()
            .background(colors.card, MaterialTheme.shapes.large)
            .border(1.dp, colors.divider, MaterialTheme.shapes.large)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) { content() }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = Binaa.colors.text, modifier = Modifier.padding(bottom = 4.dp))
}

@Composable
private fun Divider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Binaa.colors.divider))
}

@Composable
private fun Badge(text: String, color: Color) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = Color.White,
        modifier = Modifier.background(color, MaterialTheme.shapes.small).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
private fun Primary(text: String, onClick: () -> Unit, modifier: Modifier, compact: Boolean = false, color: Color? = null) {
    val colors = Binaa.colors
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = color ?: colors.brand),
        shape = MaterialTheme.shapes.medium,
        contentPadding = if (compact) PaddingValues(horizontal = 12.dp, vertical = 2.dp) else ButtonDefaults.ContentPadding,
        modifier = modifier.height(if (compact) 38.dp else 48.dp),
    ) {
        Text(text, color = colors.onBrand, style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun Secondary(text: String, onClick: () -> Unit, modifier: Modifier, compact: Boolean = false, tint: Color? = null) {
    OutlinedButton(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        border = androidx.compose.foundation.BorderStroke(if (tint != null) 1.5.dp else 1.dp, tint ?: MaterialTheme.colorScheme.outline),
        contentPadding = if (compact) PaddingValues(horizontal = 12.dp, vertical = 2.dp) else ButtonDefaults.ContentPadding,
        modifier = modifier.height(if (compact) 38.dp else 48.dp),
    ) {
        Text(text, color = tint ?: Binaa.colors.text, style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleSmall)
    }
}

/** الصادر بلون محايد لا يستعمله أي بنك: خلفية رمادية فاتحة، وزر وشارة رمادي داكن. */
private val OUT_BG = Color(0xFFEEF0F2)
private val OUT_BUTTON = Color(0xFF455A64)

/** لون المبلغ: وارد أخضر، صادر أحمر (كما في كشوف الحساب). */
private val IN_AMOUNT = Color(0xFF1B7F3B)
private val OUT_AMOUNT = Color(0xFFC62828)

/** لون البنك الرسمي: من أيقونة تطبيقه على الهاتف إن وُجدت، وإلا لون قريب منه. */
@Composable
private fun bankColor(p: String, icon: androidx.compose.ui.graphics.ImageBitmap?): Color =
    remember(p, icon) { icon?.let { dominantColor(it) } ?: officialColor(p) }

private fun officialColor(p: String) = Color(
    when (p) {
        "BANKILY" -> 0xFFF2B705
        "MASRVI" -> 0xFFC62828
        "SEDAD" -> 0xFFA8862C
        "BIMBANK" -> 0xFFE35205
        "BCIPAY" -> 0xFF3B2A8C
        "CLICK" -> 0xFF1A6F86
        else -> 0xFF546E7A
    },
)

/** أكثر لون مشبَّع في الأيقونة (يُهمل الأبيض والرمادي والشفاف). */
private fun dominantColor(icon: androidx.compose.ui.graphics.ImageBitmap): Color? = runCatching {
    val bm = icon.asAndroidBitmap()
    val buckets = IntArray(24)
    val sums = Array(24) { FloatArray(3) }
    val hsv = FloatArray(3)
    val step = maxOf(1, bm.width / 24)
    var y = 0
    while (y < bm.height) {
        var x = 0
        while (x < bm.width) {
            val c = bm.getPixel(x, y)
            if (android.graphics.Color.alpha(c) > 200) {
                android.graphics.Color.colorToHSV(c, hsv)
                if (hsv[1] > 0.35f && hsv[2] > 0.3f) {
                    val b = (hsv[0] / 15f).toInt().coerceIn(0, 23)
                    buckets[b]++
                    sums[b][0] += android.graphics.Color.red(c).toFloat()
                    sums[b][1] += android.graphics.Color.green(c).toFloat()
                    sums[b][2] += android.graphics.Color.blue(c).toFloat()
                }
            }
            x += step
        }
        y += step
    }
    val best = buckets.indices.maxByOrNull { buckets[it] } ?: return@runCatching null
    if (buckets[best] < 4) return@runCatching null
    val n = buckets[best].toFloat()
    Color(sums[best][0] / n / 255f, sums[best][1] / n / 255f, sums[best][2] / n / 255f)
}.getOrNull()

/** أيقونة البنك الحقيقية واسمه بلونه، أو شارة ملوّنة إن لم يكن تطبيقه مثبتًا. */
@Composable
private fun BankMark(name: String, icon: androidx.compose.ui.graphics.ImageBitmap?, color: Color) {
    if (icon != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // الأيقونة وحدها تكفي (مع الشريط الملوّن): المكان للاسم كاملًا.
            Image(bitmap = icon, contentDescription = name, modifier = Modifier.height(26.dp).width(26.dp).clip(MaterialTheme.shapes.small))
        }
    } else {
        Badge(name, color)
    }
}

private val BANK_ORDER = listOf("BANKILY", "MASRVI", "SEDAD", "BIMBANK", "CLICK", "BCIPAY")

private val CLOSED = setOf(BankEntry.DONE, BankEntry.DIRECT, BankEntry.AUTO, BankEntry.MATCHED, BankEntry.OUT_DONE, BankEntry.OUT_SKIP, BankEntry.SWAP, BankEntry.OUT_SWAP)

/** لون شارة البنك: لونه الرسمي. */
private fun badgeColor(p: String) = officialColor(p)

/** 💱 العرض بالأوقية القديمة (MRO = MRU × 10) كما في ريمسوفت: السنتيم ÷ 10. */
private fun grouped(n: Long): String = n.toString().reversed().chunked(3).joinToString(" ").reversed()

private fun clock(ms: Long): String {
    val t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    return "\u2066" + t.hour.toString().padStart(2, '0') + ":" + t.minute.toString().padStart(2, '0') + "\u2069"
}
