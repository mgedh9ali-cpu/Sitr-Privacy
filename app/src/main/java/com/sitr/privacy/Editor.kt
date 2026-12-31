package com.sitr.privacy

import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import java.util.Locale

@Composable
fun Main.Editor(c: Config) {
    var h by remember { mutableStateOf(horizontal()) }
    var confirmReset by remember { mutableStateOf(false) }

    Choice(listOf(tr("عمودي", "Portrait"), tr("أفقي", "Landscape")), if (h) 1 else 0) { h = it == 1 }
    val prefix = if (h) "h." else ""
    val v = c.visualAt(h)
    var compare by remember { mutableStateOf(false) }
    var draft by remember(h) { mutableStateOf<Config>(emptyMap()) }
    val view = v + draft

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(tr("استعادة الافتراضيات", "Reset orientation")) },
            text = {
                Text(
                    tr(
                        "سيتم مسح تعديلات هذا الاتجاه والعودة للقيم الافتراضية.",
                        "This resets all visual settings for the selected orientation."
                    )
                )
            },
            confirmButton = {
                TextButton({
                    change(emptyMap(), visual.map { prefix + it }.toSet())
                    confirmReset = false
                    toast(tr("استُعيدت الافتراضيات", "Defaults restored"))
                }) { Text(tr("استعادة", "Reset")) }
            },
            dismissButton = {
                TextButton({ confirmReset = false }) { Text(tr("إلغاء", "Cancel")) }
            }
        )
    }

    Box(
        Modifier
            .fillMaxWidth()
            .height(if (h) 155.dp else 228.dp)
            .clip(RoundedCornerShape(18.dp))
            .clipToBounds()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            .background(Color(0xffe6edfa))
            .pointerInput(h, v.v("mode")) {
                if (v.v("mode") == 2) {
                    detectDragGestures(
                        onDragEnd = {
                            if (draft.isNotEmpty()) change(draft.mapKeys { prefix + it.key })
                            draft = emptyMap()
                        },
                        onDragCancel = { draft = emptyMap() }
                    ) { changeEvent, _ ->
                        if (size.width > 0 && size.height > 0) {
                            draft = mapOf(
                                "x" to (changeEvent.position.x * 100 / size.width).toInt().coerceIn(0, 100),
                                "y" to (changeEvent.position.y * 100 / size.height).toInt().coerceIn(0, 100)
                            )
                        }
                    }
                }
            }
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceEvenly
        ) {
            Text(tr("اجتماع الفريق", "Team meeting"), color = Color.Black, style = MaterialTheme.typography.titleLarge)
            repeat(4) {
                Text(tr("ملاحظة خاصة • الساعة 10:30", "Private note • 10:30 AM"), color = Color.DarkGray)
            }
        }
        AndroidView({ Filter(it) }, Modifier.matchParentSize()) {
            it.style = view
            it.alpha = when {
                compare -> 0f
                c.on("seal") -> 1f
                else -> strength(view.v("level"), cap(), view.on("boost"))
            }
        }
    }

    Toggle(tr("مقارنة بلا تأثير", "Compare original"), compare) { compare = it }
    Note(
        tr(
            "هذه معاينة محلية. أوقف الخدمة قبل التعديل لتجنب تراكب التأثيرين. تسري التغييرات مباشرة عند التشغيل.",
            "Local preview. Stop the service to avoid double dimming. Changes apply live when active."
        )
    )
    if (Shade.instance != null) {
        Act(tr("إيقاف الطبقة للمعاينة", "Stop overlay to preview")) { runCommand("stop") }
    }

    @Composable
    fun adjust(k: String, title: String) {
        Slide(title, view.v(k), rules.getValue(k)) { set(prefix + k, it) }
    }

    adjust("level", tr("قوة التعتيم", "Dimming strength"))
    Toggle(tr("تعتيم معزّز", "Extra dimming"), v.on("boost")) { set(prefix + "boost", if (it) 1 else 0) }
    Label(tr("إعدادات سريعة لهذا الاتجاه", "Quick presets for this orientation"))
    Note(tr("يستبدل الاختيار إعدادات التأثير لهذا الاتجاه فقط.", "Replaces this orientation’s effect settings."))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        listOf(tr("شاشة داكنة", "Dark"), tr("حواف قوية", "Edges"), tr("سطر واحد", "Line")).forEachIndexed { i, title ->
            TextButton({ change(focusPreset(i, h)) }) { Text(title) }
        }
    }
    Choice(modeLabels(), v.v("mode")) { set(prefix + "mode", it) }

    if (v.v("mode") == 2) {
        Note(
            tr(
                "اسحب الفتحة في المعاينة. يمكن تحريكها أثناء التشغيل بالزر العائم.",
                "Drag the opening here or move the floating button while active."
            )
        )
        Choice(
            listOf(tr("مستدير", "Rounded"), tr("بيضاوي", "Oval"), tr("مستطيل", "Rectangle")),
            v.v("shape")
        ) { set(prefix + "shape", it) }
        adjust("width", tr("العرض", "Width"))
        adjust("height", tr("الارتفاع", "Height"))
        adjust("x", tr("أفقي", "X"))
        adjust("y", tr("رأسي", "Y"))
    }

    if (v.v("mode") == 1) {
        adjust("edge", tr("عرض الحواف", "Edge width"))
        adjust("soft", tr("النعومة", "Softness"))
        adjust("left", tr("يسار", "Left"))
        adjust("right", tr("يمين", "Right"))
        adjust("top", tr("أعلى", "Top"))
        adjust("bottom", tr("أسفل", "Bottom"))
    }

    Label(tr("لون الطبقة", "Overlay tint"))
    val palette = listOf(0, 0x060809, 0x252936, 0x071a40, 0x072e1c, 0x402013, 0x754509, v.v("favorite"))
    val color = v.v("color")
    val hex = String.format(Locale.US, "#%06X", color and 0xffffff)
    Choice(
        listOf(
            "AMOLED", tr("أسود", "Black"), tr("رمادي", "Gray"), tr("أزرق", "Blue"),
            tr("أخضر", "Green"), tr("بني", "Brown"), tr("كهرماني", "Amber"), tr("المفضّل", "Favorite")
        ),
        palette.indexOf(color)
    ) { set(prefix + "color", palette[it]) }
    Box(
        Modifier
            .fillMaxWidth()
            .height(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(color or -0x1000000))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
            .semantics { contentDescription = hex }
    )
    Note(hex)
    listOf("R", "G", "B").forEachIndexed { i, k ->
        val shift = 16 - 8 * i
        Slide(k, (color shr shift) and 255, 0..255) {
            set(prefix + "color", (color and (255 shl shift).inv()) or (it shl shift))
        }
    }
    adjust("warm", tr("الدفء", "Warmth"))
    Act(tr("حفظ اللون المفضل", "Save favorite color")) {
        set(prefix + "favorite", color)
        toast(tr("حُفظ اللون المفضل", "Favorite color saved"))
    }
    Act(tr("استعادة افتراضيات هذا الاتجاه", "Reset this orientation")) { confirmReset = true }
}

