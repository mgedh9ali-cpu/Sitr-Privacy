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

    @Test fun solidCoverLeavesARealHole() {
        val hole = mapOf("mode" to 2, "width" to 50, "height" to 50, "x" to 50, "y" to 50)
        val bands = coverBands(200, 200, hole)
        fun covers(x: Int, y: Int) = bands.any { x in it.x until it.x + it.w && y in it.y until it.y + it.h }
        assertFalse(covers(100, 100))
        assertTrue(covers(0, 0))
        assertTrue(covers(199, 100))
        assertTrue(bands.all { it.w > 0 && it.h > 0 })
    }

    @Test fun solidEdgesLeaveTheCenterOpen() {
        val bands = coverBands(1000, 600, focusPreset(1, false))
        fun covers(x: Int, y: Int) = bands.any { x in it.x until it.x + it.w && y in it.y until it.y + it.h }
        assertFalse(covers(500, 300))
        assertTrue(covers(10, 300))
        assertTrue(covers(990, 300))
    }

    @Test fun fullSealIsOnePlate() {
        assertEquals(listOf(Band(0, 0, 100, 80)), coverBands(100, 80, mapOf("mode" to 0)))
        assertEquals(listOf(Band(0, 0, 40, 20)), coverBands(40, 20, mapOf("mode" to 3)))
        assertTrue(coverBands(0, 10, mapOf("mode" to 0)).isEmpty())
    }
}
