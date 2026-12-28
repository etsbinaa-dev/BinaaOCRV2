package com.binaa.ocr.guard

import org.junit.Assert.assertEquals
import org.junit.Test

class NamesAroundTest {
    private val at = 1_000_000_000L

    @Test fun nearestFirst_eachNameOnce_outsideWindowDropped() {
        val entries = listOf(
            "${at - 120_000}|Client A",
            "${at - 1_800_000}|Client B",
            "${at - 600_000}|Client A",
            "${at - 2 * 3_600_000}|Client C",
            "${at + 60_000}|Client D",
        )
        val names = WhatsAppNameListener.nearest(entries, at).map { it.first }
        assertEquals(listOf("Client D", "Client A", "Client B"), names)
    }
}
