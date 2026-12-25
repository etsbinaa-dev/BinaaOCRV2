package com.binaa.ocr.guard

import com.binaa.ocr.core.archive.PaymentRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

class BankLedgerAutoTest {

    private val zone = ZoneId.of("Africa/Nouakchott")
    private fun at(d: String) = LocalDateTime.parse(d).atZone(zone).toInstant().toEpochMilli()

    private fun entry(d: String, state: String = BankEntry.OPEN) = BankEntry("e", at(d), "BANKILY", 620_000, null, null, null, state)

    private fun receipt(date: String, time: String?, saved: Long = 0): PaymentRecord {
        val id = UUID.randomUUID().toString()
        return PaymentRecord(id, saved, "Test Client", 620_000, date, time, "BANKILY", "INCOMING", "$id.jpg")
    }

    @Test fun receiptWithinOneHourIsDirectSale() {
        val r = receipt("2026-12-25", "13:20")
        assertEquals(mapOf("e" to r), BankLedger.autoMatches(listOf(entry("2026-12-25T12:39")), listOf(r), zone))
    }

    @Test fun receiptMoreThanOneHourApartStaysOpen() {
        assertTrue(BankLedger.autoMatches(listOf(entry("2026-12-25T12:39")), listOf(receipt("2026-12-25", "14:00")), zone).isEmpty())
    }

    @Test fun receiptWithoutTimeUsesSaveTime() {
        val r = receipt("2026-12-25", null, saved = at("2026-12-25T12:50"))
        assertEquals(r, BankLedger.autoMatches(listOf(entry("2026-12-25T12:39")), listOf(r), zone)["e"])
    }

    @Test fun onlyOpenLinesAutoClose() {
        assertTrue(BankLedger.autoMatches(listOf(entry("2026-12-25T12:39", BankEntry.DONE)), listOf(receipt("2026-12-25", "12:40")), zone).isEmpty())
    }
}
