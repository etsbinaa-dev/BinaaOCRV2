package com.binaa.ocr.guard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CustomerHabitTest {

    @Test fun sameNameDifferentSpacingAndCase() {
        assertEquals(BankLedger.habitKey("Test  Client "), BankLedger.habitKey("test client"))
    }

    @Test fun suggestsAfterThreeAndMoreThanTheOther() {
        assertEquals(BankEntry.DIRECT, BankLedger.suggestion(done = 1, direct = 3))
        assertEquals(BankEntry.DONE, BankLedger.suggestion(done = 4, direct = 2))
        assertNull(BankLedger.suggestion(done = 0, direct = 2))
        assertNull(BankLedger.suggestion(done = 3, direct = 3))
    }
}
