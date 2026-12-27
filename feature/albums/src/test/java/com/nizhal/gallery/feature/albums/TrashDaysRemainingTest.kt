package com.nizhal.gallery.feature.albums

import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Test

class TrashDaysRemainingTest {

    @Test
    fun computeTrashDaysRemainingHandlesFreshNearExpiryExpiredAndClockSkew() {
        val nowMs = 2_000_000_000_000L
        assertEquals(30, computeTrashDaysRemaining(deletedAtMs = nowMs, nowMs = nowMs))
        assertEquals(30, computeTrashDaysRemaining(deletedAtMs = nowMs + TimeUnit.HOURS.toMillis(5), nowMs = nowMs))
        assertEquals(29, computeTrashDaysRemaining(deletedAtMs = nowMs - TimeUnit.DAYS.toMillis(1), nowMs = nowMs))
        val nearExpiryMs = nowMs - TimeUnit.DAYS.toMillis(29) - TimeUnit.HOURS.toMillis(12)
        assertEquals(1, computeTrashDaysRemaining(deletedAtMs = nearExpiryMs, nowMs = nowMs))
        assertEquals(0, computeTrashDaysRemaining(deletedAtMs = nowMs - TimeUnit.DAYS.toMillis(30), nowMs = nowMs))
        assertEquals(0, computeTrashDaysRemaining(deletedAtMs = nowMs - TimeUnit.DAYS.toMillis(45), nowMs = nowMs))
    }
}