@Composable
fun Main.ProfilesPage(c: Config) {
    Note(
        tr(
            "يحفظ كل ملف إعدادات الاتجاهين. تطبيق الملف يغيّر التأثير دون بدء الخدمة.",
            "Each profile stores both orientations. Applying one does not start the service."
        )
    )
    val names = listOf(
        tr("العمل", "Work"), tr("المنزل", "Home"), tr("المواصلات", "Transit"),
        tr("الاجتماعات", "Meetings"), tr("الليل", "Night"), tr("عام", "Public")
    )
    names.forEachIndexed { i, n ->
        val prefix = "p$i."
        val values = c.profile(i)
        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val modeName = modeLabels().getOrElse(values.v(key("mode"))) { "" }
                Label("$n  ·  ${values.v(key("level"))}%  ·  $modeName")
                Row {
                    TextButton({
                        change(values)
                        toast(tr("طُبّق الملف: ", "Applied: ") + n)
                    }) { Text(tr("تطبيق", "Apply")) }
                    TextButton({
                        change(values.keys.associate { "$prefix$it" to c.v(it) })
                        toast(tr("حُفظت الإعدادات في: ", "Saved to: ") + n)
                    }) { Text(tr("حفظ الحالي", "Save current")) }
                    if (c.containsKey(prefix + "level")) {
                        TextButton({
                            change(emptyMap(), c.keys.filter { it.startsWith(prefix) }.toSet())
                            toast(tr("أُعيد ضبط: ", "Reset: ") + n)
                        }) { Text(tr("مسح", "Reset")) }
                    }
                }
            }
        }
    }
}

