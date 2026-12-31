package com.binaa.ocr.guard

import org.junit.Assert.assertEquals
import org.junit.Test

class SedadParseTest {

    @Test fun sedadRechargeFromBankIsIncoming() {
        val e = BankLedger.parse("mr.digi.sedad", "RECHARGE", "تم تعبئة رصيدكم بمبلغ 2500.0 أوقية جديدة من الحساب البنكي رقم 1234567 (BMI)", 1_766_000_000_000)
        assertEquals(BankEntry.OPEN, e?.state)
        assertEquals("SEDAD", e?.provider)
        assertEquals(250_000L, e?.cents)
        assertEquals("تعبئة من BMI", e?.name)
    }

    @Test fun sedadEnvoiIsOutgoingWithPayeeAndPhone() {
        val e = BankLedger.parse("mr.digi.sedad", "ENVOI", "أرسلتم مبلغ 400.0 أوقية جديدة لصالح عميل تجريبي ( 20000000 )", 1_766_000_000_000)
        assertEquals(BankEntry.OUT, e?.state)
        assertEquals(40_000L, e?.cents)
        assertEquals("عميل تجريبي", e?.name)
        assertEquals("20000000", e?.phone)
    }

    @Test fun bmciSmsSentIsMasrviOutgoing() {
        assertEquals("MASRVI", BankLedger.smsProvider("BMCI"))
        val e = BankLedger.parse("com.google.android.apps.messaging", "BMCI", "Vous avez envoyé 2 500 MRU à depuis votre compte Masrvi.", 1_766_000_000_000, BankLedger.smsProvider("BMCI"))
        assertEquals(BankEntry.OUT, e?.state)
        assertEquals("MASRVI", e?.provider)
        assertEquals(250_000L, e?.cents)
    }

    @Test fun sedadPaiementIsOutgoingWithMerchant() {
        val e = BankLedger.parse("mr.digi.sedad", "PAIEMENT", "Vous avez payé 1850.0 MRU à BOUTIQUE TEST", 1_766_000_000_000)
        assertEquals(BankEntry.OUT, e?.state)
        assertEquals("SEDAD", e?.provider)
        assertEquals(185_000L, e?.cents)
        assertEquals("BOUTIQUE TEST", e?.name)
    }

    @Test fun sedadPaiementArabicIsOutgoingWithMerchant() {
        val e = BankLedger.parse("mr.digi.sedad", "PAIEMENT", "دفعتم مبلغ 173.0 أوقية جديدة لصالح Pharmacie Test", 1_766_000_000_000)
        assertEquals(BankEntry.OUT, e?.state)
        assertEquals(17_300L, e?.cents)
        assertEquals("Pharmacie Test", e?.name)
    }

    @Test fun sedadRecuIsIncomingWithSenderAndPhone() {
        val e = BankLedger.parse("mr.digi.sedad", "ENVOI", "Vous avez reçu 164900.0 MRU de Client Test ( 20000000 )", 1_766_000_000_000)
        assertEquals(BankEntry.OPEN, e?.state)
        assertEquals("SEDAD", e?.provider)
        assertEquals(16_490_000L, e?.cents)
        assertEquals("Client Test", e?.name)
        assertEquals("20000000", e?.phone)
    }

    @Test fun bmciSmsWithNarrowSpaceThousands() {
        val e = BankLedger.parse("com.samsung.android.messaging", "BMCI", "Vous avez envoyé 450\u202F000 MRU à  depuis votre compte Masrvi.", 1_766_000_000_000, BankLedger.smsProvider("BMCI"))
        assertEquals(BankEntry.OUT, e?.state)
        assertEquals(45_000_000L, e?.cents)
    }

    @Test fun bciPaySmsIsOutgoingWithPayee() {
        assertEquals("BCIPAY", BankLedger.smsProvider("BCI PAY"))
        val e = BankLedger.parse("com.samsung.android.messaging", "BCI PAY", "أرسلتم مبلغ 1900.0 أوقية جديدة لصالح عميل تجريبي ( 20000000 )", 1_766_000_000_000, BankLedger.smsProvider("BCI PAY"))
        assertEquals(BankEntry.OUT, e?.state)
        assertEquals("BCIPAY", e?.provider)
        assertEquals(190_000L, e?.cents)
        assertEquals("عميل تجريبي", e?.name)
    }
}
