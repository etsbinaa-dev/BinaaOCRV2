package com.binaa.ocr.guard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId

class SwapPartnerTest {

    private val utc = ZoneId.of("UTC")
    private val h = 3_600_000L
    private val day = 1_767_139_200_000L // 2025-12-31T00:00Z

    private fun e(id: String, provider: String, cents: Long, at: Long, state: String) =
        BankEntry(id, at, provider, cents, "Client Test", null, null, state)

    @Test fun incomingFindsOutgoingSameAmountOtherBankSameDay() {
        val inE = e("in", "CLICK", 50_000_000, day + 13 * h, BankEntry.OPEN)
        val outE = e("out", "BANKILY", 50_000_000, day + 15 * h, BankEntry.OUT)
        val list = listOf(inE, outE)
        assertEquals("out", BankLedger.swapPartner(list, inE, utc)?.id)
        assertEquals("in", BankLedger.swapPartner(list, outE, utc)?.id)
    }

    @Test fun nearestWins() {
        val inE = e("in", "CLICK", 1_000_000, day + 10 * h, BankEntry.OPEN)
        val far = e("far", "BANKILY", 1_000_000, day + 20 * h, BankEntry.OUT)
        val near = e("near", "SEDAD", 1_000_000, day + 10 * h + 600_000, BankEntry.OUT)
        assertEquals("near", BankLedger.swapPartner(listOf(inE, far, near), inE, utc)?.id)
    }

    @Test fun noPartnerForOtherDayAmountSameBankOrClosed() {
        val inE = e("in", "CLICK", 1_000_000, day + 10 * h, BankEntry.OPEN)
        assertNull(BankLedger.swapPartner(listOf(inE, e("a", "BANKILY", 1_000_000, day + 34 * h, BankEntry.OUT)), inE, utc))
        assertNull(BankLedger.swapPartner(listOf(inE, e("b", "BANKILY", 1_000_100, day + 11 * h, BankEntry.OUT)), inE, utc))
        assertNull(BankLedger.swapPartner(listOf(inE, e("c", "CLICK", 1_000_000, day + 11 * h, BankEntry.OUT)), inE, utc))
        assertNull(BankLedger.swapPartner(listOf(inE, e("d", "BANKILY", 1_000_000, day + 11 * h, BankEntry.OUT_DONE)), inE, utc))
    }
}
