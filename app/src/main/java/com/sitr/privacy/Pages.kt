package com.sitr.privacy

import android.Manifest
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.StatusBarManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutManager
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Build
import android.os.Debug
import android.os.SystemClock
import android.provider.Settings
import android.text.format.DateFormat
import android.widget.ImageView
import androidx.core.net.toUri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Date

private data class AppEntry(val label: String, val pkg: String, val icon: Drawable)

@Composable
fun Main.Applications(c: Config, revision: Int) {
    @Suppress("UNUSED_EXPRESSION") revision
    Overlay()
    Note(
        tr(
            "وصول الاستخدام يتيح تقدير التطبيق الأمامي كل 8 ثوانٍ أثناء نشاط الشاشة. أحداث النوافذ أسرع وأقل استهلاكاً. قد يتأخر التبديل أو يخطئ مع النوافذ المتعددة. لا نحفظ تسلسل الاستخدام.",
            "Usage access estimates the foreground app every 8 seconds while the screen is on. Window events are faster and lighter. Switching may lag or be inaccurate in split screen. Usage order is not stored."
        )
    )
    val connected by WindowSignals.connected.collectAsState()
    Note(tr("اختياري: تستخدم خدمة إمكانية الوصول اسم حزمة النافذة عند تغيّرها بدل الاستطلاع. لا تقرأ الشاشة أو تنفّذ إيماءات. قد يخطئ الكشف في النوافذ المتعددة. يمكنك تعطيل الخدمة من إعدادات النظام.",
        "Optional accessibility service uses window package changes instead of polling. No screen reading or gestures. Multi-window detection can be inaccurate. Disable the service in system settings."))
    Toggle(tr("استخدام أحداث النوافذ", "Use window events"), c.on("events")) {
        set("events", if (it) 1 else 0)
        if (it && !connected) go(Settings.ACTION_ACCESSIBILITY_SETTINGS)
    }
    if (c.on("events") || connected) {
        Act(if (connected) tr("الخدمة متصلة • إدارة الإذن", "Connected • manage permission")
            else tr("تفعيل خدمة سِتر", "Enable Sitr service")) { go(Settings.ACTION_ACCESSIBILITY_SETTINGS) }
    }
    if (!usage() && !c.on("events")) {
        Act(tr("منح وصول الاستخدام", "Grant usage access")) {
            go(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        }
    } else if (usage() && allowed() && !c.saving() && c.keys.any { it.startsWith("pkg:") }) {
        Toggle(tr("تشغيل قواعد التطبيقات", "Run app rules"), c.on("auto") && Shade.instance != null) {
            if (it && Shade.instance == null) set("auto", 0)
            runCommand("auto")
        }
    }
    if (c.saving()) Note(tr("القواعد متوقفة لتوفير الطاقة", "Rules paused for power saving"))

    var search by remember { mutableStateOf("") }
    var selectedOnly by remember { mutableStateOf(false) }
    val selectedCount = c.keys.count { it.startsWith("pkg:") }

    Choice(
        listOf(
            tr("الكل", "All"),
            tr("المحددة ($selectedCount)", "Selected ($selectedCount)")
        ),
        if (selectedOnly) 1 else 0
    ) { selectedOnly = it == 1 }

    OutlinedTextField(
        value = search,
        onValueChange = { search = it },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        label = { Text(tr("بحث", "Search")) },
        trailingIcon = if (search.isNotEmpty()) {
            { TextButton({ search = "" }) { Text("×") } }
        } else null
    )

    var loading by remember { mutableStateOf(true) }
    val apps by produceState<List<AppEntry>>(emptyList()) {
        value = withContext(Dispatchers.IO) {
            packageManager.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
            )
                .distinctBy { it.activityInfo.packageName }
                .filter { it.activityInfo.packageName != packageName }
                .map {
                    AppEntry(
                        label = it.loadLabel(packageManager).toString(),
                        pkg = it.activityInfo.packageName,
                        icon = it.loadIcon(packageManager)
                    )
                }
                .sortedBy { it.label.lowercase() }
        }
        loading = false
    }

    var count by remember(search, selectedOnly) { mutableIntStateOf(20) }
    val results = remember(apps, search, selectedOnly, c) {
        apps.filter { entry ->
            (!selectedOnly || ("pkg:${entry.pkg}" in c)) &&
                (search.isBlank() || entry.label.contains(search, true) || entry.pkg.contains(search, true))
        }
    }

    if (loading) {
        Row(
            Modifier.padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Note(tr("جارٍ تحميل التطبيقات…", "Loading apps…"))
        }
    } else if (results.isEmpty()) {
        Note(tr("لا توجد تطبيقات مطابقة.", "No matching apps."))
    }

    results.take(count).forEach { entry ->
        val k = "pkg:${entry.pkg}"
        androidx.compose.runtime.key(k) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AndroidView(
                    factory = { ImageView(it).apply { setImageDrawable(entry.icon) } },
                    update = { it.setImageDrawable(entry.icon) },
                    modifier = Modifier.size(36.dp)
                )
                Spacer(Modifier.width(12.dp))
                Toggle(entry.label, k in c) {
                    if (it) set(k, 60) else change(emptyMap(), setOf(k))
                }
            }
            if (k in c) Slide(tr("القوة", "Strength"), c.v(k), 1..100) { set(k, it) }
        }
    }
    if (results.size > count) Act(tr("المزيد", "More")) { count += 20 }
}

