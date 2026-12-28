package com.binaa.ocr.guard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotAReceiptTest {

    @Test fun notificationShadeIsNotAReceipt() {
        assertTrue(NotAReceipt.matches(listOf("Sedad", "ENVOI", "أرسلتم مبلغ 400.0 أوقية", "Téléchargement terminé • 48,31 Mo", "Effacer")))
    }

    @Test fun binaaScreensAreNotReceipts() {
        assertTrue(NotAReceipt.matches(listOf("📒 دفتر البنوك", "20 000 MRU", "✓ أدخلته")))
        assertTrue(NotAReceipt.matches(listOf("200 000 MRO", "✓ قيدتها")))
    }

    @Test fun realReceiptPasses() {
        assertFalse(NotAReceipt.matches(listOf("Bankily", "Transfert effectué", "Montant : 20000 MRU", "Bénéficiaire : Test Client")))
    }
}
