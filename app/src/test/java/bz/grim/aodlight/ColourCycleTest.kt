package bz.grim.aodlight

import bz.grim.aodlight.config.Animation
import bz.grim.aodlight.config.Pulse
import bz.grim.aodlight.render.cycleColour
import bz.grim.aodlight.render.RippleSequence
import bz.grim.aodlight.render.RIPPLE_PERIOD_MS
import org.junit.Assert.assertEquals
import org.junit.Test

class ColourCycleTest {
    private val colours = listOf(10, 20, 30)

    @Test fun `ripple keeps each burst monochrome even when a second app posts midway`() {
        val ripple = RippleSequence()
        val start = 7381L
        val palette = listOf(20, 10)
        for (elapsed in 0L until 12 * RIPPLE_PERIOD_MS step 17) {
            val active = if (elapsed < 900L) listOf(10) else palette
            assertEquals(elapsed, ripple.advance(start + elapsed, active))
            assertEquals(if (elapsed / RIPPLE_PERIOD_MS % 2 == 0L) 10 else 20, ripple.colour)
        }
    }

    @Test fun `ripple adopts removals at the boundary and starts fresh after a stop`() {
        val ripple = RippleSequence()
        ripple.advance(0, colours)
        ripple.advance(RIPPLE_PERIOD_MS - 1, listOf(20, 30))
        assertEquals(10, ripple.colour)
        ripple.advance(RIPPLE_PERIOD_MS, listOf(20, 30))
        assertEquals(20, ripple.colour)
        ripple.advance(4 * RIPPLE_PERIOD_MS, listOf(20, 30))
        assertEquals(30, ripple.colour)
        ripple.reset()
        assertEquals(0L, ripple.advance(5 * RIPPLE_PERIOD_MS, colours))
        assertEquals(10, ripple.colour)
    }

    @Test fun `still and motion use three second intervals`() {
        for (mode in listOf(Animation.OFF, Animation.MOTION)) {
            assertEquals(listOf(10, 10, 20, 30, 10),
                listOf(0L, 2999L, 3000L, 6000L, 9000L).map { cycleColour(colours, it, mode, Pulse()) })
        }
    }

    @Test fun `continuous pulses change in the dark and keep their colour across the peak`() {
        val times = listOf(0L, 1699L, 2300L, 4000L, 5699L, 6300L)
        assertEquals(listOf(10, 10, 20, 20, 20, 30), times.map { cycleColour(colours, it, Animation.PULSE, Pulse()) })
    }

    @Test fun `burst pauses do not skip colours`() {
        val pulse = Pulse(4000L, 2, 10000L)
        val times = listOf(0L, 4000L, 5699L, 15699L, 15700L, 19700L, 31400L)
        assertEquals(listOf(10, 20, 20, 20, 30, 10, 20), times.map { cycleColour(colours, it, Animation.PULSE, pulse) })
    }
}
