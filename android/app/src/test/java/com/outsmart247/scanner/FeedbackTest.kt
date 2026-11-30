package com.outsmart247.scanner

import com.outsmart247.scanner.ui.common.Cue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedbackTest {
    /** Android refuses a vibration whose lists differ in length, and a strength outside 1-255. */
    @Test fun everyCueHasAValidVibration() = Cue.entries.forEach { c ->
        assertEquals(c.name, (c.buzz.ms.size + 1) / 2, c.buzz.strength.size)
        assertEquals(c.name, c.buzz.ms.size, c.buzz.amplitudes.size)
        assertTrue(c.name, c.buzz.strength.all { it in 1..255 } && c.buzz.ms.all { it > 0 })
    }
}