@Composable
fun Main.Scheduling(c: Config, revision: Int) {
    @Suppress("UNUSED_EXPRESSION") revision
    Overlay()
    TimerCard(rememberRemainingMs())

    Label(tr("مؤقت بالدقائق", "Timer in minutes"))
    val times = listOf(5, 10, 15, 30, 60)
    Choice(times.map { it.toString() }, times.indexOf(c.v("duration"))) { set("duration", times[it]) }
    Slide(tr("مدة مخصصة", "Custom duration"), c.v("duration"), 1..1440) { set("duration", it) }
    if (allowed()) Act(tr("تشغيل مؤقت", "Start timed session")) { runCommand("timer") }

    Label(tr("جدول العمل الأسبوعي", "Weekly work schedule"))
    Toggle(tr("تضمين فترة العمل", "Include work period"), !c.on("skipWork")) {
        set("skipWork", if (it) 0 else 1)
        runCommand("clock")
    }
    Note(
        tr(
            "قد يؤخر النظام الموعد أو يطلب نقرة عبر الإشعار. الإيقاف الشامل يلغي الجدول. أيام الأسبوع تبدأ بالاثنين.",
            "Android may delay alarms or require a notification tap. Stop all cancels scheduling. Week begins on Monday."
        )
    )
    listOf("start", "end").forEach { k ->
        val n = c.v(k)
        Act((if (k == "start") tr("من", "From") else tr("إلى", "To")) + String.format(Locale.US, "  %02d:%02d", n / 60, n % 60)) {
            TimePickerDialog(
                this,
                { _, hour, minute ->
                    val other = c.v(if (k == "start") "end" else "start")
                    if (hour * 60 + minute != other) {
                        set(k, hour * 60 + minute)
                        runCommand("clock")
                    } else {
                        toast(tr("وقت البداية والنهاية يجب أن يختلفا", "Start and end times must differ"))
                    }
                },
                n / 60, n % 60, true
            ).show()
        }
    }
    val dayNames = listOf(
        tr("اثنين", "Mo"), tr("ثلاثاء", "Tu"), tr("أربعاء", "We"),
        tr("خميس", "Th"), tr("جمعة", "Fr"), tr("سبت", "Sa"), tr("أحد", "Su")
    )
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        dayNames.forEachIndexed { i, label ->
            val bit = 1 shl i
            FilterChip(
                selected = (c.v("days") and bit) != 0,
                onClick = {
                    val days = c.v("days") xor bit
                    if (days != 0) {
                        set("days", days)
                        runCommand("clock")
                    }
                },
                label = { Text(label) }
            )
        }
    }
    ScheduleOptions(c)
    if (allowed()) Toggle(tr("تشغيل الجداول", "Schedule"), c.on("schedule")) { runCommand("schedule") }
    Toggle(tr("محاولة استعادة الجلسة بعد الإقلاع", "Try resuming session at boot"), c.on("boot")) {
        set("boot", if (it) 1 else 0)
    }
}
