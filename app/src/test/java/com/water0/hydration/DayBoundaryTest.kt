package com.water0.hydration

import com.water0.hydration.domain.engine.RecommendationEngine
import org.junit.Assert.assertEquals
import org.junit.Test

class DayBoundaryTest {
    @Test
    fun midpointHandlesOvernightAndHalfHours() {
        assertEquals(8 * 60, RecommendationEngine.sleepMidpointMinutes(4, 12))
        assertEquals(3 * 60, RecommendationEngine.sleepMidpointMinutes(23, 7))
        assertEquals(2 * 60 + 30, RecommendationEngine.sleepMidpointMinutes(23, 6))
    }

    @Test
    fun customTimeOverridesAutomaticMidpoint() {
        assertEquals(6 * 60 + 45, RecommendationEngine.dayBoundaryMinutes(4, 12, 405))
        assertEquals(8 * 60, RecommendationEngine.dayBoundaryMinutes(4, 12, null))
    }
}
