package com.sitr.privacy

import android.app.AppOpsManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams as LP
import android.widget.TextView
import kotlinx.coroutines.flow.MutableStateFlow

/** Touch-through dimming, or an opt-in solid cover with its own emergency stop. No polling or sensors. */
class Shade : Service() {
    companion object {
        var instance: Shade? = null
        var elapsed = 0L
        val elapsedFlow = MutableStateFlow(0L)
    }

    // Retained only for the legacy diagnostics source, which is not navigable.
    val usageQueries = 0
    private val wm by lazy { getSystemService(WindowManager::class.java) }
    private val shade by lazy { Filter(this).apply { setLayerType(View.LAYER_TYPE_HARDWARE, null) } }
    private val plate by lazy {
        View(this).apply {
            setBackgroundColor(0xff000000.toInt())
            isClickable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    }
    private val stopHandle by lazy {
        TextView(this).apply {
            text = tr("إيقاف", "Stop")
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(0xffffffff.toInt())
            contentDescription = tr("إيقاف حماية الشاشة", "Stop screen privacy")
            background = GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
                setColor(0xff24598c.toInt())
                setStroke(dp(1), 0xffffffff.toInt())
            }
            setOnClickListener { runCommand("stop") }
        }
    }
    private fun dp(n: Int) = (resources.displayMetrics.density * n).toInt().coerceAtLeast(1)
    private val plateParams by lazy {
        LP(LP.MATCH_PARENT, LP.MATCH_PARENT, LP.TYPE_APPLICATION_OVERLAY,
            LP.FLAG_NOT_FOCUSABLE or LP.FLAG_LAYOUT_IN_SCREEN or LP.FLAG_LAYOUT_NO_LIMITS or LP.FLAG_SECURE,
            PixelFormat.OPAQUE).apply {
            gravity = Gravity.TOP or Gravity.START
            alpha = 1f
            if (Build.VERSION.SDK_INT >= 30) {
                layoutInDisplayCutoutMode = LP.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                fitInsetsTypes = 0
            } else layoutInDisplayCutoutMode = LP.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }
    private val stopParams by lazy {
        LP(dp(88), dp(48), LP.TYPE_APPLICATION_OVERLAY, LP.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.CENTER
        }
    }
    private val handler = Handler(Looper.getMainLooper())
    private var boundsDirty = true
    private var screenOff = false
    private var lastNoticeLevel = -1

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
        } else LP.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
    }

    private val visualUpdate = Runnable { refresh() }
    private val notifyChange = Runnable {
        if (instance === this && status.value >= 0) {
            lastNoticeLevel = status.value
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
            refresh()
        }
    }

    private val permission = AppOpsManager.OnOpChangedListener { _, _ -> handler.post { refresh() } }

    override fun onCreate() {
        super.onCreate()
        startForeground(7, notice(0))
        instance = this
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_ON)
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
        refresh()
    }

    fun refreshVisual() {
        if (shade.isAttachedToWindow) {
            shade.removeCallbacks(visualUpdate)
            shade.postOnAnimation(visualUpdate)
        } else refresh()
    }

    fun refresh() {
        if (instance !== this) return
        val started = SystemClock.elapsedRealtimeNanos()
        try {
            if (!allowed() || !config.value.on("manual")) {
                finishShade()
                return
            }
            val awake = !screenOff && getSystemService(PowerManager::class.java).isInteractive &&
                !getSystemService(KeyguardManager::class.java).isDeviceLocked
            val solid = config.value.on("seal")
            val level = if (!awake || (solid && settingsOpen)) 0
                else if (solid) 100 else simpleLevel(config.value)
            if (level > 0 && solid) {
                detachDim()
                showSolid()
            } else if (level > 0) {
                clearSolid()
                shade.style = mapOf("mode" to 0, "color" to 0, "warm" to 0)
                val resize = boundsDirty || shade.parent == null
                if (resize && Build.VERSION.SDK_INT >= 30) {
                    val bounds = wm.maximumWindowMetrics.bounds
                    lp.width = bounds.width()
                    lp.height = bounds.height()
                    boundsDirty = false
                }
                val old = lp.alpha
                lp.alpha = strength(level, cap(), boost = true)
                if (shade.parent == null) wm.addView(shade, lp)
                else if (old != lp.alpha || (resize && Build.VERSION.SDK_INT >= 30)) wm.updateViewLayout(shade, lp)
            } else detachAll()

            if (status.value != level || lastNoticeLevel != level) {
                status.value = level
                handler.removeCallbacks(notifyChange)
                if (lastNoticeLevel <= 0 || level == 0) notifyChange.run()
                else handler.postDelayed(notifyChange, 150)
            }
            elapsed = (SystemClock.elapsedRealtimeNanos() - started) / 1000
            elapsedFlow.value = elapsed
        } catch (e: RuntimeException) {
            report(e)
            finishShade()
        }
    }

    private fun showSolid() {
        // Codex's solid-cover geometry is used in full-screen mode. Covered pixels
        // are truly opaque and intercept touches; the emergency stop is placed last.
        val w = if (Build.VERSION.SDK_INT >= 30) wm.maximumWindowMetrics.bounds.width() else resources.displayMetrics.widthPixels
        val h = if (Build.VERSION.SDK_INT >= 30) wm.maximumWindowMetrics.bounds.height() else resources.displayMetrics.heightPixels
        val band = coverBands(w, h, mapOf("mode" to 0)).firstOrNull() ?: error("Display bounds unavailable")
        val resize = plateParams.width != band.w || plateParams.height != band.h
        plateParams.width = band.w
        plateParams.height = band.h
        if (plate.parent == null) wm.addView(plate, plateParams)
        else if (resize) wm.updateViewLayout(plate, plateParams)
        // A failure to attach the escape control throws; refresh() immediately
        // tears down the entire cover so the user can never be trapped by it.
        if (stopHandle.parent == null) wm.addView(stopHandle, stopParams)
    }

    private fun detachDim() {
        shade.removeCallbacks(visualUpdate)
        if (shade.parent != null) runCatching { wm.removeViewImmediate(shade) }.onFailure(::report)
    }

    private fun clearSolid() {
        if (plate.parent != null) runCatching { wm.removeViewImmediate(plate) }.onFailure(::report)
        if (stopHandle.parent != null) runCatching { wm.removeViewImmediate(stopHandle) }.onFailure(::report)
    }

    private fun detachAll() { detachDim(); clearSolid() }

    private fun finishShade() {
        handler.removeCallbacks(notifyChange)
        detachAll()
        status.value = -1
        sync()
        stopSelf()
    }

    override fun onDestroy() {
        instance = null
        handler.removeCallbacksAndMessages(null)
        unregisterReceiver(receiver)
        getSystemService(AppOpsManager::class.java).stopWatchingMode(permission)
        detachAll()
        status.value = -1
        sync()
        super.onDestroy()
    }

    private fun notice(level: Int): Notification = Notification.Builder(this, "control")
        .setSmallIcon(R.drawable.shield)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setVisibility(Notification.VISIBILITY_PRIVATE)
        .setContentTitle(when {
            level <= 0 -> tr("سِتر • انتظار", "Sitr • Standby")
            config.value.on("seal") -> tr("سِتر • حجب كامل", "Sitr • Blocking")
            else -> tr("سِتر • قوة التعتيم $level%", "Sitr • Dimming $level%")
        })
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, Main::class.java), PendingIntent.FLAG_IMMUTABLE))
        .addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?, tr("إيقاف الحماية", "Turn off"), action("stop")).build())
        .build()
}
