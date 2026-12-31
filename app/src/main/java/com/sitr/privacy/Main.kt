package com.sitr.privacy

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.animation.AnimatedContent
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import kotlin.math.roundToInt

class Hub : ViewModel() {
    val settings: StateFlow<Config> = config
    val current: StateFlow<Int> = status
    var page by mutableIntStateOf(0)
}

class Main : ComponentActivity() {
    var authenticated by mutableStateOf(false)
    var revision by mutableIntStateOf(0)
    private var cancel: CancellationSignal? = null
    private var pendingImport by mutableStateOf<Config?>(null)
    private var confirmImportDialog by mutableStateOf(false)

    val export = registerForActivityResult(CreateDocument("application/json")) { uri ->
        if (uri == null) return@registerForActivityResult
        val snapshot = config.value.exported().json()
        lifecycleScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    requireNotNull(contentResolver.openOutputStream(uri, "wt"))
                        .bufferedWriter(StandardCharsets.UTF_8)
                        .use { it.write(snapshot) }
                }
                toast(tr("تم الحفظ", "Saved"))
            }.onFailure(::report)
        }
    }

    val load = registerForActivityResult(OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            runCatching {
                val parsed = withContext(Dispatchers.IO) {
                    val bytes = requireNotNull(contentResolver.openInputStream(uri)).use { input ->
                        val buffer = ByteArray(131_073)
                        var count = 0
                        while (count < buffer.size) {
                            val n = input.read(buffer, count, buffer.size - count)
                            if (n < 0) break
                            count += n
                        }
                        require(count < buffer.size) { "File too large" }
                        buffer.copyOf(count)
                    }
                    val decoded = StandardCharsets.UTF_8.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(bytes))
                        .toString()
                    parse(decoded, true)
                }
                pendingImport = parsed
                if (!config.value.on("lock") || authenticated) {
                    confirmImportDialog = true
                }
            }.onFailure(::report)
        }
    }

    fun applyImport() {
        val incoming = pendingImport ?: return
        val lock = config.value.v("lock")
        runCommand("stop")
        change(incoming + ("lock" to lock), config.value.keys)
        pendingImport = null
        confirmImportDialog = false
        toast(tr("استُوردت الإعدادات والتشغيل متوقف", "Imported with automation off"))
    }

    fun discardImport() {
        pendingImport = null
        confirmImportDialog = false
    }

    val notifications = registerForActivityResult(RequestPermission()) { revision++ }

    fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    fun go(action: String, data: Uri? = null) {
        runCatching { startActivity(Intent(action, data)) }
            .onFailure { startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }

    fun unlock(enable: Boolean = false) {
        val signal = CancellationSignal()
        cancel = signal
        val builder = BiometricPrompt.Builder(this)
            .setTitle(tr("فتح إعدادات سِتر", "Unlock Sitr settings"))
        if (Build.VERSION.SDK_INT >= 30) {
            builder.setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
        } else {
            @Suppress("DEPRECATION")
            builder.setDeviceCredentialAllowed(true)
        }
        builder.build().authenticate(
            signal,
            mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    authenticated = true
                    if (enable) set("lock", 1)
                    if (pendingImport != null) confirmImportDialog = true
                }

                override fun onAuthenticationError(code: Int, msg: CharSequence) {
                    toast(msg.toString())
                }
            }
        )
    }

    override fun onStop() {
        authenticated = false
        settingsOpen = false
        super.onStop()
        Shade.instance?.refresh()
    }

    override fun onDestroy() {
        cancel?.cancel()
        super.onDestroy()
    }

    private var startAfterGrant = false

    fun requestStart() {
        if (allowed()) runCommand("toggle")
        else {
            startAfterGrant = true
            go(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:$packageName".toUri())
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("startAfterGrant", startAfterGrant)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        settingsOpen = true
        super.onResume()
        Shade.instance?.refresh()
        if (startAfterGrant) {
            startAfterGrant = false
            if (allowed() && Shade.instance == null) runCommand("start")
        }
        shortcuts()
        revision++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startAfterGrant = savedInstanceState?.getBoolean("startAfterGrant") == true
        enableEdgeToEdge()
        setContent {
            val vm: Hub = viewModel()
            val c by vm.settings.collectAsState()
            val level by vm.current.collectAsState()
            val err by error.collectAsState()
            val dark = when (c.v("theme")) {
                0 -> isSystemInDarkTheme()
                1 -> false
                else -> true
            }
            val scheme = when {
                Build.VERSION.SDK_INT >= 31 && c.on("dynamic") ->
                    if (dark) dynamicDarkColorScheme(this) else dynamicLightColorScheme(this)
                dark -> darkColorScheme(
                    primary = Color(0xff75b8ff),
                    background = if (c.v("theme") == 3) Color.Black else Color(0xff090b0e),
                    surface = if (c.v("theme") == 3) Color(0xff0b0d10) else Color(0xff15191f),
                    onBackground = Color(0xfff5f7fa)
                )
                else -> lightColorScheme(
                    primary = Color(0xff1658b4), surface = Color.White, surfaceContainer = Color.White,
                    background = Color(0xfff5f6f8)
                )
            }
            val isArabic = when (c.v("language")) {
                1 -> true
                2 -> false
                else -> arabic()
            }
            key(c.v("language")) {
                CompositionLocalProvider(
                    LocalLayoutDirection provides if (isArabic) LayoutDirection.Rtl else LayoutDirection.Ltr
                ) {
                    MaterialTheme(colorScheme = scheme) {
                        Surface(Modifier.fillMaxSize(), color = scheme.background) {
                            val page = vm.page
                            SideEffect {
                                val controller = WindowCompat.getInsetsController(window, window.decorView)
                                controller.isAppearanceLightStatusBars = !dark
                                controller.isAppearanceLightNavigationBars = !dark
                                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                            }

                            if (confirmImportDialog && pendingImport != null && (!c.on("lock") || authenticated)) {
                                val incomingCount = pendingImport!!.size
                                AlertDialog(
                                    onDismissRequest = { discardImport() },
                                    title = { Text(tr("تأكيد استيراد الإعدادات", "Confirm settings import")) },
                                    text = {
                                        Text(
                                            tr(
                                                "سيستبدل الملف ($incomingCount إعداداً) إعداداتك الحالية ويوقف التشغيل التلقائي واليدوي.",
                                                "This file ($incomingCount entries) will replace your current settings and stop active/scheduled automation."
                                            )
                                        )
                                    },
                                    confirmButton = {
                                        TextButton({ applyImport() }) { Text(tr("استيراد", "Import")) }
                                    },
                                    dismissButton = {
                                        TextButton({ discardImport() }) { Text(tr("إلغاء", "Cancel")) }
                                    }
                                )
                            }

                            BackHandler(page != 0) { vm.page = 0 }
                            Column(
                                Modifier
                                    .safeDrawingPadding()
                                    .imePadding()
                                    .padding(horizontal = 18.dp)
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (page != 0) {
                                        TextButton({ vm.page = 0 }) { Text(tr("رجوع", "Back")) }
                                    }
                                    Text(
                                        when (page) {
                                            1 -> notificationTitle()
                                            2 -> simpleSettingsTitle()
                                            else -> tr("سِتر", "Sitr Privacy")
                                        },
                                        Modifier.weight(1f),
                                        maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge
                                    )
                                    if ((page != 0 || (c.on("lock") && !authenticated)) && (level >= 0 || c.on("schedule"))) {
                                        TextButton({ runCommand("stop") }) {
                                            Text(tr("إيقاف الكل", "Stop all"), color = scheme.error)
                                        }
                                    }
                                }
                                if (err.isNotEmpty()) {
                                    TextButton({ error.value = "" }) {
                                        Text(tr("تعذرت العملية • ", "Operation failed • ") + err)
                                    }
                                }
                                if (c.on("lock") && !authenticated) {
                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(top = 24.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        if (pendingImport != null) {
                                            Note(
                                                tr(
                                                    "يوجد ملف إعدادات بانتظار المراجعة بعد فتح القفل.",
                                                    "A settings file is waiting for review after unlock."
                                                )
                                            )
                                        }
                                        Act(tr("فتح القفل", "Unlock")) { unlock() }
                                    }
                                } else {
                                    AnimatedContent(
                                        targetState = page,
                                        modifier = Modifier.weight(1f),
                                        transitionSpec = {
                                            (fadeIn() + androidx.compose.animation.slideInVertically { it / 20 }) togetherWith fadeOut()
                                        },
                                        label = "page"
                                    ) { activePage ->
                                        Column(
                                            Modifier
                                                .fillMaxSize()
                                                .verticalScroll(rememberScrollState()),
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            when (activePage) {
                                                1 -> NotificationPrivacy()
                                                2 -> SimpleSettings(c, revision)
                                                else -> Home(c, level, vm, revision)
                                            }
                                            Spacer(Modifier.height(24.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

fun advancedTitle() = tr("الإعدادات المتقدمة", "Advanced settings")

fun titles() = listOf(
    "",
    tr("مختبر التأثير والستارة", "Effect & curtain lab"),
    tr("ملفات الاستخدام", "Profiles"),
    tr("الجدولة والمؤقت", "Schedule & timer"),
    tr("حسب التطبيق", "App rules"),
    tr("خصوصية الإشعارات", "Notification privacy"),
    tr("الاختصارات والويدجت", "Tiles & widgets"),
    tr("التشخيص والتوافق", "Diagnostics & support"),
    tr("الإعدادات والطاقة", "Settings & power"),
    tr("تنبيه الوجه الإضافي", "Extra face alert")
)

fun modeLabels() = listOf(
    tr("عادي", "Normal"),
    tr("جانبي", "Edges"),
    tr("قراءة", "Reading"),
    tr("ليلي", "Night")
)

@Composable
fun Act(s: String, f: () -> Unit) {
    FilledTonalButton(f, Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) { Text(s) }
}

@Composable
fun Note(s: String) {
    Text(s, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun Label(s: String) {
    Text(s, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
fun Toggle(s: String, b: Boolean, f: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = b, role = Role.Switch, onValueChange = f)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(s, Modifier.weight(1f))
        Switch(checked = b, onCheckedChange = null)
    }
}

@Composable
fun Choice(items: List<String>, n: Int, f: (Int) -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items.forEachIndexed { i, s -> FilterChip(i == n, { f(i) }, { Text(s) }) }
    }
}

@Composable
fun Slide(s: String, n: Int, range: IntRange = 0..100, f: (Int) -> Unit) {
    Column {
        Text("$s  ·  $n")
        val slider = remember(range) {
            androidx.compose.material3.SliderState(n.toFloat(), trackRange = range.first.toFloat()..range.last.toFloat())
        }
        SideEffect { slider.value = n.toFloat() }
        Slider(slider, { slider.value = it; f(it.roundToInt().coerceIn(range.first, range.last)) })
    }
}

@Composable
fun rememberRemainingMs(): Long {
    val target by untilMs.collectAsState()
    var remaining by remember(target) {
        mutableLongStateOf(if (target > 0L) (target - System.currentTimeMillis()).coerceAtLeast(0L) else 0L)
    }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(target, owner) {
        if (target > 0L) owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) {
                val left = (target - System.currentTimeMillis()).coerceAtLeast(0L)
                remaining = left
                if (left == 0L) break
                delay(1000L)
            }
        }
    }
    return remaining
}

@Composable
fun TimerCard(remainingMs: Long) {
    if (remainingMs <= 0L) return
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                tr("مؤقت نشط · ", "Timer active · ") + formatRemaining(remainingMs),
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
            TextButton({ runCommand("extend") }) { Text(tr("+5 د", "+5m")) }
            TextButton({ runCommand("cancel_timer") }) { Text(tr("إلغاء المؤقت", "Clear timer")) }
        }
    }
}

@Composable
fun Main.Overlay() {
    if (!allowed()) {
        Note(
            tr(
                "يحتاج التعتيم إلى السماح بالظهور فوق التطبيقات. قد تحجبه نوافذ النظام والتطبيقات المحمية.",
                "Allow display over other apps for dimming. Protected apps and system windows may block it."
            )
        )
        Act(tr("السماح والتشغيل", "Allow and start")) { requestStart() }
    }
}

@Composable
private fun LiveTimer() { TimerCard(rememberRemainingMs()) }

fun screenTitle() = tr("حماية الشاشة", "Screen privacy")
fun notificationTitle() = tr("إخفاء الإشعارات", "Hide notification previews")
fun simpleSettingsTitle() = tr("الإعدادات", "Settings")
fun addTileTitle() = tr("إضافة زر إلى لوحة التحكم", "Add Quick Settings tile")

@Composable
fun Main.Home(c: Config, level: Int, vm: Hub, revision: Int) {
    // Returning from Android settings refreshes permission state.
    @Suppress("UNUSED_EXPRESSION") revision
    val running = level >= 0
    val active = level > 0
    val hue = if (active) Color(0xff189969) else MaterialTheme.colorScheme.primary
    Card(
        Modifier.fillMaxWidth(),
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(28.dp)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                Modifier.size(100.dp).background(hue.copy(alpha = .10f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(painterResource(R.drawable.shield), null, Modifier.size(58.dp), tint = hue)
            }
            Text(screenTitle(), style = MaterialTheme.typography.headlineSmall)
            Text(
                when {
                    running && c.on("seal") -> tr("الحجب جاهز عند مغادرة سِتر", "Block ready when you leave Sitr")
                    active -> tr("مفعّل · قوة التأثير $level%", "On · dimming $level%")
                    running -> tr("متوقف مؤقتًا", "Paused")
                    else -> tr("غير مفعّل", "Off")
                },
                color = hue,
                style = MaterialTheme.typography.bodyLarge
            )
            Button(
                onClick = { if (running) runCommand("stop") else requestStart() },
                modifier = Modifier.fillMaxWidth().height(56.dp),
                shape = RoundedCornerShape(16.dp)
            ) { Text(if (running) tr("إيقاف الحماية", "Turn off") else tr("تفعيل الحماية", "Turn on")) }
            if (!allowed()) Note(tr("يُطلب إذن الظهور فوق التطبيقات مرة واحدة.",
                "Overlay permission is needed once."))
        }
    }
    Act(notificationTitle()) { vm.page = 1 }
    Act(addTileTitle()) { addPrivacyTile() }
    Act(simpleSettingsTitle()) { vm.page = 2 }
}

private fun Main.addPrivacyTile() {
    val fallback = tr("افتح تحرير لوحة التحكم وأضف زر حماية الشاشة.",
        "Edit Quick Settings and add the Screen privacy tile.")
    if (Build.VERSION.SDK_INT < 33) { toast(fallback); return }
    runCatching {
        getSystemService(android.app.StatusBarManager::class.java).requestAddTileService(
            android.content.ComponentName(this, PrivacyTile::class.java),
            getString(R.string.t0),
            android.graphics.drawable.Icon.createWithResource(this, R.drawable.shield),
            mainExecutor
        ) { result ->
            toast(when (result) {
                1 -> tr("الزر موجود بالفعل", "Tile already added")
                2 -> tr("تمت إضافة الزر", "Tile added")
                else -> fallback
            })
        }
    }.onFailure { toast(fallback) }
}

@Composable
fun Main.NotificationPrivacy() {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(tr("إخفاء المعاينات من الهاتف", "Hide previews in Android"),
                style = MaterialTheme.typography.titleMedium)
            Note(tr("تحكم في الإشعارات من إعدادات النظام؛ لا يحتاج سِتر إلى قراءة رسائلك.",
                "Control notifications in Android settings; Sitr does not need to read messages."))
            Label(tr("شاشة القفل", "Lock screen"))
            Note(tr("الإعدادات ← الإشعارات وشريط الحالة أو مركز التحكم ← شاشة القفل ← إخفاء المحتوى أو عدم إظهار الإشعارات.",
                "Settings › Notifications › Lock screen › Hide sensitive content or turn off lock-screen notifications."))
            Label(tr("أثناء استخدام الهاتف", "While using the phone"))
            Note(tr("أوقف الإشعارات العائمة للتطبيقات الحساسة. على شاومي يمكنك أيضًا استخدام قفل التطبيقات لإخفاء محتواها.",
                "Turn off floating notification banners for sensitive apps. On Xiaomi, App lock can also hide their content."))
            Act(tr("فتح إعدادات الهاتف", "Open phone settings")) {
                // Xiaomi needs the global notification/control center page; use generic Settings
                // rather than an undocumented OEM intent that may fail on HyperOS versions.
                val maker = Build.MANUFACTURER.lowercase(java.util.Locale.ROOT)
                if (maker in setOf("xiaomi", "redmi", "poco") || Build.VERSION.SDK_INT < 33) {
                    go(Settings.ACTION_SETTINGS)
                } else go(Settings.ACTION_ALL_APPS_NOTIFICATION_SETTINGS)
            }
        }
    }
}

@Composable
fun Main.SimpleSettings(c: Config, revision: Int) {
    @Suppress("UNUSED_EXPRESSION") revision
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Toggle(tr("حجب كامل", "Solid block"), c.on("seal")) { set("seal", if (it) 1 else 0) }
            if (c.on("seal")) {
                Note(tr("يحجب كامل المساحة المتاحة ويمنع رؤيتها ولمسها عند مغادرة سِتر. استخدم زر الإيقاف الظاهر أو لوحة التحكم للعودة.",
                    "Blocks sight and touch across the available display when you leave Sitr. Use the visible Stop button or Quick Settings to return."))
            } else {
                Slide(tr("قوة التعتيم", "Dimming strength"), simpleLevel(c), 1..100) { level ->
                    change(mapOf("level" to level, "h.level" to level))
                }
                Note(tr("يُعتم كامل مساحة الشاشة المتاحة. القوة ليست نسبة حماية، ولا يغيّر التطبيق زاوية الرؤية الفعلية.",
                    "Dims the available display. Strength is not a privacy rating and does not change the physical viewing angle."))
            }
        }
    }
    if (Build.VERSION.SDK_INT >= 33 &&
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) {
        Act(tr("السماح بإشعار الإيقاف", "Allow stop notification")) {
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    if (c.on("lock")) {
        Toggle(tr("قفل إعدادات سِتر", "Lock Sitr settings"), true) { if (!it) set("lock", 0) }
    }
}
