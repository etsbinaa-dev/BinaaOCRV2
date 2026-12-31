package com.binaa.ocr.guard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountTransferTest {

    @Test fun ribReceiverIsAccountTransfer() {
        assertTrue(GuardScanner.toBankAccount(listOf("Receveur:", "00010000100000000000099", "Montant envoyé: 1000 MRU")))
    }

    @Test fun ribWithSpacesIsAccountTransfer() {
        assertTrue(GuardScanner.toBankAccount(listOf("00010 00010 00000000000 99")))
    }

    @Test fun phoneAndBankilyIdAreNot() {
        assertFalse(GuardScanner.toBankAccount(listOf("Bénéficiaire: Client Test, 20000000", "ID: 1326010100000000001", "31-12-26 11:20:21", "30 000,00 MRU")))
    }
}
