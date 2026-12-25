package com.binaa.ocr.guard

import org.junit.Assert.assertEquals
import org.junit.Test

class BankLedgerPackagesTest {

    @Test fun newBankilyAppIsBankily() {
        assertEquals("BANKILY", BankLedger.providerOf("com.a2a.bea_wallet"))
        assertEquals("BANKILY", BankLedger.providerOf("mr.bpm.digitalbanking.consumer"))
    }

    @Test fun newBankilyAppNotificationEntersLedger() {
        val e = BankLedger.parse("com.a2a.bea_wallet", "Bankily", "Expéditeur : Test Client, 20000000. Montant : 12000 MRU", 1_766_665_140_000)
        assertEquals("BANKILY", e?.provider)
        assertEquals(1_200_000L, e?.cents)
        assertEquals("Test Client", e?.name)
        assertEquals("20000000", e?.phone)
    }

    @Test fun newBankilyAppCashDepositEntersLedger() {
        val e = BankLedger.parse("com.a2a.bea_wallet", "Bankily", "إيداع نقود: تم إيداع مبلغ 5000 MRU يضاف إلى حسابك. معرف المعاملة: 123456", 1_766_665_140_000)
        assertEquals("BANKILY", e?.provider)
        assertEquals(500_000L, e?.cents)
        assertEquals("123456", e?.ref)
        assertEquals(BankEntry.OPEN, e?.state)
    }
}
