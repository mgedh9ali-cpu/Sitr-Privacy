package com.sitr.privacy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

class RulesTest {
    private val monday = LocalDateTime.of(2026, 12, 28, 0, 0)
    private val zone = ZoneId.of("UTC")
    private val c = mapOf("schedule" to 1, "days" to 1)

    @Test
    fun boundaries() {
        assertFalse(c.scheduled(monday.plusMinutes(539)))
        assertTrue(c.scheduled(monday.plusHours(9)))
        assertFalse(c.scheduled(monday.plusHours(17)))
        assertFalse(c.scheduled(monday.plusHours(33)))
    }

    @Test
    fun overnight() {
        val night = c + mapOf("start" to 1320, "end" to 120)
        assertFalse(night.scheduled(monday.plusHours(1)))
        assertTrue(night.scheduled(monday.plusHours(23)))
        assertTrue(night.scheduled(monday.plusHours(25)))
        assertFalse(night.scheduled(monday.plusHours(26)))
    }

    @Test
    fun disabledAndUnselectedDay() {
        assertFalse((c + ("schedule" to 0)).scheduled(monday.plusHours(10)))
        assertFalse((c + ("days" to 2)).scheduled(monday.plusHours(10)))
        assertTrue((c + ("days" to 2)).scheduled(monday.plusDays(1).plusHours(10)))
    }

    @Test
    fun nextTransitionSkipsUnselectedDays() {
        val mondayOnly = mapOf("schedule" to 1, "days" to 1, "start" to 540, "end" to 1020)
        val afterMondayEnd = ZonedDateTime.of(monday.plusHours(18), zone)
        assertEquals(
            ZonedDateTime.of(monday.plusDays(7).plusHours(9), zone),
            nextScheduleTransition(mondayOnly, afterMondayEnd)
        )
    }

    @Test
    fun nextTransitionHandlesOvernightEndOnNextDay() {
        val sundayOnlyOvernight = mapOf("schedule" to 1, "days" to (1 shl 6), "start" to 1320, "end" to 120)
        val sundayLate = ZonedDateTime.of(monday.plusDays(6).plusHours(23), zone)
        assertEquals(
            ZonedDateTime.of(monday.plusDays(7).plusHours(2), zone),
            nextScheduleTransition(sundayOnlyOvernight, sundayLate)
        )
    }

    @Test
    fun nextTransitionReturnsNullWhenDisabledOrEmptyDays() {
        val now = ZonedDateTime.of(monday.plusHours(10), zone)
        assertNull(nextScheduleTransition(mapOf("schedule" to 0, "days" to 127), now))
        assertNull(nextScheduleTransition(mapOf("schedule" to 1, "days" to 0), now))
    }

    @Test
    fun restartAfterMidnightKeepsPreviousDaysEnd() {
        val overnight = c + mapOf("start" to 1320, "end" to 120)
        val now = monday.plusDays(1).plusHours(1).atZone(zone)
        assertEquals(now.plusHours(1), nextScheduleTransition(overnight, now))
        assertNull(nextScheduleTransition(c + mapOf("start" to 540, "end" to 540), now))
    }

    @Test
    fun opacity() {
        assertEquals(.76f, strength(120, 1f), .001f)
        assertEquals(.25f, strength(50, .5f), .001f)
        assertEquals(0f, strength(-1, .8f), .001f)
        assertEquals(0f, strength(100, 0f), .001f)
    }

    @Test
    fun independent() {
        val settings = mapOf("h.level" to 85, "level" to 15)
        assertEquals(85, settings.visualAt(true).v("level"))
        assertEquals(15, settings.visualAt(false).v("level"))
        assertEquals(defaults["width"], settings.visualAt(true).v("width"))
    }

