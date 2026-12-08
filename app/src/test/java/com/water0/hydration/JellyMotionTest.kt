package com.water0.hydration

import com.water0.hydration.ui.theme.jellyTailOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class JellyMotionTest {
    @Test
    fun tailStaysAttachedAndMovesWithTime() {
        assertEquals(0f, jellyTailOffset(0f, 0f, 0f), 0.0001f)
        assertNotEquals(jellyTailOffset(0f, 1f, 0f), jellyTailOffset(1f, 1f, 0f), 0.001f)
    }

    @Test
    fun individualTailsHaveDifferentPhases() {
        assertNotEquals(jellyTailOffset(2f, 0.8f, 0f), jellyTailOffset(2f, 0.8f, 1f), 0.001f)
    }
}
