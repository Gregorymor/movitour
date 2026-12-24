package com.movitour.driver.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class TripAdditionsTest {
    @Test fun activeWaitAndPickupRemainSeparateAtCheckout() {
        val trip = TripAdditions(listOf("Primera", "Segunda"), 60000, 100000, 50000, 75000)
        assertEquals(226000L, trip.elapsed(266000))
        val stopped = trip.resume(266000)
        assertEquals(301000L, stopped.pickupWait + stopped.elapsed(500000))
        assertEquals(3, stopped.minutes(500000))
        assertEquals("Paradas: Primera | Segunda", stopped.stopNote())
        assertEquals(50000L, stopped.boardedAt)
    }
    @Test fun oldTripsHaveNoInventedWait() {
        assertEquals(0L, TripAdditions().elapsed(987654321))
        assertEquals(0L, TripAdditions().pickupWait)
    }
}
