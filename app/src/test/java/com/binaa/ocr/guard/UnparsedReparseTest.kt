package com.binaa.ocr.guard

import org.junit.Assert.assertEquals
import org.junit.Test

/** «أعد قراءتها»: ما صار مفهومًا يخرج من السجل إلى الدفتر بوقته الأصلي، والباقي يبقى. */
class UnparsedReparseTest {

    @Test fun understoodNow_goesToLedger_restStays() {
        val recu = UnparsedNotice(1_766_000_000_000, "mr.digi.sedad", "ENVOI", "Vous avez reçu 12800.0 MRU de Client Test ( 20000000 )")
        val unknown = UnparsedNotice(1_766_000_100_000, "com.example.newbank", "Info", "Solde 500 MRU")
        val (parsed, remaining) = BankUnparsedLog.split(listOf(recu, unknown), BankUnparsedLog::parseNotice)
        assertEquals(1, parsed.size)
        val e = parsed.single().second
        assertEquals(BankEntry.OPEN, e.state)
        assertEquals(1_280_000L, e.cents)
        assertEquals(recu.at, e.at)
        assertEquals("Client Test", e.name)
        assertEquals(listOf(unknown), remaining)
    }
}
