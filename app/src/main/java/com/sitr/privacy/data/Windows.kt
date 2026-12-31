package com.sitr.privacy

import java.time.LocalDateTime
import java.time.ZonedDateTime

internal fun Config.window(id: String): Config {
    if (id == "work") return if (on("skipWork")) emptyMap() else this
    return mapOf("schedule" to if (on("schedule") && on(id)) 1 else 0,
        "days" to 127, "start" to v(id + "Start"), "end" to v(id + "End"))
}

private val order = listOf("prayer", "night", "work")
fun Config.activeWindow(now: LocalDateTime): String? =
    if (!on("schedule")) null else order.firstOrNull { window(it).inWindow(now) }

fun Config.scheduled(now: LocalDateTime) = activeWindow(now) != null

fun nextScheduleTransition(c: Config, now: ZonedDateTime): ZonedDateTime? =
    order.mapNotNull { windowTransition(c.window(it), now) }.minOrNull()