    @Test
    fun backupAndValidationRanges() {
        val raw = mapOf(
            "lock" to 1,
            "panic" to 1,
            "auto" to 1,
            "manual" to 1,
            "schedule" to 1,
            "until" to 9999,
            "level" to 70,
            "p0.level" to 55,
            "h.mode" to 2,
            "pkg:com.example.app" to 65
        )
        assertEquals(
            mapOf("level" to 70, "p0.level" to 55, "h.mode" to 2, "pkg:com.example.app" to 65),
            raw.exported()
        )
        assertNull(range("pkg:invalid/key"))
        assertNull(range("pkg:.leadingdot"))
        assertNull(range("pkg:trailingdot."))
        assertNull(range("pkg:double..dot"))
        assertNull(range("pkg:singlesegment"))
        assertNull(range("pkg:" + "a.".repeat(105) + "b"))
        assertEquals(1..100, range("pkg:com.sitr.sample_2"))
        assertEquals(0..100, range("p5.level"))
        assertNull(range("p6.level"))
        assertFalse(0 in range("width")!!)
        assertTrue(5 in range("width")!!)
        assertEquals(0..1, range("seal"))
        assertEquals(1, mapOf("seal" to 1, "manual" to 1).exported()["seal"])
        assertTrue(1440 in range("duration")!!)
    }

    @Test
    fun extraDimmingIsBoundedAndMonotonic() {
        for (limit in listOf(0f, .45f, .8f, 1f)) {
            var previous = 0f
            for (level in 0..100) {
                val value = strength(level, limit, true)
                assertTrue(value >= previous && value <= minOf(limit, .79f) + .00001f)
                assertTrue(value >= strength(level, limit))
                previous = value
            }
        }
        assertEquals(.5925f, strength(50, .8f, true), .0001f)
    }

    @Test
    fun presetsRespectOrientationAndRanges() {
        for (mode in 0..2) for (horizontal in listOf(false, true)) {
            val values = focusPreset(mode, horizontal)
            assertTrue(values.all { (k, v) -> k.startsWith("h.") == horizontal && v in range(k)!! })
            assertEquals(mode, values.visualAt(horizontal).v("mode"))
            assertTrue(values.visualAt(horizontal).on("boost"))
        }
    }

    @Test
    fun simplePrivacyMigrationDisablesHiddenAutomation() {
        val legacy = mapOf("level" to 90, "h.level" to 20, "mode" to 1,
            "h.mode" to 2, "schedule" to 1, "auto" to 1, "float" to 1,
            "stats" to 1, "panic" to 1, "manual" to 1, "lock" to 1, "seal" to 1)
        val migrated = migrateSimpleUi(legacy)
        for (orientation in listOf(false, true)) {
            val style = migrated.visualAt(orientation)
            assertEquals(0, style.v("mode"))
            assertEquals(90, style.v("level"))
            assertEquals(0, style.v("color"))
            assertTrue(style.on("boost"))
        }
        for (key in listOf("schedule", "auto", "float", "stats", "panic", "manual", "events", "boot")) {
            assertFalse(migrated.on(key))
        }
        assertTrue(migrated.on("lock"))
        assertTrue(migrated.on("seal"))
        assertTrue(migrated.on("resume"))
        assertEquals(migrated, migrateSimpleUi(migrated))
        assertEquals(65, simpleLevel(emptyMap()))
    }

    @Test
    fun simplePrivacyStrengthIsBoundedInBothOrientations() {
        for (input in listOf(-1, 45, 100, 101)) {
            val style = simpleScreenConfig(input)
            assertEquals(input.coerceIn(1, 100), style.v("level"))
            assertEquals(style.v("level"), style.v("h.level"))
            assertEquals(0, style.v("mode"))
            assertEquals(0, style.v("h.mode"))
        }
    }

    @Test
    fun countdownFormatting() {
        assertEquals("00:00", formatRemaining(0L))
        assertEquals("00:01", formatRemaining(1L))
        assertEquals("04:59", formatRemaining(298_500L))
        assertEquals("1:00:00", formatRemaining(3_600_000L))
        assertEquals("1:04:20", formatRemaining(3_860_000L))
    }
}
