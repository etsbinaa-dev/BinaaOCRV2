package com.binaa.ocr.guard

import org.junit.Assert.assertEquals
import org.junit.Test

class BankUnparsedLogTest {

    private val day = 86_400_000L

    @Test fun keepsNewestThirtyWithinSevenDays() {
        val now = 40 * day
        val list = (0 until 40).map { UnparsedNotice(now - it * 3_600_000L, "com.a2a.bea_wallet", null, "n$it") } +
            UnparsedNotice(now - 8 * day, "com.a2a.bea_wallet", null, "old")
        val kept = BankUnparsedLog.keep(list, now)
        assertEquals(30, kept.size)
        assertEquals("n0", kept.first().text)
        assertEquals(false, kept.any { it.text == "old" })
    }

    @Test fun copyTextHasAppTitleAndText() {
        val text = BankUnparsedLog.asText(listOf(UnparsedNotice(0, "com.a2a.bea_wallet", "Bankily", "Transfert reçu 5000 MRU")))
        assertEquals("com.a2a.bea_wallet @1970-01-01T00:00:00Z\nBankily\nTransfert reçu 5000 MRU", text)
    }
}
