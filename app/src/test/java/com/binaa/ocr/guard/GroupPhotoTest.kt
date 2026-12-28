package com.binaa.ocr.guard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** صور مجموعات واتساب يتجاهلها الحارس، إلا إن وصلت صورة فردية في الدقائق نفسها. */
class GroupPhotoTest {
    private val added = 1_000_000_000L

    @Test fun groupPhotoAlone_ignored() =
        assertTrue(WhatsAppNameListener.groupOnly(emptyList(), listOf(added - 20_000), added))

    @Test fun individualPhotoNearby_kept() =
        assertFalse(WhatsAppNameListener.groupOnly(listOf(added - 60_000), listOf(added - 20_000), added))

    @Test fun individualOnly_kept() =
        assertFalse(WhatsAppNameListener.groupOnly(listOf(added - 20_000), emptyList(), added))

    @Test fun oldGroupPhoto_notCounted() =
        assertFalse(WhatsAppNameListener.groupOnly(emptyList(), listOf(added - 10 * 60_000), added))
}
