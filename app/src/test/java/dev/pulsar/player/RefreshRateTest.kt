package dev.pulsar.player

import org.junit.Assert.assertEquals
import org.junit.Test

class RefreshRateTest {
    @Test
    fun highestRateAtSameResolution() {
        val modes = listOf(
            Triple(1080, 2220, 60f),
            Triple(1080, 2220, 90f),
            Triple(1080, 2220, 120f),
            Triple(1080, 2220, 144f)
        )
        assertEquals(144f, preferredRate(1080, 2220, modes))
    }

    @Test
    fun ignoresOtherResolutionAndSixtyHertz() {
        val modes = listOf(
            Triple(1440, 3120, 120f),
            Triple(1080, 2220, 60f)
        )
        assertEquals(0f, preferredRate(1080, 2220, modes))
    }

    @Test
    fun emptyModesUseDefault() {
        assertEquals(0f, preferredRate(1080, 2220, emptyList()))
    }

    @Test
    fun nonfiniteModesUseDefault() {
        val modes = listOf(
            Triple(1080, 2220, Float.NaN),
            Triple(1080, 2220, Float.POSITIVE_INFINITY)
        )
        assertEquals(0f, preferredRate(1080, 2220, modes))
    }
}
