package com.mamay.eduvark_newrepo.view.home

import com.mamay.eduvark_newrepo.ui.format.formatCounter
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeCounterTest {
    @Test
    fun onlyPositiveSingleDigitCountsArePadded() {
        assertEquals("0", formatCounter(0))
        for (value in 1..9) assertEquals("0$value", formatCounter(value))
        for (value in listOf(10, 99, 100, 1_000, Int.MAX_VALUE)) {
            assertEquals(value.toString(), formatCounter(value))
        }
    }
}
