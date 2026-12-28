package com.binaa.ocr.guard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** الاسم المكتوب يُتذكّر لكل حساب (البنك + الرقم)، لا لكل اسم. */
class NameAliasTest {
    private fun entry(name: String?, phone: String?) = BankEntry("SEDAD|100|$phone", 1L, "SEDAD", 100L, name, phone, null)

    @Test fun keyIsBankAndNumber_noNumberNoKey() {
        assertEquals("SEDAD|20000000", BankLedger.aliasKey("SEDAD", "20000000"))
        assertNull(BankLedger.aliasKey("SEDAD", null))
        assertNull(BankLedger.aliasKey("SEDAD", " "))
    }

    @Test fun storedAliasReplacesTheNotificationName() {
        assertEquals("Client Alias", BankLedger.withAlias(entry("Client Test", "20000000"), "Client Alias\nClient Test").name)
    }

    @Test fun noAlias_keepsTheName() {
        assertEquals("Client Test", BankLedger.withAlias(entry("Client Test", "20000000"), null).name)
    }

    @Test fun sameNameOtherNumber_differentKey() {
        val a = BankLedger.aliasKey("SEDAD", "20000000")
        val b = BankLedger.aliasKey("SEDAD", "30000000")
        assert(a != b)
        assert(BankLedger.aliasKey("BANKILY", "20000000") != a)
    }
}
