package com.binaa.ocr.guard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BankLedgerDirectMatchTest {

    private val min = 60_000L
    private fun e(id: String, at: Long, cents: Long = 620_000, provider: String = "BANKILY", state: String = BankEntry.OPEN) =
        BankEntry(id, at, provider, cents, null, null, null, state)

    @Test fun nearestOpenLineWithinOneHour() {
        val list = listOf(e("far", 0), e("near", 50 * min))
        assertEquals("near", BankLedger.directMatch(list, "BANKILY", 620_000, 60 * min)?.id)
    }

    @Test fun noMatchOverOneHourOrOtherBankOrAmountOrClosedOrReopened() {
        assertNull(BankLedger.directMatch(listOf(e("a", 0)), "BANKILY", 620_000, 61 * min))
        assertNull(BankLedger.directMatch(listOf(e("a", 0, provider = "MASRVI")), "BANKILY", 620_000, 0))
        assertNull(BankLedger.directMatch(listOf(e("a", 0, cents = 620_100)), "BANKILY", 620_000, 0))
        assertNull(BankLedger.directMatch(listOf(e("a", 0, state = BankEntry.DONE)), "BANKILY", 620_000, 0))
        assertNull(BankLedger.directMatch(listOf(e("a", 0)), "BANKILY", 620_000, 0, seen = setOf("a")))
    }
}
