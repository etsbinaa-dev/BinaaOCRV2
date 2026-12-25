package com.binaa.ocr.guard

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class GuardNotifiedParseTest {

    private val zone = ZoneId.of("Africa/Nouakchott")

    @Test fun readsBankAmountAndReceiptTime() {
        val at = LocalDateTime.parse("2026-12-25T12:13").atZone(zone).toInstant().toEpochMilli()
        assertEquals(listOf(Triple("BANKILY", 1_200_000L, at)), GuardScanner.parseNotified(setOf("BANKILY|1200000|2026-12-25|12:13@1766665000"), zone))
    }

    @Test fun withoutTimeUsesNotificationTime() {
        assertEquals(listOf(Triple("MASRVI", 760_000L, 1_766_665_000_000L)), GuardScanner.parseNotified(setOf("MASRVI|760000|2026-12-25|@1766665000"), zone))
    }

    @Test fun withoutBankIsIgnored() {
        assertEquals(emptyList<Triple<String, Long, Long>>(), GuardScanner.parseNotified(setOf("|760000|2026-12-25|11:14@1766665000"), zone))
    }
}
