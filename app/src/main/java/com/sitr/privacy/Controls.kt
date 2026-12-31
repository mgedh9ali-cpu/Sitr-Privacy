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

val tiles = listOf(PrivacyTile::class.java)
val labels = listOf(R.string.t0)
val widgets = listOf(Mini::class.java, Pair::class.java, Wide::class.java)
val activeTiles = mutableSetOf<PrivacyTile>()

class PrivacyTile : TileService() {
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
        val enabled = status.value >= 0
        qsTile?.apply {
            state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            subtitle = when {
                !enabled || status.value <= 0 -> null
                config.value.on("seal") -> tr("حجب", "Block")
                else -> "${status.value}%"
            }
            updateTile()
        }
    }

    override fun onClick() {
        if (isLocked) unlockAndRun { execute() } else execute()
    }

    private fun execute() {
        if (!allowed()) {
            launchAndCollapse(Intent(this, Main::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else {
            runCommand("toggle")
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
    widgets.forEach { w ->
        val ids = m.getAppWidgetIds(ComponentName(app, w))
        if (ids.isEmpty()) return@forEach
        val view = RemoteViews(app.packageName, R.layout.widget)
        val active = status.value >= 0
        view.setTextViewText(R.id.power, if (active) tr("إيقاف الحماية", "Turn off") else tr("تفعيل الحماية", "Turn on"))
        view.setContentDescription(R.id.power, if (active) tr("إيقاف حماية الشاشة", "Turn off screen privacy") else tr("تفعيل حماية الشاشة", "Turn on screen privacy"))
        view.setTextColor(R.id.power, if (active) 0xFF35C98B.toInt() else 0xFF75B8FF.toInt())
        view.setOnClickPendingIntent(R.id.power, action("toggle"))
        listOf(R.id.down, R.id.up, R.id.mode).forEach { view.setViewVisibility(it, View.GONE) }
        m.updateAppWidget(ids, view)
    }
}

val quickNames
    get() = mapOf("toggle" to tr("حماية الشاشة", "Screen privacy"))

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
    val lang = if (arabic()) "ar15" else "en15"
    val lastLang = shortcutPrefs.getString("lang", null)
    if (lastLang == lang) return
    runCatching {
        if (!manager.isRateLimitingActive) {
            val obsolete = manager.pinnedShortcuts.map { it.id }.filterNot { it in quickNames }
            if (obsolete.isNotEmpty()) manager.disableShortcuts(obsolete)
            manager.dynamicShortcuts = quickNames.keys.take(manager.maxShortcutCountPerActivity).map(::quick)
            shortcutPrefs.edit { putString("lang", lang) }
        }
    }.onFailure(::report)
}

class Quick : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val a = intent.action
        if (a == "toggle" && intent.getStringExtra("token") == shortcutToken &&
            !getSystemService(KeyguardManager::class.java).isDeviceLocked) runCommand(a)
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
