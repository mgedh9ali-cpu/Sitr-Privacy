package com.sitr.privacy

import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.Locale

val Context.store by preferencesDataStore("privacy")
val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
private val stateKey = stringPreferencesKey("state")
private val untilKey = longPreferencesKey("until_ms")
private val pkgRuleRegex = Regex("pkg:[a-zA-Z0-9_]+(\\.[a-zA-Z0-9_]+)+")
private val profileRuleRegex = Regex("p[0-5]\\..+")
private val syncKeys = setOf("save", "auto", "panic", "mode", "h.mode", "lock", "schedule")

val app: Sitr by lazy { org.koin.core.context.GlobalContext.get().get<Sitr>() }
val weekly: Weekly by lazy { org.koin.core.context.GlobalContext.get().get<Weekly>() }

fun arabic(): Boolean = when (config.value.v("language")) {
    1 -> true
    2 -> false
    else -> {
        val locales = app.resources.configuration.locales
        !locales.isEmpty && locales[0].language == "ar"
    }
}

fun tr(ar: String, en: String): String = if (arabic()) ar else en

val defaults = mapOf(
    "level" to 40, "x" to 50, "y" to 50, "width" to 80, "height" to 26,
    "edge" to 92, "left" to 100, "right" to 100, "top" to 0, "bottom" to 0, "soft" to 80,
    "end" to 1020, "start" to 540, "days" to 127, "size" to 46, "opacity" to 85, "duration" to 15,
    "workLevel" to 60, "workMode" to 1, "nightLevel" to 80, "nightMode" to 2,
    "nightStart" to 1320, "nightEnd" to 360, "prayerStart" to 720, "prayerEnd" to 740,
    "prayerMode" to 0, "prayerLevel" to 70
)

val profiles = listOf(40 to 0, 20 to 0, 80 to 1, 60 to 2, 35 to 3, 90 to 1)

val visual = listOf(
    "level", "mode", "x", "y", "width", "height", "shape", "color",
    "edge", "soft", "left", "right", "top", "bottom", "warm", "favorite", "boost"
)

fun focusPreset(mode: Int, landscape: Boolean): Config {
    val prefix = if (landscape) "h." else ""
    return mapOf(
        "mode" to mode, "level" to (if (mode == 0) 85 else 100), "boost" to 1,
        "color" to 0, "warm" to 0, "edge" to 100, "soft" to 45,
        "left" to 100, "right" to 100, "top" to 0, "bottom" to 0,
        "width" to 92, "height" to (if (landscape) 14 else 7),
        "shape" to 0, "x" to 50, "y" to 50
    ).mapKeys { prefix + it.key }
}

val rules = buildMap<String, IntRange> {
    for (k in visual) {
        for (p in listOf("", "h.")) {
            put(
                p + k,
                when (k) {
                    "mode" -> 0..3
                    "color", "favorite" -> 0..0xffffff
                    "shape" -> 0..2
                    "boost" -> 0..1
                    "width", "height", "edge" -> 5..100
                    else -> 0..100
                }
            )
        }
    }
    for (k in listOf("save", "light", "float", "resume", "boot", "dynamic", "buzz", "seal")) put(k, 0..1)
    for (id in listOf("work", "night", "prayer")) {
        put(id + "Level", 1..100)
        put(id + "Mode", 0..3)
        put(id, 0..1)
        if (id != "work") {
            put(id + "Start", 0..1439)
            put(id + "End", 0..1439)
        }
    }
    put("skipWork", 0..1)
    put("smart", 0..1)
    put("fade", 0..1)
    put("size", 32..80)
    put("opacity", 30..100)
    put("theme", 0..3)
    put("language", 0..2)
    put("days", 1..127)
    put("start", 0..1439)
    put("end", 0..1439)
    put("duration", 1..1440)
}

fun range(k: String): IntRange? = rules[k] ?: when {
    k.length <= 204 && k.matches(pkgRuleRegex) -> 1..100
    k.matches(profileRuleRegex) -> rules[k.drop(3)]
    else -> null
}

typealias Config = Map<String, Int>

fun Config.v(k: String) = get(k) ?: defaults[k.removePrefix("h.")] ?: 0
fun Config.on(k: String) = v(k) == 1
fun Config.visualAt(horizontal: Boolean) =
    if (horizontal) this + visual.associateWith { v("h.$it") } else this

fun Config.exported() = filterKeys { range(it) != null }

fun parse(raw: String, external: Boolean): Config {
    val obj = JSONObject(raw)
    require(obj.length() in 1..2500 && obj.get("version") == 1)
    return buildMap {
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (k == "version") continue
            val rawValue = obj.get(k)
            val n = rawValue as? Int
                ?: throw IllegalArgumentException("Expected integer for $k")
            if (external) {
                val allowedRange = requireNotNull(range(k)) { "Unknown key $k" }
                require(n in allowedRange) { "Value out of range for $k" }
            }
            put(k, n)
        }
    }
}

