package com.binaa.ocr.guard

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.border
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.binaa.ocr.R
import com.binaa.ocr.ui.theme.Binaa

/** بطاقة «الحارس» في الشاشة الرئيسية: تشغيله (إذن الصور) وحالته. */
@Composable
fun GuardCard() {
    val context = LocalContext.current
    val colors = Binaa.colors
    var on by remember { mutableStateOf(Guard.permitted(context)) }
    var asked by rememberSaveable { mutableStateOf(false) }
    var stats by remember { mutableStateOf(GuardScanner.lastStats(context)) }
    var scanning by remember { mutableStateOf(false) }
    var names by remember { mutableStateOf(WhatsAppNameListener.enabled(context)) }
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(Unit) {
        on = Guard.permitted(context)
        stats = GuardScanner.lastStats(context)
        names = WhatsAppNameListener.enabled(context)
        if (on) Guard.start(context)
        onPauseOrDispose { }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        asked = true
        on = granted && Guard.permitted(context)
        if (on) Guard.start(context)
    }
    Column(
        Modifier
            .fillMaxWidth()
            .background(colors.card, MaterialTheme.shapes.large)
            .border(1.dp, colors.divider, MaterialTheme.shapes.large)
            .padding(12.dp)
            .testTag("guard-card"),
    ) {
        when {
            Build.VERSION.SDK_INT < 33 ->
                Text(stringResource(R.string.guard_unsupported), style = MaterialTheme.typography.bodyMedium, color = colors.textMuted)
            on -> {
                Text(stringResource(R.string.guard_on_title), style = MaterialTheme.typography.titleMedium, color = colors.text)
                Text(stringResource(R.string.guard_on_body), style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
                Spacer(Modifier.height(6.dp))
                if (!names) {
                    // أسماء المرسلين من إشعارات WhatsApp (اختياري).
                    Text(stringResource(R.string.guard_names_off), style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
                    OutlinedButton(onClick = {
                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }, modifier = Modifier.testTag("guard-names")) { Text(stringResource(R.string.guard_names_enable)) }
                } else {
                    Text(stringResource(R.string.guard_names_on), style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
                }
                Spacer(Modifier.height(6.dp))
                // تشخيص: آخر فحص (تلقائي أو يدوي) بالأعداد فقط.
                Text(
                    stats?.let {
                        stringResource(R.string.guard_last_scan, timeOf(it.at), it.images, it.matched, it.receipts) +
                            (it.otherFolder?.let { f -> "\n" + stringResource(R.string.guard_other_folder, f) } ?: "")
                    } ?: stringResource(R.string.guard_no_scan_yet),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textMuted,
                    modifier = Modifier.testTag("guard-stats"),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    enabled = !scanning,
                    onClick = {
                        scanning = true
                        scope.launch {
                            stats = withContext(Dispatchers.IO) { runCatching { GuardScanner(context).scan() }.getOrNull() } ?: GuardScanner.lastStats(context)
                            scanning = false
                        }
                    },
                    modifier = Modifier.testTag("guard-scan-now"),
                ) { Text(stringResource(if (scanning) R.string.guard_scanning else R.string.guard_scan_now)) }
            }
            else -> {
                Text(stringResource(R.string.guard_off_title), style = MaterialTheme.typography.titleMedium, color = colors.text)
                Text(stringResource(R.string.guard_off_body), style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
                Spacer(Modifier.height(8.dp))
                if (!asked) {
                    Button(onClick = { launcher.launch(Manifest.permission.READ_MEDIA_IMAGES) }, modifier = Modifier.testTag("guard-start")) {
                        Text(stringResource(R.string.guard_start))
                    }
                } else {
                    // رُفض الإذن أو اختير «صور محددة»: الحارس يحتاج «السماح بالكل» من إعدادات التطبيق.
                    Text(stringResource(R.string.guard_need_all), style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
                    Spacer(Modifier.height(6.dp))
                    Button(onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }) { Text(stringResource(R.string.guard_open_settings)) }
                }
            }
        }
    }
}

private fun timeOf(ms: Long): String {
    val t = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault())
    return "\u2066" + t.hour.toString().padStart(2, '0') + ":" + t.minute.toString().padStart(2, '0') + "\u2069"
}
