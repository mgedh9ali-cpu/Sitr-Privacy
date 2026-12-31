package com.sitr.privacy

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.flow.MutableStateFlow

class WindowSignals : AccessibilityService() {
    companion object {
        val connected = MutableStateFlow(false)
    }

    override fun onServiceConnected() {
        connected.value = true
        Shade.instance?.refresh()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val shade = Shade.instance ?: return
        if (shade.acceptSignals) event.packageName?.toString()?.let(shade::windowChanged)
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        connected.value = false
        Shade.instance?.refresh()
        super.onDestroy()
    }
}
