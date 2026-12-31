package com.sitr.privacy

import android.content.Context
import android.os.SystemClock
import androidx.core.content.edit
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

class Weekly(context: Context) {
    private val prefs = context.getSharedPreferences("weekly", Context.MODE_PRIVATE)
    private var since: Long? = null
    private var rule: String? = null

    private fun monday() = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    fun update(active: Boolean, selected: String?) {
        if (active == (since != null) && rule == selected) return
        val now = SystemClock.elapsedRealtime()
        val day = monday()
        val duration = since?.let { (now - it).coerceIn(0L, (System.currentTimeMillis() - day).coerceAtLeast(0L)) } ?: 0L
        val reset = prefs.getLong("week", 0) != day
        prefs.edit {
            if (reset) { clear(); putLong("week", day) }
            for (k in listOfNotNull("total", rule)) {
                val old = if (reset) 0L else prefs.getLong(k, 0L)
                putLong(k, old + duration)
            }
        }
        since = if (active) now else null
        rule = selected
    }

    fun snapshot(): Map<String, Long> {
        val day = monday()
        val result = mutableMapOf<String, Long>()
        if (prefs.getLong("week", 0) == day) prefs.all.forEach { (k, v) ->
            if (k != "week" && v is Long) result[k] = v
        }
        since?.let {
            val elapsed = (SystemClock.elapsedRealtime() - it).coerceIn(0L, (System.currentTimeMillis() - day).coerceAtLeast(0L))
            for (k in listOfNotNull("total", rule)) result[k] = (result[k] ?: 0L) + elapsed
        }
        return result
    }

    fun clear() {
        prefs.edit { clear() }
        if (since != null) since = SystemClock.elapsedRealtime()
    }
}
