package com.purplewave.bidder.data

import org.junit.Assert.assertEquals
import org.junit.Test

class MoneyTest {

    @Test
    fun `formats whole dollars with separators`() {
        assertEquals("$41,250", formatUsd(41_250.0))
    }

    @Test
    fun `formats zero`() {
        assertEquals("$0", formatUsd(0.0))
    }
}
