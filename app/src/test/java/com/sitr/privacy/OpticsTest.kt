package com.sitr.privacy

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class OpticsTest {
    @Test fun clearCenter() {
        for (n in 0..100) assertTrue(edgeSpan(n) <= .351f)
        val focus = focusPreset(1, false)
        assertEquals(0, focus.v("top") + focus.v("bottom"))
        assertEquals(100, focus.v("left"))
    }

    @Test fun cacheDependsOnlyOnPaintInputs() {
        val c = focusPreset(1, false)
        assertEquals(c.edgeSignature(), (c + mapOf("level" to 20, "x" to 12)).edgeSignature())
        assertNotEquals(c.edgeSignature(), (c + ("soft" to 13)).edgeSignature())
    }

    @Test fun ambientBands() {
        assertEquals(15, ambientLevel(0f))
        assertEquals(80, ambientLevel(2000f))
        for (n in 0..1000) assertTrue(ambientLevel(n.toFloat()) <= ambientLevel(n+1f))
    }

    @Test fun multipleWindows() {
        val c = mapOf("schedule" to 1, "night" to 1, "prayer" to 1)
        val noon = LocalDateTime.of(2027,1,5,12,0)
        assertEquals("prayer", c.activeWindow(noon))
        assertEquals("work", c.activeWindow(noon.plusMinutes(20)))
        assertEquals("night", c.activeWindow(noon.plusHours(13)))
        assertNull(c.activeWindow(noon.plusHours(18)))
        assertNull((c + ("schedule" to 0)).activeWindow(noon))
        assertEquals(noon.plusMinutes(20).atZone(ZoneOffset.UTC), nextScheduleTransition(c, noon.atZone(ZoneOffset.UTC)))
    }
}
