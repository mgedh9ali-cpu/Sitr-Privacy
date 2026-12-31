package com.sitr.privacy

import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.WindowManager.LayoutParams as LP
import android.widget.TextView
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.LocalDateTime
import kotlin.math.abs

class Shade : Service(), SensorEventListener {
    companion object {
        var instance: Shade? = null
        var elapsed = 0L
        val elapsedFlow = MutableStateFlow(0L)
    }

    private val wm by lazy { getSystemService(WindowManager::class.java) }
    private val sensors by lazy { getSystemService(SensorManager::class.java) }
    private val touchSlop by lazy { ViewConfiguration.get(this).scaledTouchSlop }
    private val shade by lazy {
        Filter(this).apply { setLayerType(LAYER_TYPE_HARDWARE, null) }
    }

    private val handle by lazy { createHandle() }

    @SuppressLint("ClickableViewAccessibility")
    private fun createHandle(): TextView = TextView(this).apply {
            text = "×"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
            contentDescription = tr("إيقاف سِتر، اسحب للتحريك", "Stop Sitr, drag to move")
            elevation = 8f
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xEE1E4B85.toInt())
                setStroke((resources.displayMetrics.density * 1.5f).toInt().coerceAtLeast(1), 0xAA75B8FF.toInt())
            }
            setOnClickListener { runCommand("stop") }

            var downX = 0f
            var downY = 0f
            var startFpX = 0
            var startFpY = 0
            var dragged = false
            var pendingStyle: Config? = null

            setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = e.rawX
                        downY = e.rawY
                        startFpX = fp.x
                        startFpY = fp.y
                        dragged = false
                        pendingStyle = null
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = e.rawX - downX
                        val dy = e.rawY - downY
                        if (dragged || abs(dx) + abs(dy) > touchSlop) {
                            dragged = true
                            val maxX = (screenWidth() - fp.width).coerceAtLeast(0)
                            val maxY = (screenHeight() - fp.height).coerceAtLeast(0)
                            fp.x = (startFpX + dx.toInt()).coerceIn(0, maxX)
                            fp.y = (startFpY + dy.toInt()).coerceIn(0, maxY)
                            runCatching { wm.updateViewLayout(v, fp) }.onFailure(::report)
                            val c = config.value
                            if (c.v(key("mode")) == 2 && !c.on("lock") && !c.on("panic") && shade.width > 0 && shade.height > 0) {
                                val nextX = (e.rawX * 100f / shade.width).toInt().coerceIn(0, 100)
                                val nextY = (e.rawY * 100f / shade.height).toInt().coerceIn(0, 100)
                                val delta = mapOf(key("x") to nextX, key("y") to nextY)
                                pendingStyle = delta
                                shade.style = c.visualAt(horizontal()) + mapOf("x" to nextX, "y" to nextY)
                            }
                        }
                    }
                    MotionEvent.ACTION_UP -> {
                        pendingStyle?.let { change(it); pendingStyle = null }
                        if (!dragged) v.performClick()
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        pendingStyle?.let { change(it); pendingStyle = null }
                    }
                }
                true
            }
        }

    private var boundsDirty = true
    private val plates = List(4) {
        View(this).apply {
            isClickable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    }
    private val plateParams = List(4) { plateLayout() }
    private var shownBands: List<Band> = emptyList()
    private var shownColor = Int.MIN_VALUE

    private fun plateLayout() = LP(
        1,
        1,
        LP.TYPE_APPLICATION_OVERLAY,
        LP.FLAG_NOT_FOCUSABLE or LP.FLAG_LAYOUT_IN_SCREEN or LP.FLAG_LAYOUT_NO_LIMITS or LP.FLAG_SECURE,
        PixelFormat.OPAQUE
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        windowAnimations = 0
        alpha = 1f
        layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) {
            LP.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else {
            LP.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
    }

    private fun addPlate(view: View, params: LP) {
        try {
            wm.addView(view, params)
        } catch (first: RuntimeException) {
            if ((params.flags and LP.FLAG_SECURE) == 0) throw first
            params.flags = params.flags and LP.FLAG_SECURE.inv()
            wm.addView(view, params)
        }
    }

    private var liftHandle = false

    private fun syncPlates(bands: List<Band>, color: Int) {
        val next = bands.take(plates.size)
        val colorChanged = shownColor != color
        val moved = shownBands != next || colorChanged
        shownBands = next
        shownColor = color
        for (i in plates.indices) {
            val view = plates[i]
            val band = next.getOrNull(i)
            if (band == null) {
                if (view.parent != null) runCatching { wm.removeViewImmediate(view) }.onFailure(::report)
                continue
            }
            if (colorChanged || view.background == null) view.setBackgroundColor(color)
            val params = plateParams[i]
            val geometry = params.x != band.x || params.y != band.y || params.width != band.w || params.height != band.h
            params.x = band.x
            params.y = band.y
            params.width = band.w
            params.height = band.h
            if (view.parent == null) {
                addPlate(view, params)
                liftHandle = true
            } else if (moved || geometry) {
                liftHandle = true
                runCatching { wm.updateViewLayout(view, params) }.onFailure(::report)
            }
        }
    }

    private fun clearPlates() {
        if (shownBands.isEmpty() && plates.all { it.parent == null }) return
        shownBands = emptyList()
        shownColor = Int.MIN_VALUE
        for (view in plates) if (view.parent != null) runCatching { wm.removeViewImmediate(view) }.onFailure(::report)
    }
    private val visualUpdate = Runnable { refresh() }

    fun refreshVisual() {
        if (shade.isAttachedToWindow) {
            shade.removeCallbacks(visualUpdate)
            shade.postOnAnimation(visualUpdate)
        } else refresh()
    }

    private val lp = LP(
        LP.MATCH_PARENT,
        LP.MATCH_PARENT,
        LP.TYPE_APPLICATION_OVERLAY,
        LP.FLAG_NOT_FOCUSABLE or LP.FLAG_NOT_TOUCHABLE or LP.FLAG_LAYOUT_IN_SCREEN or LP.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        windowAnimations = 0
        layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) {
            LP.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else {
            LP.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        if (Build.VERSION.SDK_INT >= 30) {
            fitInsetsTypes = 0
        }
    }

    @SuppressLint("RtlHardcoded")
    private val fp = LP(
        100,
        100,
        LP.TYPE_APPLICATION_OVERLAY,
        LP.FLAG_NOT_FOCUSABLE,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
    }

    private var handlePlaced = false
    private var watching = false
    private var lastNoticeLevel = -1
    private var lastNoticeMinute = -1L
    private var low = false
    private var adaptive = 40
    private var screenOff = false
    var acceptSignals = false
        private set
    private var signalPackage: String? = null

    fun windowChanged(name: String) {
        if (name == packageName || !acceptSignals || signalPackage == name) return
        signalPackage = name
        refresh()
    }
    var usageQueries = 0
        private set
    private var nextQuery = 0L
    private var lastEventTime = 0L
    private var foreground: String? = null
    private val handler = Handler(Looper.getMainLooper())
    private val tick = Runnable { refresh() }

    private val notifyChange = Runnable {
        if (instance === this && status.value >= 0) {
            val remMin = currentRemainingMinutes()
            lastNoticeLevel = status.value
            lastNoticeMinute = remMin
            getSystemService(NotificationManager::class.java).notify(7, notice(lastNoticeLevel))
            sync()
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> screenOff = true
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> screenOff = false
            }
            if (i.action == Intent.ACTION_SCREEN_OFF && !config.value.on("resume")) {
                runCommand("stop")
            } else {
                refresh()
            }
        }
    }

    private val permission = AppOpsManager.OnOpChangedListener { _, _ -> handler.post { refresh() } }

    private fun screenWidth(): Int = if (Build.VERSION.SDK_INT >= 30) {
        wm.currentWindowMetrics.bounds.width()
    } else {
        resources.displayMetrics.widthPixels
    }

    private fun screenHeight(): Int = if (Build.VERSION.SDK_INT >= 30) {
        wm.currentWindowMetrics.bounds.height()
    } else {
        resources.displayMetrics.heightPixels
    }

    private fun currentRemainingMinutes(): Long {
        val rem = untilMs.value - System.currentTimeMillis()
        return if (untilMs.value > 0L && rem > 0L) (rem + 59_999L) / 60_000L else -1L
    }

    override fun onCreate() {
        super.onCreate()
        startForeground(7, notice(0))
        instance = this
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(receiver, filter)
        getSystemService(AppOpsManager::class.java)
            .startWatchingMode(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, packageName, permission)
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        refresh()
        return START_NOT_STICKY
    }

    override fun onBind(i: Intent?) = null

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        boundsDirty = true
        if (handlePlaced) {
            fp.x = fp.x.coerceIn(0, (screenWidth() - fp.width).coerceAtLeast(0))
            fp.y = fp.y.coerceIn(0, (screenHeight() - fp.height).coerceAtLeast(0))
            if (handle.parent != null) runCatching { wm.updateViewLayout(handle, fp) }.onFailure(::report)
        }
        refresh()
    }

    override fun onSensorChanged(e: SensorEvent) {
        if (!watching) return
        if (config.value.on("smart")) {
            val lux = e.values[0]
            val target = ambientLevel(lux)
            if (target > adaptive && ambientLevel(lux * .9f) == adaptive) return
            if (target < adaptive && ambientLevel(lux * 1.1f) == adaptive) return
            if (target != adaptive) {
                adaptive = target
                refresh()
            }
            return
        }
        val dim = e.values[0] < if (low) 35f else 15f
        if (low != dim) {
            low = dim
            refresh()
        }
    }

    override fun onAccuracyChanged(s: Sensor?, a: Int) {}

    private fun query(): String? {
        val elapsed = SystemClock.elapsedRealtime()
        if (lastEventTime != 0L && elapsed < nextQuery) return foreground
        nextQuery = elapsed + 8_000L
        val usm = getSystemService(UsageStatsManager::class.java)
        val now = System.currentTimeMillis()
        val windowStart = if (lastEventTime == 0L) now - 600_000L else (lastEventTime - 1500L).coerceAtLeast(0L)
        usageQueries++
        val events = usm.queryEvents(windowStart, now)
        if (events != null) {
            val e = UsageEvents.Event()
            var newestTs = lastEventTime
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                if (e.timeStamp < lastEventTime) continue
                if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
                    foreground = e.packageName
                    if (e.timeStamp > newestTs) newestTs = e.timeStamp
                } else if (e.eventType == UsageEvents.Event.ACTIVITY_PAUSED &&
                    e.timeStamp > lastEventTime &&
                    foreground == e.packageName
                ) {
                    foreground = null
                    if (e.timeStamp > newestTs) newestTs = e.timeStamp
                }
            }
            lastEventTime = newestTs.coerceAtLeast(now)
        }
        return foreground
    }

    fun refresh() {
        if (instance !== this) return
        val started = SystemClock.elapsedRealtimeNanos()
        handler.removeCallbacks(tick)
        try {
            val c = config.value.visualAt(horizontal())
            val targetUntil = untilMs.value
            val remaining = if (targetUntil > 0L) targetUntil - System.currentTimeMillis() else 0L
            if (targetUntil > 0L && remaining <= 0L) {
                untilMs.value = 0L
                change(mapOf("manual" to 0, "panic" to 0))
                return
            }
            val awake = !screenOff && getSystemService(PowerManager::class.java).isInteractive &&
                !getSystemService(KeyguardManager::class.java).isDeviceLocked
            val saving = c.saving()
            val auto = !c.on("panic") && c.on("auto") && !saving && usage() && c.keys.any { it.startsWith("pkg:") }
            val slot = if (c.on("manual")) null else c.activeWindow(LocalDateTime.now())
            val custom = slot != null && c.on(slot)
            val manual = c.on("manual") || slot != null
            if (!allowed() || (!manual && !auto)) {
                finishShade()
                return
            }
            acceptSignals = auto && awake && c.on("events")
            if (!acceptSignals) signalPackage = null
            val poll = awake && auto && !acceptSignals
            val specific = if (poll) {
                c["pkg:" + query()]
            } else {
                lastEventTime = 0L
                foreground = null
                signalPackage?.let { c["pkg:$it"] }
            }
            val light = awake && manual && !custom && specific == null && (c.on("light") || c.on("smart")) &&
                !saving && !c.on("panic") && !c.on("seal") && sensors.getDefaultSensor(Sensor.TYPE_LIGHT) != null
            if (light != watching) {
                if (light) {
                    sensors.getDefaultSensor(Sensor.TYPE_LIGHT)?.let {
                        sensors.registerListener(this, it, 3_000_000)
                    }
                } else {
                    sensors.unregisterListener(this)
                }
                if (!light) low = false
                watching = light
            }
            val level = when {
                !awake -> 0
                c.on("panic") -> 100
                specific != null -> specific
                !manual -> 0
                custom -> c.v(slot + "Level")
                light && c.on("smart") -> adaptive
                light && low -> c.v("level") / 2
                else -> c.v("level")
            }
            if (c.on("stats")) weekly.update(level > 0, if (specific != null) signalPackage ?: foreground else null)
            if (level > 0) {
                val paint = when {
                    c.on("panic") -> mapOf("color" to 0, "mode" to 0)
                    custom && specific == null -> c + ("mode" to c.v(slot + "Mode"))
                    else -> c
                }
                val solid = c.on("panic") || c.on("seal")
                if (solid && !settingsOpen) {
                    detach(shade)
                    val (coverW, coverH) = coverSize()
                    syncPlates(coverBands(coverW, coverH, paint), coverColor(paint))
                } else {
                    clearPlates()
                    if (solid) detach(shade) else showDim(paint, level, c, saving, specific)
                }
                if (((c.on("float") && !saving) || solid) && !settingsOpen) showHandle(c) else detach(handle)
            } else {
                detach(handle)
                detach(shade)
                clearPlates()
            }

            val remMin = currentRemainingMinutes()
            if (status.value != level || lastNoticeMinute != remMin) {
                status.value = level
                handler.removeCallbacks(notifyChange)
                if (lastNoticeLevel <= 0 || level == 0 || c.on("panic")) notifyChange.run()
                else handler.postDelayed(notifyChange, 150)
            }

            val timerTick = if (remaining > 0L) minOf(remaining, (remaining - 1L) % 60_000L + 1L) else Long.MAX_VALUE
            val delay = minOf(if (poll) (nextQuery - SystemClock.elapsedRealtime()).coerceAtLeast(100L) else Long.MAX_VALUE, timerTick)
            if (delay != Long.MAX_VALUE) handler.postDelayed(tick, delay)

            elapsed = (SystemClock.elapsedRealtimeNanos() - started) / 1000
            elapsedFlow.value = elapsed
        } catch (e: RuntimeException) {
            report(e)
            finishShade()
        }
    }

    private fun coverSize(): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT >= 30) {
            val bounds = wm.maximumWindowMetrics.bounds
            return bounds.width() to bounds.height()
        }
        return screenWidth() to screenHeight()
    }

    private fun showDim(paint: Config, level: Int, c: Config, saving: Boolean, specific: Int?) {
        shade.style = paint
        val alpha = strength(level, cap(), c.on("boost"))
        val resize = boundsDirty || shade.parent == null
        if (resize && Build.VERSION.SDK_INT >= 30) {
            val bounds = wm.maximumWindowMetrics.bounds
            lp.width = bounds.width()
            lp.height = bounds.height()
            boundsDirty = false
        }
        val old = lp.alpha
        lp.alpha = alpha
        if (shade.parent == null) {
            val animate = c.on("fade") && !saving && specific == null
            shade.alpha = if (animate) 0f else 1f
            wm.addView(shade, lp)
            if (animate) shade.animate().alpha(1f).setDuration(800)
                .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        } else if (old != alpha || (resize && Build.VERSION.SDK_INT >= 30)) {
            wm.updateViewLayout(shade, lp)
        }
        if (shade.alpha < 1f && (saving || specific != null || !c.on("fade"))) {
            shade.animate().cancel()
            shade.alpha = 1f
        }
    }

    private fun showHandle(c: Config) {
        val prevAlpha = fp.alpha
        val prevWidth = fp.width
        val sizePx = (resources.displayMetrics.density * c.v("size")).toInt().coerceAtLeast(1)
        fp.width = sizePx
        fp.height = sizePx
        fp.alpha = c.v("opacity") / 100f
        if (!handlePlaced) {
            val margin = (resources.displayMetrics.density * 16f).toInt()
            fp.x = (screenWidth() - sizePx - margin).coerceAtLeast(0)
            fp.y = (screenHeight() * 0.65f).toInt().coerceIn(0, (screenHeight() - sizePx).coerceAtLeast(0))
            handlePlaced = true
        } else {
            fp.x = fp.x.coerceIn(0, (screenWidth() - sizePx).coerceAtLeast(0))
            fp.y = fp.y.coerceIn(0, (screenHeight() - sizePx).coerceAtLeast(0))
        }
        if (handle.parent == null) {
            wm.addView(handle, fp)
            liftHandle = false
        } else if (liftHandle) {
            liftHandle = false
            runCatching {
                wm.removeViewImmediate(handle)
                wm.addView(handle, fp)
            }.onFailure(::report)
        } else if (prevWidth != sizePx || fp.alpha != prevAlpha) {
            wm.updateViewLayout(handle, fp)
        }
    }

    private fun detach(v: View) {
        if (v === shade && v.parent != null) {
            v.removeCallbacks(visualUpdate)
            v.animate().cancel()
        }
        if (v.parent != null) runCatching { wm.removeViewImmediate(v) }.onFailure(::report)
    }

    private fun finishShade() {
        handler.removeCallbacks(tick)
        handler.removeCallbacks(notifyChange)
        sensors.unregisterListener(this)
        watching = false
        acceptSignals = false
        signalPackage = null
        detach(handle)
        detach(shade)
        clearPlates()
        status.value = -1
        sync()
        stopSelf()
    }

    override fun onDestroy() {
        if (config.value.on("stats")) weekly.update(false, null)
        instance = null
        handler.removeCallbacksAndMessages(null)
        sensors.unregisterListener(this)
        unregisterReceiver(receiver)
        getSystemService(AppOpsManager::class.java).stopWatchingMode(permission)
        detach(handle)
        detach(shade)
        clearPlates()
        status.value = -1
        sync()
        super.onDestroy()
    }

    private fun notice(level: Int): Notification {
        val remMin = currentRemainingMinutes()
        val baseTitle = when {
            level <= 0 -> tr("سِتر • انتظار", "Sitr • Standby")
            config.value.on("panic") || config.value.on("seal") -> tr("سِتر • حجب", "Sitr • Blocking")
            else -> tr("سِتر • قوة التأثير $level%", "Sitr • Effect $level%")
        }
        val title = if (remMin > 0L) "$baseTitle · ${remMin}m" else baseTitle
        return Notification.Builder(this, "control")
            .setSmallIcon(R.drawable.shield)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentTitle(title)
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 0, Intent(this, Main::class.java), PendingIntent.FLAG_IMMUTABLE
                )
            )
            .apply {
                for ((cmd, label) in listOf(
                    "stop" to tr("إيقاف الكل", "Stop all"),
                    "down" to "−",
                    "up" to "+"
                )) {
                    addAction(
                        Notification.Action.Builder(
                            null as android.graphics.drawable.Icon?,
                            label,
                            action(cmd)
                        ).build()
                    )
                }
            }
            .build()
    }
}
