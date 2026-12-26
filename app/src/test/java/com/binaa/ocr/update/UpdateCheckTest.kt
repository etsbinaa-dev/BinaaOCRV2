package com.binaa.ocr.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateCheckTest {

    @Test fun currentShaFromVersionName() {
        assertEquals("0a931b0", UpdateCheck.currentSha("2.0.0-alpha1+0a931b0"))
        assertEquals("0a931b0", UpdateCheck.currentSha("2.0.0-alpha1+0a931b0-debug"))
        assertNull(UpdateCheck.currentSha("2.0.0-alpha1+local"))
    }

    @Test fun picksHighestBuildWithApk() {
        val latest = UpdateCheck.pickLatest(
            listOf(
                Triple("v2-build-99", "binaa-ocr-v2-372358c.apk", "u99"),
                Triple("v2-build-150", "binaa-ocr-v2-20fbf86.apk", "u150"),
                Triple("v2-build-127", "binaa-ocr-v2-96a43a8.apk", "u127"),
                Triple("other", "notes.txt", "x"),
            ),
        )
        assertEquals(Release(150, "20fbf86", "u150"), latest)
    }
}