@Composable
fun Main.InboxPage(revision: Int) {
    @Suppress("UNUSED_EXPRESSION") revision
    Label(tr("إخفاء المحتوى من النظام", "Hide previews in Android"))
    Note(
        tr(
            "اختر إخفاء المحتوى الحساس على شاشة القفل. في HyperOS جرّب الإعدادات ← التطبيقات ← قفل التطبيقات ← إخفاء محتوى الإشعارات. عطّل الإشعارات العائمة للتطبيقات الحساسة عند الحاجة.",
            "Hide sensitive content on the lock screen. On HyperOS try Settings › Apps › App lock › Hide notification content. Disable floating alerts for sensitive apps as needed."
        )
    )
    Act(tr("إعدادات الإشعارات", "Notification settings")) {
        if (Build.VERSION.SDK_INT >= 33) go(Settings.ACTION_ALL_APPS_NOTIFICATION_SETTINGS)
        else go(Settings.ACTION_APPLICATION_SETTINGS)
    }
    Act(tr("إعدادات الأمان", "Security settings")) {
        go(Settings.ACTION_SECURITY_SETTINGS)
    }
    HorizontalDivider()
    Label(tr("تأجيل اختياري", "Optional snooze"))
    Note(
        tr(
            "وصول الإشعارات يمنح الخدمة إمكانية الاطلاع عليها. يستخدم سِتر اسم الحزمة والوقت والمفتاح مؤقتاً دون قراءة نص الرسائل أو حفظه. التأجيل بعد الوصول ولا يمنع الظهور الأول.",
            "Notification access can expose notifications to the service. Sitr uses package, time and key in memory without reading or saving message text. Snoozing cannot prevent initial display."
        )
    )
    Act(tr("منح الوصول أو سحبه", "Grant or revoke access")) {
        go(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    }
    val listener by Inbox.connected.collectAsState()
    Note(
        if (listener != null) tr("الحالة: متصلة", "Status: Connected")
        else tr("الحالة: غير متصلة", "Status: Not connected")
    )
    listener?.let { service ->
        var listRev by remember { mutableIntStateOf(0) }
        val coroutineScope = rememberCoroutineScope()
        val labelCache = remember { mutableMapOf<String, String>() }
        val rows = remember(listRev, revision) { service.entries() }
        Act(tr("تحديث القائمة", "Refresh list")) { listRev++ }
        if (rows.isEmpty()) {
            Note(tr("لا توجد إشعارات قابلة للتأجيل حالياً.", "No clearable notifications right now."))
        }
        rows.forEach { (pkg, time, id) ->
            val appName = labelCache.getOrPut(pkg) {
                runCatching {
                    val info = packageManager.getApplicationInfo(pkg, 0)
                    packageManager.getApplicationLabel(info).toString()
                }.getOrDefault(pkg)
            }
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Note(
                        "$appName • " + DateFormat.getTimeFormat(this@InboxPage).format(Date(time))
                    )
                }
            }
            Act(tr("تأجيل 15 دقيقة", "Snooze 15 min")) {
                runCatching { service.snoozeNotification(id, 900_000L) }.onFailure(::report)
                coroutineScope.launch {
                    delay(350L)
                    listRev++
                }
            }
        }
    }
}

