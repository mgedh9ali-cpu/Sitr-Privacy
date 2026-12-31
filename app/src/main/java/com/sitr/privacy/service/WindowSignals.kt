package com.sitr.privacy

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.flow.MutableStateFlow

class WindowSignals : AccessibilityService() {
    companion object {
        val connected = MutableStateFlow(false)
    }

    private val gate = Handler(Looper.getMainLooper())
    private var pending: String? = null
    private val deliver = Runnable {
        val name = pending ?: return@Runnable
        pending = null
        Shade.instance?.windowChanged(name)
    }

    override fun onServiceConnected() {
        connected.value = true
        Shade.instance?.refresh()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val name = event.packageName?.toString() ?: return
        if (name == packageName) return
        pending = name
        gate.removeCallbacks(deliver)
        gate.postDelayed(deliver, 200)
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        gate.removeCallbacks(deliver)
        pending = null
        connected.value = false
        Shade.instance?.refresh()
        super.onDestroy()
    }
}