fun Config.json() = JSONObject(this + ("version" to 1)).toString()

fun formatRemaining(remainingMs: Long): String {
    val totalSeconds = ((remainingMs + 999L) / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

val config = MutableStateFlow<Config>(emptyMap())
val untilMs = MutableStateFlow(0L)
val status = MutableStateFlow(-1)
val error = MutableStateFlow("")
var settingsOpen = false

fun report(t: Throwable) {
    error.value = t.javaClass.simpleName
}

class Sitr : Application() {
    override fun onCreate() {
        super.onCreate()
        org.koin.core.context.startKoin {
            modules(org.koin.dsl.module {
                single { this@Sitr }
                single { Weekly(get<Sitr>()) }
            })
        }
        runBlocking {
            runCatching {
                val prefs = store.data.first()
                val raw = prefs[stateKey]
                val loaded = if (raw != null) parse(raw, false) else emptyMap()
                val savedUntil = prefs[untilKey] ?: 0L
                val legacyUntil = loaded["until"]?.takeIf { it > 0 }?.let { it * 1000L } ?: 0L
                config.value = loaded - "until"
                untilMs.value = maxOf(savedUntil, legacyUntil)
            }.onFailure(::report)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("control", "Sitr", NotificationManager.IMPORTANCE_LOW).apply {
                setSound(null, null)
                enableVibration(false)
            }
        )
        shortcuts()
        plan()
        sync()
    }
}

private var writer: Job? = null

private fun persistState(debounceVisual: Boolean) {
    writer?.cancel()
    writer = scope.launch {
        if (debounceVisual) delay(100)
        val snapshot = config.value.json()
        val targetUntil = untilMs.value
        runCatching {
            app.store.edit {
                it[stateKey] = snapshot
                it[untilKey] = targetUntil
            }
        }.onFailure {
            if (it !is CancellationException) report(it)
        }
    }
}

fun setUntil(epochMs: Long) {
    val normalized = epochMs.coerceAtLeast(0L)
    if (untilMs.value == normalized) return
    untilMs.value = normalized
    persistState(debounceVisual = false)
    Shade.instance?.refresh()
}

fun change(delta: Config, remove: Set<String> = emptySet()) {
    val next = config.value - remove + delta
    if (config.value == next) return
    if (config.value.on("stats") && !next.on("stats")) {
        weekly.update(false, null)
        weekly.clear()
    }
    config.value = next
    val isPureVisualEdit = remove.isEmpty() && delta.isNotEmpty() &&
        delta.keys.all { it.removePrefix("h.") in visual }
    persistState(debounceVisual = isPureVisualEdit)
    if (isPureVisualEdit) Shade.instance?.refreshVisual() else Shade.instance?.refresh()
    if (delta.keys.any { it in syncKeys } || remove.any { it in syncKeys }) {
        sync()
    }
}

fun set(k: String, n: Int) = change(mapOf(k to n))

fun usage(): Boolean {
    if (config.value.on("events")) return WindowSignals.connected.value
    val ops = app.getSystemService(AppOpsManager::class.java)
    if (Build.VERSION.SDK_INT >= 36) {
        return ops.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), app.packageName
        ) == AppOpsManager.MODE_ALLOWED
    }
    @Suppress("DEPRECATION")
    return ops.unsafeCheckOpNoThrow(
        AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), app.packageName
    ) == AppOpsManager.MODE_ALLOWED
}

fun allowed() = Settings.canDrawOverlays(app)

fun Config.saving() = on("save") || app.getSystemService(PowerManager::class.java).isPowerSaveMode

internal fun Config.inWindow(now: LocalDateTime): Boolean {
    val minute = now.hour * 60 + now.minute
    val from = v("start")
    val to = v("end")
    val day = if (from > to && minute < to) now.minusDays(1) else now
    return on("schedule") && (v("days") and (1 shl (day.dayOfWeek.value - 1))) != 0 &&
        if (from <= to) minute in from until to else minute >= from || minute < to
}

/**
 * Returns the next enabled schedule start or end transition strictly after [now].
 * Only schedules transitions that belong to days selected in the `days` bitmask.
 */
internal fun windowTransition(c: Config, now: ZonedDateTime): ZonedDateTime? {
    if (!c.on("schedule")) return null
    val daysMask = c.v("days")
    if (daysMask == 0) return null
    val from = c.v("start")
    val to = c.v("end")
    if (from == to) return null
    val overnight = from > to
    val candidates = buildList {
        for (offset in -1L..7L) {
            val date = now.toLocalDate().plusDays(offset)
            val bit = 1 shl (date.dayOfWeek.value - 1)
            if ((daysMask and bit) == 0) continue
            add(date.atTime(LocalTime.ofSecondOfDay(from * 60L)).atZone(now.zone))
            val endDate = if (overnight) date.plusDays(1) else date
            add(endDate.atTime(LocalTime.ofSecondOfDay(to * 60L)).atZone(now.zone))
        }
    }
    return candidates.filter { it.isAfter(now) }.minOrNull()
}