@Composable
fun Main.Integration(c: Config) {
    Note(
        tr(
            "اسحب لوحة التحكم وافتح تحرير، ثم اسحب بلاطة سِتر إلى الأعلى. في شاومي افتح مركز التحكم من اليمين. الضغط المطوّل يفتح الإعدادات حيث يدعم النظام ذلك.",
            "Open Quick Settings › Edit and drag a Sitr tile up. On Xiaomi pull from the right. Long press opens settings where supported."
        )
    )
    if (Build.VERSION.SDK_INT >= 33) {
        Label(tr("زر الخصوصية السريع", "Quick privacy toggle"))
        tiles.forEachIndexed { i, t ->
            val title = getString(labels[i])
            Act(tr("إضافة إلى لوحة التحكم • ", "Add tile • ") + title) {
                getSystemService(StatusBarManager::class.java).requestAddTileService(
                    ComponentName(this, t),
                    title,
                    Icon.createWithResource(this, R.drawable.shield),
                    mainExecutor
                ) {
                    toast(
                        when (it) {
                            1 -> tr("موجودة", "Already added")
                            2 -> tr("أضيفت", "Added")
                            else -> tr("استخدم التحرير اليدوي", "Use manual editing")
                        }
                    )
                }
            }
        }
    }
    Label(tr("الويدجت", "Widgets"))
    Toggle(tr("ملفات العمل والمنزل والليل في ويدجت 4×1", "Work, home and night on 4×1 widget"), c.on("profilePanel")) {
        set("profilePanel", if (it) 1 else 0)
        sync()
    }
    val aw = AppWidgetManager.getInstance(this)
    if (aw.isRequestPinAppWidgetSupported) {
        widgets.forEachIndexed { i, w ->
            Act(tr("تثبيت ويدجت ", "Pin widget ") + listOf("1×1", "2×1", "4×1")[i]) {
                aw.requestPinAppWidget(ComponentName(this, w), null, null)
            }
        }
    } else {
        Note(tr("استخدم قائمة الويدجت في الشاشة الرئيسية", "Use the launcher widget picker"))
    }
    Label(tr("الاختصارات", "Shortcuts"))
    Note(tr("يتطلب اختصارا 15 دقيقة والطوارئ تحققًا بيومتريًا يحدده الجهاز. زر الطوارئ داخل التطبيق فوري.",
        "The 15-minute and protected emergency shortcuts require device biometrics. In-app emergency is immediate."))
    val shortcuts = getSystemService(ShortcutManager::class.java)
    if (shortcuts.isRequestPinShortcutSupported) {
        quickNames.forEach { (a, s) ->
            Act(tr("تثبيت اختصار • ", "Pin shortcut • ") + s) {
                shortcuts.requestPinShortcut(quick(a), null)
            }
        }
    }
}

