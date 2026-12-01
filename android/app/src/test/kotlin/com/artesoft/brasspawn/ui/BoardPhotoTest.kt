package com.artesoft.brasspawn.ui

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class BoardPhotoTest {
    @Test fun findsFourCornersOnAnOffCentreBoardInPerspective() {
        val width = 196
        val height = 170
        // The near edge is longer and starts farther left than the far edge.
        val photo = IntArray(width * height) { index ->
            val x = index % width
            val y = index / width
            val rank = (y - 20) / 116f
            val left = 40 - 22 * rank
            val file = (x - left) / (103 + 40 * rank)
            if (rank !in 0f..<1f || file !in 0f..<1f) 93
            else if (((file * 8).toInt() + (rank * 8).toInt()) % 2 == 0) 205 else 55
        }
        val found = requireNotNull(boardPhotoCorners(photo, width, height))
        val expected = listOf(Offset(40f, 20f), Offset(143f, 20f), Offset(161f, 136f), Offset(18f, 136f))
        for (i in expected.indices) {
            assertTrue(abs(found[i].x * width - expected[i].x) < 5f)
            assertTrue(abs(found[i].y * height - expected[i].y) < 5f)
        }
    }

    @Test fun acceptsAnOuterOutlineAndRejectsAnEmptyPhotoOrItsVeryEdge() {
        assertNull(boardPhotoCorners(IntArray(10000), 100, 100))
        val frame = IntArray(10000) { if (it % 100 in 10..85 && it / 100 in 8..89) 200 else 20 }
        assertNotNull(boardPhotoCorners(frame, 100, 100))
        val fullFrame = IntArray(10000) { if (it % 100 in 1..98 && it / 100 in 1..98) 200 else 20 }
        assertNull(boardPhotoCorners(fullFrame, 100, 100))
    }

    @Test fun distinguishesTheTwoCameraQuotasAndServiceOutages() {
        assertEquals(ScanFailure.DAILY, ScanFailure.fromResponse(429, "daily_limit_reached", true))
        assertEquals(ScanFailure.FREE, ScanFailure.fromResponse(429, null, false))
        assertEquals(ScanFailure.BUSY, ScanFailure.fromResponse(429, "service_busy", null))
        assertEquals(ScanFailure.PURCHASE, ScanFailure.fromResponse(403, "purchase_required", null))
        assertEquals(ScanFailure.VERIFY, ScanFailure.fromResponse(503, "purchase_verification_unavailable", null))
        assertEquals(ScanFailure.UNAVAILABLE, ScanFailure.fromResponse(503, "quota_unavailable", null))
        assertEquals(ScanFailure.TOO_LARGE, ScanFailure.fromResponse(413, "payload_too_large", null))
        assertEquals(ScanFailure.IMAGE, ScanFailure.fromResponse(400, "invalid_image", null))
        assertEquals(ScanFailure.RECOGNITION, ScanFailure.fromResponse(502, "vision_failed", null))
    }
}
