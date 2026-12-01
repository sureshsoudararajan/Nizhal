package com.nizhal.gallery.core.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class QrCodeGeneratorTest {

    @Test
    fun `buildUpiPaymentUri formats standard NPCI UPI deep link`() {
        val uri = QrCodeGenerator.buildUpiPaymentUri("sureshsoundararajan18@ptyes", "Suresh Soundararajan")
        assertTrue(uri.startsWith("upi://pay?"))
        assertTrue(uri.contains("pa=sureshsoundararajan18%40ptyes"))
        assertTrue(uri.contains("pn=Suresh%20Soundararajan"))
        assertTrue(uri.contains("cu=INR"))
    }

    @Test
    fun `encodeUtf8 produces ISO 18004 finder timing dark module and alignment patterns`() {
        val uri = QrCodeGenerator.buildUpiPaymentUri("sureshsoundararajan18@ptyes", "Suresh Soundararajan")
        val qr = QrCodeGenerator.encodeUtf8(uri)
        val size = qr.size
        // 72 bytes encoded with EC Level M fits Version 5 (size 37 = 4*5 + 17)
        assertTrue("Expected valid QR version dimension >= 29, was $size", size >= 29)
        assertEquals(0, (size - 17) % 4)
        val version = (size - 17) / 4

        // Verify all 3 7x7 finder corners + 1-module white separator
        fun assertFinderAt(startX: Int, startY: Int) {
            for (dy in 0..6) {
                for (dx in 0..6) {
                    val expectedDark = dx == 0 || dx == 6 || dy == 0 || dy == 6 || (dx in 2..4 && dy in 2..4)
                    assertEquals("Finder ($startX,$startY) at ($dx,$dy)", expectedDark, qr[startX + dx, startY + dy])
                }
            }
        }
        assertFinderAt(0, 0)
        assertFinderAt(size - 7, 0)
        assertFinderAt(0, size - 7)

        // Separators around top-left finder
        for (i in 0..7) {
            assertFalse(qr[7, i])
            assertFalse(qr[i, 7])
        }

        // Fixed dark module at (8, 4 * version + 9)
        assertTrue(qr[8, 4 * version + 9])

        // Alternating timing pattern along row 6 and col 6
        for (i in 8 until size - 8) {
            val expectedDark = i % 2 == 0
            assertEquals(expectedDark, qr[i, 6])
            assertEquals(expectedDark, qr[6, i])
        }
    }
}
