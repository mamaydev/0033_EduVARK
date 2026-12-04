package com.mamay.eduvark_newrepo.view.splash

import org.junit.Assert.assertEquals
import org.junit.Test

class SplashGateTest {

    @Test
    fun waitsForTheRemainingPartOfTheMinimumDuration() {
        assertEquals(
            500L,
            splashRemainingMillis(startedAtMillis = 1_000L, nowMillis = 1_000L),
        )
        assertEquals(
            250L,
            splashRemainingMillis(startedAtMillis = 1_000L, nowMillis = 1_250L),
        )
    }

    @Test
    fun aSlowSessionReadNeverProducesANegativeDelay() {
        assertEquals(
            0L,
            splashRemainingMillis(startedAtMillis = 1_000L, nowMillis = 2_000L),
        )
        assertEquals(
            0L,
            splashRemainingMillis(
                startedAtMillis = 1_000L,
                nowMillis = 1_100L,
                minimumMillis = 100L,
            ),
        )
    }
}
