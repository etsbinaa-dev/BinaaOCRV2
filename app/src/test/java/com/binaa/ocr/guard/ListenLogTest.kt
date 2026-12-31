package com.binaa.ocr.guard

import org.junit.Assert.assertEquals
import org.junit.Test

class ListenLogTest {

    @Test fun keepsNewestThirty() {
        val list = (1..40).map { Heard(it.toLong(), "pkg", "t$it", ListenLog.ADDED) }
        val kept = ListenLog.keep(list)
        assertEquals(30, kept.size)
        assertEquals(40L, kept.first().at)
        assertEquals(11L, kept.last().at)
    }

    @Test fun asTextHasOneLinePerNotice() {
        val text = ListenLog.asText(listOf(Heard(0, "app.test", "المبلغ : 100", ListenLog.DUPLICATE), Heard(1, "app.test", "x", ListenLog.ADDED)))
        assertEquals(2, text.lines().size)
        assertEquals("1970-01-01T00:00:00Z | app.test | DUPLICATE | المبلغ : 100", text.lines()[0])
    }
}
