package com.binaa.ocr.guard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FindMatchTest {

    private val min = 60_000L
    private fun e(id: String, at: Long, state: String = BankEntry.OPEN) = BankEntry(id, at, "BANKILY", 424_500, null, null, null, state)

    @Test fun matchesOpenIncomingOrOutgoingWithinAnHour() {
        assertEquals("out", BankLedger.findMatch(listOf(e("out", 0, BankEntry.OUT)), "BANKILY", 424_500, 1 * min)?.id)
        assertEquals("in", BankLedger.findMatch(listOf(e("in", 0)), "BANKILY", 424_500, 50 * min)?.id)
    }

    @Test fun closedOrLateDoesNotMatch() {
        assertNull(BankLedger.findMatch(listOf(e("x", 0, BankEntry.DONE)), "BANKILY", 424_500, 0))
        assertNull(BankLedger.findMatch(listOf(e("x", 0)), "BANKILY", 424_500, 61 * min))
    }
}
