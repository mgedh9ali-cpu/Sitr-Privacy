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

                            BackHandler(page != 0) { vm.page = if (page == 10) 0 else 10 }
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
                                        TextButton({ vm.page = if (page == 10) 0 else 10 }) { Text(tr("رجوع", "Back")) }
                                    }
                                    Text(
                                        if (page == 0) {
                                            if (hasFace) tr("سِتر (وجه)", "Sitr Face") else tr("سِتر", "Sitr Privacy")
                                        } else if (page == 10) advancedTitle() else titles()[page],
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
                                                0 -> Home(c, level, vm, revision)
                                                10 -> Advanced(c, vm)
                                                1 -> Editor(c)
                                                2 -> ProfilesPage(c)
                                                3 -> Scheduling(c, revision)
                                                4 -> Applications(c, revision)
                                                5 -> InboxPage(revision)
                                                6 -> Integration(c)
                                                7 -> Diagnostics(c, level, revision)
                                                8 -> Preferences(c)
                                                9 -> Vision(c.saving())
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

@Composable
fun Main.Home(c: Config, level: Int, vm: Hub, revision: Int) {
    // Reading revision triggers recomposition when returning from permission settings.
    @Suppress("UNUSED_EXPRESSION") revision
    val on = level > 0
    val hue = if (on) Color(0xff189969) else MaterialTheme.colorScheme.primary
    val running = level >= 0
    val toggleDesc = if (running) tr("إيقاف الخصوصية", "Turn privacy off") else tr("تشغيل الخصوصية", "Turn privacy on")

    Card(Modifier.fillMaxWidth(), colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(28.dp)) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                Modifier
                    .size(148.dp)
                    .clip(CircleShape)
                    .border(2.dp, Color(0xffD8AC51), CircleShape)
                    .background(hue.copy(alpha = if (on) .14f else .08f), CircleShape)
                    .semantics { contentDescription = toggleDesc }
                    .clickable(role = Role.Button) {
                        if (c.on("buzz")) {
                            window.decorView.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        }
                        if (running) runCommand("stop") else requestStart()
                    },
                contentAlignment = Alignment.Center
            ) {
                androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                    val inset = 3.dp.toPx()
                    drawArc(hue, -90f, 3.6f * (if (on && c.on("seal")) 100 else if (on) level else c.v(key("level"))), false,
                        topLeft = androidx.compose.ui.geometry.Offset(inset,inset),
                        size = androidx.compose.ui.geometry.Size(size.width-2*inset,size.height-2*inset),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(4.dp.toPx(), cap=androidx.compose.ui.graphics.StrokeCap.Round))
                }
                Icon(
                    painterResource(R.drawable.shield),
                    contentDescription = null,
                    modifier = Modifier.size(78.dp),
                    tint = hue
                )
            }
            Text(
                when {
                    on && c.on("seal") -> tr("الحجب نشط", "Blocking")
                    on -> tr("التأثير نشط", "Effect active") + " · $level%"
                    level == 0 -> tr("انتظار • بلا تأثير", "Standby • No effect")
                    else -> tr("متوقف", "Off")
                },
                style = MaterialTheme.typography.titleMedium,
                color = hue
            )
            Text(toggleDesc, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            Toggle(tr("حجب فعلي", "Solid block"), c.on("seal")) { set("seal", if (it) 1 else 0) }
            if (c.on("seal")) {
                Note(
                    tr(
                        "غطاء معتم يوقف النظر واللمس على المنطقة المغطاة. وضع القراءة يُبقي فتحة حقيقية. يختفي الحجب داخل سِتر ويعود عند المغادرة. الإيقاف من الزر العائم أو الإشعار.",
                        "An opaque cover blocks sight and touch. Reading mode keeps a real opening. The cover hides while Sitr is open and returns when you leave. Stop from the floating button or the notification."
                    )
                )
            } else {
                Spacer(Modifier.height(10.dp))
                Slide(tr("شدة الخصوصية", "Privacy strength"), c.v(key("level")).coerceAtLeast(1), 1..100) {
                    set(key("level"), it)
                }
            }
            if (!allowed()) Note(tr("اضغط الدرع واسمح بالظهور فوق التطبيقات. يبدأ التعتيم تلقائيًا عند العودة.",
                "Tap the shield and allow display over other apps. Dimming starts when you return."))
        }
    }
    Act(advancedTitle()) { vm.page = 10 }
}

@Composable
fun Main.Advanced(c: Config, vm: Hub) {
    val timerActive = untilMs.collectAsState().value > 0L
    LiveTimer()
    Choice(modeLabels(), c.v(key("mode"))) { set(key("mode"), it) }
    if (c.v(key("mode")) == 1) {
        Act(tr("حواف داكنة • وسط صافٍ", "Dark sides • clear center")) { change(focusPreset(1, horizontal())) }
    }
    Note(tr("اختر عادي لتعتيم كامل المساحة المتاحة. قد تحجب نوافذ النظام والتطبيقات المحمية الطبقة.",
        "Normal covers the available display. System windows and protected apps can hide overlays."))

    if (allowed()) {
        Button(
            { runCommand("panic") },
            Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
        ) {
            Icon(painterResource(R.drawable.shield), null, Modifier.size(22.dp))
            Text(tr("طوارئ • حجب كامل", "Emergency • Full block"), Modifier.padding(horizontal = 8.dp))
        }
    }

    if (Build.VERSION.SDK_INT >= 33 &&
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) {
        Act(tr("السماح بإشعار التحكم والإيقاف", "Allow control and stop notification")) {
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val ruleCount = c.keys.count { it.startsWith("pkg:") }
    val summaries = mapOf(
        1 to modeLabels().getOrElse(c.v(key("mode"))) { "" } + " · ${c.v(key("level"))}%",
        3 to when {
            timerActive -> tr("مؤقت نشط","Timer active")
            c.on("schedule") -> tr("مفعّلة", "Active")
            else -> tr("غير مفعّلة", "Off")
        },
        4 to if (ruleCount > 0) tr("$ruleCount تطبيقات", "$ruleCount apps") else tr("لا توجد قواعد", "No rules"),
        9 to if (hasFace) tr("اختياري · أمامي فقط", "Optional · front only") else ""
    )

    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
        Column {
            val visibleIndices = titles().indices.filter { it > 0 && (it != 9 || hasFace) }
            visibleIndices.forEachIndexed { pos, i ->
                if (i == 1 || i == 5) Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp)) { Label(if (i == 1) tr("التأثير والتشغيل","Display & automation") else tr("النظام والخصوصية","System & privacy")) }
                else if (pos > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                ListItem(
                    content = { Text(titles()[i]) },
                    supportingContent = summaries[i]?.takeIf { it.isNotEmpty() }?.let { { Text(it) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { vm.page = i },
                    trailingContent = {
                        Icon(
                            painterResource(R.drawable.ic_chevron_end),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                )
            }
        }
    }
}