@Composable
fun Main.Preferences(c: Config) {
    fun flip(k: String, b: Boolean) = set(k, if (b) 1 else 0)
    var confirmDefaults by remember { mutableStateOf(false) }

    if (confirmDefaults) {
        AlertDialog(
            onDismissRequest = { confirmDefaults = false },
            title = { Text(tr("استعادة الافتراضيات", "Restore defaults")) },
            text = {
                Text(
                    tr(
                        "سيتم إيقاف التشغيل وحذف كل التخصيصات وقواعد التطبيقات (يبقى خيار القفل كما هو).",
                        "This stops the service and clears all customizations and app rules (settings lock stays unchanged)."
                    )
                )
            },
            confirmButton = {
                TextButton({
                    runCommand("stop")
                    change(emptyMap(), config.value.keys - "lock")
                    confirmDefaults = false
                    toast(tr("استُعيدت الافتراضيات", "Defaults restored"))
                }) { Text(tr("استعادة", "Restore")) }
            },
            dismissButton = {
                TextButton({ confirmDefaults = false }) { Text(tr("إلغاء", "Cancel")) }
            }
        )
    }

    Label(tr("المظهر واللغة", "Appearance & language"))
    Choice(
        listOf(tr("النظام", "System"), tr("فاتح", "Light"), tr("داكن", "Dark"), "AMOLED"),
        c.v("theme")
    ) { set("theme", it) }
    if (Build.VERSION.SDK_INT >= 31) {
        Toggle(tr("ألوان النظام", "Dynamic colors"), c.on("dynamic")) { flip("dynamic", it) }
    }
    Label("اللغة  /  Language")
    Choice(listOf(tr("النظام", "System"), "العربية", "English"), c.v("language")) {
        set("language", it)
        shortcuts()
        sync()
    }
    if (Build.VERSION.SDK_INT >= 33) {
        Act(tr("لغة التطبيق في إعدادات النظام", "System app language")) {
            set("language", 0)
            go(Settings.ACTION_APP_LOCALE_SETTINGS, "package:$packageName".toUri())
        }
    }
    Toggle(tr("اهتزاز التبديل", "Haptic toggle"), c.on("buzz")) { flip("buzz", it) }
    Toggle(
        tr("قفل الإعدادات ببصمة أو قفل الجهاز", "Lock settings with biometrics or device credentials"),
        c.on("lock")
    ) { if (it) unlock(true) else set("lock", 0) }

    Label(tr("الطاقة", "Power"))
    Toggle(tr("توفير الطاقة", "Power saver"), c.on("save")) { flip("save", it) }
    Note(
        tr(
            "يوقف الاستطلاع وحساس الضوء والكاميرا والزر العائم الاختياري. الحجب الفعلي يبقى غطاءً ثابتاً مع زر إيقاف. يتبع توفير النظام أيضاً.",
            "Stops polling, the light sensor, the camera and the optional floating button. Solid block stays a static cover with its stop button. System power saver also applies."
        )
    )
    Toggle(tr("ظهور تدريجي • 0.8 ثانية", "Fade in • 0.8 s"), c.on("fade")) { flip("fade", it) }
    Toggle(tr("استئناف بعد فتح الشاشة", "Resume after unlock"), c.on("resume")) { flip("resume", it) }
    if (getSystemService(SensorManager::class.java).getDefaultSensor(Sensor.TYPE_LIGHT) != null) {
        Toggle(tr("القراءة الذكية • حسب الإضاءة", "Smart reading • adaptive strength"), c.on("smart")) { flip("smart", it) }
        if (c.on("smart")) Note(tr("تتدرّج القوة من 15 إلى 80 حسب الضوء أثناء التشغيل اليدوي. يتوقف الحسّاس في وضع التوفير.",
            "Manual sessions adapt from 15 to 80 with ambient light. Power saving stops the sensor."))
        else Toggle(tr("خفض القوة للنصف في الظلام", "Halve effect in low light"), c.on("light")) { flip("light", it) }
    }
    Toggle(
        tr("زر عائم • اسحب للتحريك واضغط للإيقاف", "Floating control • drag to move, tap to stop"),
        c.on("float")
    ) { flip("float", it) }
    if (c.on("float")) {
        Slide(tr("الحجم", "Size"), c.v("size"), 32..80) { set("size", it) }
        Slide(tr("العتامة", "Opacity"), c.v("opacity"), 30..100) { set("opacity", it) }
    }
    if (listOf("xiaomi", "redmi", "poco").any { it.equals(Build.BRAND, true) || it.equals(Build.MANUFACTURER, true) }) {
        Label(tr("استمرار التشغيل على HyperOS", "Keep running on HyperOS"))
        Note(tr("إذا اختفى التعتيم، راجع إذن الظهور فوق التطبيقات وقيود البطارية في معلومات التطبيق. راجع التشغيل التلقائي في إعدادات الجهاز إذا كنت تستخدم الاستئناف بعد إعادة التشغيل. قد يزيد ذلك استهلاك الطاقة.",
            "If dimming stops, check display over other apps and battery restrictions in App info. Check autostart for boot recovery. This can increase power use."))
        Act(tr("معلومات تطبيق سِتر", "Sitr app info")) {
            go(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri())
        }
    }
    Act(tr("إعدادات البطارية", "Battery settings")) { go(Settings.ACTION_BATTERY_SAVER_SETTINGS) }

    Label(tr("نسخة محلية", "Local backup"))
    Note(
        tr(
            "اختر ملفاً محلياً. يشمل أسماء حزم التطبيقات المحددة. لا ينقل الأذونات أو القفل. يحل الاستيراد محل الإعدادات ويوقف الجلسة.",
            "Choose local storage. Includes selected package names. Permissions and lock are excluded. Import replaces settings and stops the session."
        )
    )
    Act(tr("تصدير", "Export")) { export.launch("Sitr.json") }
    Act(tr("استيراد", "Import")) { load.launch(arrayOf("application/json", "text/plain")) }
    Act(tr("استعادة الافتراضيات", "Restore defaults")) { confirmDefaults = true }
}

