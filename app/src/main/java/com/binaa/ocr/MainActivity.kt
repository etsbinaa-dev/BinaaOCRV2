package com.binaa.ocr

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.binaa.ocr.ui.home.HomeViewModel
import com.binaa.ocr.ui.theme.BinaaTheme

/** الشاشة الرئيسية: «للإدخال» و«الأرشيف» وإرشاد. لا يوجد فيها أي زر لبدء قراءة أو لإضافة عملية. */
class MainActivity : ComponentActivity() {

    val viewModel: HomeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // إذن الإشعارات (Android 13+) مرة واحدة: بدونه لا رقم على الأيقونة، والتطبيق يعمل كما هو.
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            registerForActivityResult(ActivityResultContracts.RequestPermission()) { viewModel.refresh() }
                .launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        handleLink(intent)
        handleGuardSave(intent)
        enableEdgeToEdge()
        setContent {
            BinaaTheme {
                val state by viewModel.state.collectAsStateWithLifecycle()
                com.binaa.ocr.ui.main.MainScreen(
                    state = state,
                    onEntered = viewModel::markEntered,
                    onRestore = viewModel::markPending,
                    onOpen = viewModel::open,
                    onCloseImage = viewModel::closeImage,
                    onDelete = viewModel::requestDelete,
                    onConfirmDelete = viewModel::confirmDelete,
                    onCancelDelete = viewModel::cancelDelete,
                    onCheckUpdate = viewModel::checkUpdateNow,
                    onRename = viewModel::renameReceipt,
                )
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleLink(intent)
        handleGuardSave(intent)
    }

    /** 🔗 binaaocr://link?t=<رمز>&u=<عنوان تطبيق بناء>: يربط «دفتر البنوك» بتطبيق بناء. */
    private fun handleLink(intent: android.content.Intent?) {
        val uri = intent?.data ?: return
        if (uri.scheme != "binaaocr" || uri.host != "link") return
        val ok = com.binaa.ocr.guard.BankSync.link(this, uri.getQueryParameter("t").orEmpty(), uri.getQueryParameter("u").orEmpty())
        android.widget.Toast.makeText(this, getString(if (ok) R.string.link_ok else R.string.link_bad), android.widget.Toast.LENGTH_LONG).show()
    }

    /** 💰 ضغطة على إشعار الحارس: يُحفظ الإيصال وحده (في «للإدخال») ويبقى الدفتر أمامك. مرة واحدة لكل إشعار. */
    private fun handleGuardSave(intent: android.content.Intent?) {
        if (intent?.action != com.binaa.ocr.guard.GuardScanner.ACTION_SAVE) return
        val uri = intent.data ?: return
        val date = runCatching { java.time.LocalDate.parse(intent.getStringExtra(com.binaa.ocr.guard.GuardScanner.EXTRA_DATE)) }.getOrNull() ?: return
        val time = intent.getStringExtra(com.binaa.ocr.guard.GuardScanner.EXTRA_TIME)?.let { runCatching { java.time.LocalTime.parse(it) }.getOrNull() }
        viewModel.saveFromGuard(
            uri = uri,
            cents = intent.getLongExtra(com.binaa.ocr.guard.GuardScanner.EXTRA_CENTS, 0L),
            date = date,
            time = time,
            provider = intent.getStringExtra(com.binaa.ocr.guard.GuardScanner.EXTRA_PROVIDER),
            direction = intent.getStringExtra(com.binaa.ocr.guard.GuardScanner.EXTRA_DIRECTION),
            name = intent.getStringExtra(com.binaa.ocr.guard.GuardScanner.EXTRA_NAME).orEmpty(),
        )
        intent.action = null // لا يُحفظ ثانية عند تدوير الشاشة
    }

    /** دفعة حُفظت من المشاركة أثناء غياب الشاشة: تظهر عند العودة. */
    override fun onResume() {
        super.onResume()
        runCatching { com.binaa.ocr.guard.WhatsAppNameListener.ensureConnected(applicationContext) } // 🔌 فتح التطبيق يعيد سماع الإشعارات
        viewModel.refresh()
    }
}