fun plan() {
    val alarm = app.getSystemService(AlarmManager::class.java)
    val pending = action("clock")
    alarm.cancel(pending)
    val next = nextScheduleTransition(config.value, ZonedDateTime.now()) ?: return
    runCatching {
        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toInstant().toEpochMilli(), pending)
    }.onFailure(::report)
}

fun horizontal() = app.resources.configuration.orientation == 2
fun key(k: String) = if (horizontal()) "h.$k" else k

fun runCommand(a: String) {
    val c = config.value
    val k = key("level")
    when (a) {
        "stop" -> {
            untilMs.value = 0L
            change(mapOf("schedule" to 0, "auto" to 0, "manual" to 0, "panic" to 0))
            persistState(debounceVisual = false)
            plan()
            app.getSystemService(NotificationManager::class.java).cancel(8)
            return
        }
        "cancel_timer" -> {
            setUntil(0L)
            return
        }
        "extend" -> {
            if (untilMs.value <= System.currentTimeMillis()) return
            val base = maxOf(untilMs.value, System.currentTimeMillis())
            setUntil(base + 5 * 60_000L)
            return
        }
        "toggle" -> return runCommand(if (Shade.instance != null) "stop" else "start")
        "save" -> {
            if (c.on("lock")) return openMain()
            set("save", 1 - c.v("save"))
            return
        }
        "auto" -> {
            if (c.on("lock")) return openMain()
            if (c.on("auto") && Shade.instance != null) {
                set("auto", 0)
                return
            }
            if (!usage() || c.saving() || c.keys.none { it.startsWith("pkg:") }) return openMain()
        }
        "schedule" -> {
            set("schedule", 1 - c.v("schedule"))
            plan()
            return runCommand("clock")
        }
        "clock" -> {
            plan()
            Shade.instance?.refresh()
            if (!c.scheduled(LocalDateTime.now())) {
                app.getSystemService(NotificationManager::class.java).cancel(8)
                return
            }
            if (Shade.instance != null) return
        }
        "homeProfile", "nightProfile", "workProfile" -> {
            if (c.on("lock")) return openMain()
            val index = when (a) { "homeProfile" -> 1; "nightProfile" -> 4; else -> 0 }
            change(c.profile(index))
            return
        }
        "up", "down", "mode" -> {
            if (c.on("panic")) return runCommand("stop")
            if (c.on("lock")) return openMain()
            if (a == "mode") set(key("mode"), (c.v(key("mode")) + 1) % 4)
            else set(k, (c.v(k) + if (a == "up") 10 else -10).coerceIn(0, 100))
            return
        }
    }
    if (!allowed()) {
        if (a != "clock" && a != "boot") openMain()
        return
    }
    if (a in listOf("read", "max", "auto", "save") && c.on("lock")) return openMain()
    val changes = when (a) {
        "auto" -> mapOf("auto" to 1)
        "clock", "boot" -> emptyMap()
        "panic" -> {
            untilMs.value = 0L
            mapOf("panic" to 1, "manual" to 1)
        }
        else -> {
            untilMs.value = if (a == "quarter") System.currentTimeMillis() + 900_000L else if (a == "timer") System.currentTimeMillis() + c.v("duration") * 60_000L else 0L
            mapOf("manual" to 1, "panic" to 0) +
                (if (a == "read") mapOf(key("mode") to 2)
                else if (a == "max") mapOf(k to 100, key("mode") to 0)
                else emptyMap()) +
                (if (c.v(k) == 0 && a != "max") mapOf(k to 40) else emptyMap())
        }
    }
    try {
        if (Shade.instance == null) app.startForegroundService(Intent(app, Shade::class.java))
        if (changes.all { c[it.key] == it.value }) {
            persistState(debounceVisual = false)
            Shade.instance?.refresh()
        } else change(changes)
    } catch (t: RuntimeException) {
        report(t)
        app.getSystemService(NotificationManager::class.java).notify(
            8,
            Notification.Builder(app, "control")
                .setSmallIcon(R.drawable.shield)
                .setContentTitle(tr("اضغط لتشغيل سِتر", "Tap to start Sitr"))
                .setAutoCancel(true)
                .setContentIntent(action("start"))
                .build()
        )
    }
}

fun openMain() {
    runCatching {
        app.startActivity(Intent(app, Main::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure(::report)
}