@Composable
fun Main.Diagnostics(c: Config, level: Int, revision: Int) {
    @Suppress("UNUSED_EXPRESSION") revision
    val lastElapsed by Shade.elapsedFlow.collectAsState()
    val remainingMs = rememberRemainingMs()

    Shade.instance?.let { service ->
        Text(tr("استعلامات الاستخدام في الجلسة • ", "Session usage queries • ") + service.usageQueries)
    }
    Label(tr("هذا الأسبوع", "This week"))
    Note(tr("اختياري: تُحفظ المدة الإجمالية وأوقات القواعد حسب اسم الحزمة محليًا. التعطيل يمسحها. لا نقيس وفورات البطارية.",
        "Optional local totals by package and dimming duration. Disabling clears them. Battery savings are not measured."))
    Toggle(tr("إحصائيات محلية", "Local statistics"), c.on("stats")) { set("stats", if (it) 1 else 0) }
    if (c.on("stats")) {
        val totals = weekly.snapshot()
        Text(tr("مدة التعتيم • ", "Dimmed • ") + formatRemaining(totals["total"] ?: 0L))
        totals.filterKeys { it != "total" }.entries.sortedByDescending { it.value }.take(3).forEach {
            Text(it.key + " • " + formatRemaining(it.value))
        }
    }
    val restricted = remember(revision) { getSystemService(android.app.ActivityManager::class.java).isBackgroundRestricted }
    Note(if (restricted) tr("النظام يقيّد عمل التطبيق في الخلفية", "System background restriction active")
        else tr("لا يُبلغ النظام عن تقييد الخلفية", "No background restriction reported by Android"))
    Label(Build.MANUFACTURER + " " + Build.MODEL + " • Android " + Build.VERSION.RELEASE)
    Note(
        if (hasFace) tr("الإصدار: Face (كاميرا أمامية اختيارية دون إنترنت)", "Edition: Face (optional offline front camera)")
        else tr("الإصدار: Core (بلا كاميرا وبلا إنترنت)", "Edition: Core (no camera, no internet)")
    )
    Text(
        when {
            level < 0 -> tr("الخدمة متوقفة", "Service stopped")
            level == 0 -> tr("انتظار", "Standby")
            else -> tr("طبقة مضافة • ", "Overlay attached • ") + "$level%"
        }
    )
    if (remainingMs > 0L) {
        Note(tr("الوقت المتبقي للمؤقت: ", "Timer remaining: ") + formatRemaining(remainingMs))
    }
    Note(tr("إضافة الطبقة لا تضمن ظهورها على كل نافذة.", "An attached overlay may still be hidden on protected windows."))

    val requestedPermissions = remember {
        runCatching {
            packageManager.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS)
                .requestedPermissions.orEmpty().toSet()
        }.getOrDefault(emptySet())
    }
    val hasInternet = Manifest.permission.INTERNET in requestedPermissions
    val hasCameraPerm = Manifest.permission.CAMERA in requestedPermissions
    Note(
        tr("تحقق الأذونات: ", "Permission check: ") +
            (if (!hasInternet) tr("بلا إنترنت ✓", "No INTERNET ✓") else tr("يتضمن INTERNET!", "Has INTERNET!")) +
            " · " +
            (if (!hasCameraPerm) tr("بلا كاميرا ✓", "No CAMERA ✓") else tr("صلاحية CAMERA اختيارية", "Optional CAMERA"))
    )

    var sample by remember { mutableStateOf("") }
    var seq by remember { mutableIntStateOf(0) }
    LaunchedEffect(seq) {
        withContext(Dispatchers.Default) {
            val before = android.os.Process.getElapsedCpuTime()
            val start = SystemClock.elapsedRealtime()
            delay(2000)
            val cpu = android.os.Process.getElapsedCpuTime() - before
            val wall = SystemClock.elapsedRealtime() - start
            sample = "CPU $cpu ms / $wall ms • PSS ${Debug.getPss() / 1024} MiB"
        }
    }
    Text(sample.ifEmpty { tr("جارٍ القياس…", "Sampling…") })
    if (lastElapsed > 0) Note(tr("آخر تحديث للخدمة", "Last service update") + " • $lastElapsed μs")
    Act(tr("قياس جديد لثانيتين", "Sample for two seconds")) {
        sample = ""
        seq++
    }

    val ok = tr("مدعومة", "Supported")
    val grant = tr("تحتاج صلاحية", "Permission needed")
    val manual = tr("تحتاج إعداداً يدوياً", "Manual setup")
    val no = tr("غير مدعومة على هذا الجهاز", "Unsupported on this device")
    val overlayState = if (allowed()) ok
    else if (Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).resolveActivity(packageManager) != null) grant
    else manual
    val nm = getSystemService(NotificationManager::class.java)
    val items = listOf(
        tr("التعتيم", "Overlay") to overlayState,
        tr("الستارة", "Curtain") to overlayState,
        tr("الطوارئ", "Emergency") to overlayState,
        titles()[1] to ok,
        titles()[2] to ok,
        titles()[3] to if (allowed()) manual else overlayState,
        titles()[4] to if (usage()) overlayState else grant,
        titles()[5] to manual,
        tr("التأجيل", "Snooze") to if (nm.isNotificationListenerAccessGranted(ComponentName(this, Inbox::class.java))) ok else grant,
        tr("إشعار التحكم", "Control notification") to if (nm.areNotificationsEnabled()) ok else grant,
        tr("زر الخصوصية", "Privacy tile") to manual,
        tr("الويدجت", "Widgets") to if (packageManager.hasSystemFeature(PackageManager.FEATURE_APP_WIDGETS)) manual else no,
        tr("قفل الإعدادات", "Settings lock") to if (getSystemService(KeyguardManager::class.java).isDeviceSecure) ok else manual,
        tr("الضوء", "Light sensor") to if (packageManager.hasSystemFeature(PackageManager.FEATURE_SENSOR_LIGHT)) ok else no,
        tr("توفير الطاقة", "Power saver") to ok,
        titles()[9] to when {
            !packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FRONT) -> no
            !hasFace -> manual
            checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED -> grant
            else -> ok
        }
    )
    items.forEach { (s, r) ->
        HorizontalDivider()
        Text(s)
        Note(r)
    }
    if (!hasFace) {
        Note(tr("يتطلب تنبيه الوجه النسخة الاختيارية المنفصلة.", "Face alert requires the separate optional edition."))
    }
    Overlay()
}
