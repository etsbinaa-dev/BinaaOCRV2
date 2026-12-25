package com.binaa.ocr.guard

import org.junit.Assert.assertEquals
import org.junit.Test

class BankLedgerSettleTest {

    private fun e(id: String, provider: String, at: Long, state: String = BankEntry.OPEN) =
        BankEntry(id, at, provider, 100_000, null, null, null, state)

    @Test fun settlingOneBankClearsAllItsLinesUpToNowAndKeepsOtherBanks() {
        val list = listOf(
            e("b-open", "BANKILY", 1_000),
            e("b-done", "BANKILY", 2_000, BankEntry.DONE),
            e("b-out", "BANKILY", 3_000, BankEntry.OUT),
            e("b-later", "BANKILY", 9_000),
            e("m-open", "MASRVI", 1_500),
        )
        val left = BankLedger.afterSettle(list, "BANKILY", now = 5_000).map { it.id }
        assertEquals(listOf("b-later", "m-open"), left)
    }
}
