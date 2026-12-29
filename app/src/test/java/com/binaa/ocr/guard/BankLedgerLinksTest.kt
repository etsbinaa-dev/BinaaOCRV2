package com.binaa.ocr.guard

import com.binaa.ocr.core.archive.PaymentRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

class BankLedgerLinksTest {

    private val zone = ZoneId.of("Africa/Nouakchott")
    private fun at(d: String) = LocalDateTime.parse(d).atZone(zone).toInstant().toEpochMilli()

    private fun entry(id: String, cents: Long, d: String, provider: String = "BANKILY", state: String = BankEntry.OPEN) =
        BankEntry(id, at(d), provider, cents, "Ahmed Taleb", null, null, state)

    private fun receipt(cents: Long, date: String, provider: String? = "BANKILY", direction: String? = "INCOMING", saved: Long = 0): PaymentRecord {
        val id = UUID.randomUUID().toString()
        return PaymentRecord(id, saved, "Ahmed Taleb", cents, date, null, provider, direction, "$id.jpg")
    }

    @Test fun sameAmountDayAndBankLinks() {
        val r = receipt(1_950_000, "2026-12-24")
        assertEquals(mapOf("e1" to r), BankLedger.links(listOf(entry("e1", 1_950_000, "2026-12-24T10:15")), listOf(r), zone))
    }

    @Test fun unknownBankOnReceiptStillLinks() {
        val r = receipt(1_950_000, "2026-12-24", provider = null, direction = null)
        assertEquals(r, BankLedger.links(listOf(entry("e1", 1_950_000, "2026-12-24T10:15")), listOf(r), zone)["e1"])
    }

    @Test fun differentAmountDayBankOrOutgoingDoNotLink() {
        val e = listOf(entry("e1", 1_950_000, "2026-12-24T10:15"))
        assertTrue(BankLedger.links(e, listOf(receipt(1_950_100, "2026-12-24")), zone).isEmpty())
        assertTrue(BankLedger.links(e, listOf(receipt(1_950_000, "2026-12-23")), zone).isEmpty())
        assertTrue(BankLedger.links(e, listOf(receipt(1_950_000, "2026-12-24", provider = "SEDAD")), zone).isEmpty())
        assertTrue(BankLedger.links(e, listOf(receipt(1_950_000, "2026-12-24", direction = "OUTGOING")), zone).isEmpty())
        assertTrue(BankLedger.links(listOf(entry("o", 1_950_000, "2026-12-24T10:15", state = BankEntry.OUT)), listOf(receipt(1_950_000, "2026-12-24")), zone).isEmpty())
    }

    @Test fun outgoingScreenshotLinksToOutgoingLine() {
        val r = receipt(2_000_000, "2026-12-24", direction = "OUTGOING")
        val o = entry("o", 2_000_000, "2026-12-24T18:36", state = BankEntry.OUT)
        assertEquals(r, BankLedger.links(listOf(o), listOf(r), zone)["o"])
    }

    @Test fun oneReceiptPerLineOldestFirst() {
        val r1 = receipt(500_000, "2026-12-24", saved = 1)
        val r2 = receipt(500_000, "2026-12-24", saved = 2)
        val links = BankLedger.links(
            listOf(entry("late", 500_000, "2026-12-24T15:00"), entry("early", 500_000, "2026-12-24T09:00"), entry("third", 500_000, "2026-12-24T18:00")),
            listOf(r2, r1),
            zone,
        )
        assertEquals(mapOf("early" to r1, "late" to r2), links)
    }
}
