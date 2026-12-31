package com.sitr.privacy

import android.app.TimePickerDialog
import androidx.compose.runtime.Composable
import java.util.Locale

@Composable
fun Main.ScheduleOptions(c: Config) {
    Note(tr("الأولوية للصلاة ثم الليل ثم العمل. التشغيل اليدوي يتقدّم على الجداول. مواعيد الصلاة يدوية يومية.",
        "Manual sessions override schedules. Priority: prayer, night, work. Prayer uses a fixed daily time."))
    for ((id, name) in listOf("work" to tr("تخصيص تأثير العمل", "Custom work effect"),
        "night" to tr("الليل • يوميًا", "Night • daily"), "prayer" to tr("الصلاة • وقت ثابت", "Prayer • fixed time"))) {
        Toggle(name, c.on(id)) { set(id, if (it) 1 else 0); runCommand("clock") }
        if (!c.on(id)) continue
        if (id != "work") for (start in listOf(true, false)) {
            val k = id + if (start) "Start" else "End"
            val n = c.v(k)
            Act((if (start) tr("من", "From") else tr("إلى", "To")) + String.format(Locale.US, "  %02d:%02d", n / 60, n % 60)) {
                TimePickerDialog(this, { _, h, m ->
                    if (h * 60 + m != c.v(id + if (start) "End" else "Start")) {
                        set(k, h * 60 + m)
                        runCommand("clock")
                    } else toast(tr("اختر وقتين مختلفين", "Choose different times"))
                }, n / 60, n % 60, true).show()
            }
        }
        Choice(modeLabels(), c.v(id + "Mode")) { set(id + "Mode", it) }
        Slide(tr("القوة", "Strength"), c.v(id + "Level"), 1..100) { set(id + "Level", it) }
    }
}
