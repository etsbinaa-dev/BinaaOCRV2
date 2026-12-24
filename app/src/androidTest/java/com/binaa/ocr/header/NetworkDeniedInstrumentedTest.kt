package com.binaa.ocr.header

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * منذ 24/12 (قرار المالك) يطلب التطبيق INTERNET لإرسال «دفتر البنوك» فقط إلى تطبيق بناء.
 * محرّكا قراءة الاسم يبقيان على الهاتف كليًا، ولا صلاحية لمعرفة حالة الشبكة.
 */
@RunWith(AndroidJUnit4::class)
class NetworkDeniedInstrumentedTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun onlyInternet_noNetworkState() {
        assertEquals(PackageManager.PERMISSION_DENIED, context.checkSelfPermission(Manifest.permission.ACCESS_NETWORK_STATE))
        val requested = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().toList()
        assertTrue(requested.toString(), Manifest.permission.INTERNET in requested)
        assertFalse(requested.toString(), Manifest.permission.ACCESS_NETWORK_STATE in requested)
    }

    @Test
    fun headerEngine_worksFullyOffline() {
        HeaderEngine(context).use { engine ->
            val bitmap = SyntheticHeader.viewer("Karim Saleh")
            val r = try { engine.read(bitmap) } finally { bitmap.recycle() }
            assertEquals(null, r.failure)
            assertEquals(2, r.evidence.size)
        }
    }
}
