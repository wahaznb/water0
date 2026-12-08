package com.water0.hydration

import com.water0.hydration.presentation.history.activityLevel
import org.junit.Assert.assertEquals
import org.junit.Test

class ActivityGridTest {
    @Test
    fun levelsKeepUnloggedDaysSeparateFromLowIntake() {
        assertEquals(0, activityLevel(0, 0, 2000))
        assertEquals(1, activityLevel(1, -50, 2000))
        assertEquals(1, activityLevel(1, 499, 2000))
        assertEquals(2, activityLevel(1, 500, 2000))
        assertEquals(3, activityLevel(1, 1000, 2000))
        assertEquals(4, activityLevel(1, 2000, 2000))
    }
}
