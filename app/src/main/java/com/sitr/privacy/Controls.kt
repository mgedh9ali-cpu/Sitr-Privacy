package com.sitr.privacy

import android.app.Activity
import android.app.KeyguardManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import java.util.UUID

val tiles = listOf(
    PrivacyTile::class.java,
    CurtainTile::class.java,
    EmergencyTile::class.java,
    SaverTile::class.java,
    AutoTile::class.java
)
val labels = listOf(R.string.t0, R.string.t1, R.string.t2, R.string.t3, R.string.t4)
val widgets = listOf(Mini::class.java, Pair::class.java, Wide::class.java)
val activeTiles = mutableSetOf<ControlTile>()

abstract class ControlTile(val cmd: String) : TileService() {
    override fun onStartListening() {
        activeTiles.add(this)
        render()
    }

    override fun onStopListening() {
        activeTiles.remove(this)
    }

    override fun onDestroy() {
        activeTiles.remove(this)
        super.onDestroy()
    }

    fun render() {
        val c = config.value
        val enabled = when (cmd) {
            "save" -> c.on("save")
            "auto" -> c.on("auto") && Shade.instance != null && !c.saving() && usage()
            "panic" -> c.on("panic") && status.value > 0
            "read" -> c.v(key("mode")) == 2 && status.value > 0 && !c.on("panic")
            else -> status.value > 0
        }
        qsTile?.apply {
            state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            subtitle = if (enabled && cmd != "save" && status.value > 0) "${status.value}%" else null
            updateTile()
        }
    }

    override fun onClick() {
        if (isLocked) unlockAndRun { execute() } else execute()
    }

    private fun execute() {
        val c = config.value
        val needsUnlock = cmd in listOf("read", "auto", "save") && c.on("lock")
        val needsSetup = cmd != "save" && (
            !allowed() ||
                (cmd == "auto" && (!usage() || c.keys.none { it.startsWith("pkg:") }))
            )
        if (needsUnlock || needsSetup) {
            val i = Intent(this, Main::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            launchAndCollapse(i)
        } else {
            runCommand(if (cmd in listOf("panic", "read") && qsTile?.state == Tile.STATE_ACTIVE) "stop" else cmd)
        }
        render()
    }

    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun launchAndCollapse(i: Intent) {
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE)
            )
        } else {
            startActivityAndCollapse(i)
        }
    }
}

class PrivacyTile : ControlTile("toggle")
class CurtainTile : ControlTile("read")
class EmergencyTile : ControlTile("panic")
class SaverTile : ControlTile("save")
class AutoTile : ControlTile("auto")

fun action(cmd: String): PendingIntent = PendingIntent.getBroadcast(
    app,
    cmd.hashCode(),
    Intent(app, Command::class.java).setAction(cmd),
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
)

class Command : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val a = intent.action ?: return) {
            Intent.ACTION_BOOT_COMPLETED -> {
                val c = config.value
                if (c.on("boot") && (c.on("manual") || c.on("auto"))) runCommand("boot")
                else runCommand("clock")
            }
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> runCommand("clock")
            else -> runCommand(a)
        }
    }
}

open class Panel : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) {
        sync()
    }
}

class Mini : Panel()
class Pair : Panel()
class Wide : Panel()

fun sync() {
    activeTiles.toList().forEach { it.render() }
    val m = AppWidgetManager.getInstance(app)
    widgets.forEachIndexed { i, w ->
        val ids = m.getAppWidgetIds(ComponentName(app, w))
        if (ids.isEmpty()) return@forEachIndexed
        val view = RemoteViews(app.packageName, R.layout.widget)
        val level = status.value
        val active = level > 0
        val title = when {
            active -> "$level%"
            level == 0 -> tr("انتظار", "Idle")
            else -> tr("تشغيل", "Start")
        }
        val powerColor = if (active) 0xFF35C98B.toInt() else 0xFF75B8FF.toInt()
        val profilesPanel = i == 2 && config.value.on("profilePanel")
        val texts = if (profilesPanel) listOf(title, tr("عمل","Work"), tr("منزل","Home"), tr("ليل","Night")) else listOf(title, "−", "+", tr("الوضع", "Mode"))
        val descs = listOf(
            if (active) tr("إيقاف سِتر", "Stop Sitr") else tr("تشغيل سِتر", "Start Sitr"),
            tr("خفض القوة", "Decrease strength"),
            tr("رفع القوة", "Increase strength"),
            tr("تغيير الوضع", "Switch mode")
        )
        val cmds = if (profilesPanel) listOf("toggle","workProfile","homeProfile","nightProfile") else listOf("toggle", "down", "up", "mode")
        val visibleCount = listOf(1, 3, 4)[i]
        listOf(R.id.power, R.id.down, R.id.up, R.id.mode).forEachIndexed { j, id ->
            view.setViewVisibility(id, if (j < visibleCount) View.VISIBLE else View.GONE)
            view.setTextViewText(id, texts[j])
            view.setContentDescription(id, if (profilesPanel && j > 0) texts[j] else descs[j])
            if (j == 0) view.setTextColor(id, powerColor)
            view.setOnClickPendingIntent(id, action(cmds[j]))
        }
        m.updateAppWidget(ids, view)
    }
}

