package com.binaa.ocr.guard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotBankTest {

    @Test fun emailAppsAreNotBanks() {
        assertTrue(WhatsAppNameListener.notBank("com.samsung.android.email.provider"))
        assertTrue(WhatsAppNameListener.notBank("com.google.android.gm"))
        assertTrue(WhatsAppNameListener.notBank("com.microsoft.office.outlook"))
    }

    @Test fun bankAppsAreNotIgnored() {
        assertFalse(WhatsAppNameListener.notBank("mr.bpm.digitalbanking.consumer"))
        assertFalse(WhatsAppNameListener.notBank("com.tagpay.mwallet.bnm.click"))
        assertFalse(WhatsAppNameListener.notBank("mr.digi.sedad"))
    }
}