val quickNames
    get() = mapOf(
        "start" to tr("تشغيل", "Start"),
        "stop" to tr("إيقاف", "Stop"),
        "quarter" to tr("15 دقيقة • بصمة", "15 min • biometric"),
        "securePanic" to tr("طوارئ • بصمة", "Shield • biometric"),
        "max" to tr("أقصى", "Max"),
        "read" to tr("قراءة", "Read"),
        "settings" to tr("الإعدادات", "Settings")
    )

private val shortcutPrefs get() = app.getSharedPreferences("shortcuts", Context.MODE_PRIVATE)

private val shortcutToken by lazy {
    shortcutPrefs.getString("token", null) ?: UUID.randomUUID().toString().also {
        shortcutPrefs.edit { putString("token", it) }
    }
}

fun quick(a: String): ShortcutInfo = ShortcutInfo.Builder(app, a)
    .setShortLabel(quickNames.getValue(a))
    .setIcon(Icon.createWithResource(app, R.drawable.shield))
    .setIntent(Intent(app, Quick::class.java).setAction(a).putExtra("token", shortcutToken))
    .build()

private val shortcutWorker = Dispatchers.IO.limitedParallelism(1)

fun shortcuts() {
    scope.launch(shortcutWorker) { refreshShortcuts() }
}

private fun refreshShortcuts() {
    val manager = app.getSystemService(ShortcutManager::class.java)
    val lang = if (arabic()) "ar14" else "en14"
    val lastLang = shortcutPrefs.getString("lang", null)
    if (lastLang == lang) return
    runCatching {
        if (!manager.isRateLimitingActive) {
            manager.dynamicShortcuts = quickNames.keys.take(manager.maxShortcutCountPerActivity).map(::quick)
            shortcutPrefs.edit { putString("lang", lang) }
        }
    }.onFailure(::report)
}

class Quick : Activity() {
    private val signal = android.os.CancellationSignal()

    override fun onDestroy() {
        signal.cancel()
        super.onDestroy()
    }

    private fun confirmShortcut(a: String) {
        val prompt = android.hardware.biometrics.BiometricPrompt.Builder(this)
            .setTitle(quickNames.getValue(a))
            .setNegativeButton(tr("إلغاء", "Cancel"), mainExecutor) { _, _ -> finish() }
        if (Build.VERSION.SDK_INT >= 30) prompt.setAllowedAuthenticators(
            android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG)
        prompt.build().authenticate(signal, mainExecutor,
            object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: android.hardware.biometrics.BiometricPrompt.AuthenticationResult) {
                    if (!isFinishing && !isDestroyed) runCommand(if (a == "quarter") a else "panic")
                    finish()
                }
                override fun onAuthenticationError(code: Int, message: CharSequence) {
                    android.widget.Toast.makeText(this@Quick, message, android.widget.Toast.LENGTH_SHORT).show()
                    finish()
                }
            })
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val a = intent.action
        if (a != null && a in quickNames && intent.getStringExtra("token") == shortcutToken) {
            when {
                a == "settings" -> openMain()
                a == "quarter" || a == "securePanic" -> {
                    if (getSystemService(KeyguardManager::class.java).isDeviceLocked) return finish()
                    confirmShortcut(a)
                    return
                }
                a == "stop" || !getSystemService(KeyguardManager::class.java).isDeviceLocked -> runCommand(a)
            }
        }
        finish()
    }
}

class Inbox : NotificationListenerService() {
    companion object {
        val connected = MutableStateFlow<Inbox?>(null)
    }

    override fun onListenerConnected() {
        connected.value = this
    }

    override fun onListenerDisconnected() {
        connected.value = null
    }

    override fun onDestroy() {
        connected.value = null
        super.onDestroy()
    }

    fun entries() = runCatching {
        activeNotifications.orEmpty()
            .filter { it.packageName != packageName && it.isClearable && !it.isOngoing }
            .map { Triple(it.packageName, it.postTime, it.key) }
    }.getOrDefault(emptyList())
}
