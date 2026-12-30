package com.sitr.privacy

import android.app.TimePickerDialog
import android.graphics.Color as RGB
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import java.util.Locale

@Composable fun Editor(c:Config){
 var h by remember{mutableStateOf(horizontal())}
 Choice(listOf(tr("عمودي","Portrait"),tr("أفقي","Landscape")),if(h)1 else 0){h=it==1}
 val prefix=if(h)"h." else ""
 val v=c.visualAt(h)
 var compare by remember{mutableStateOf(false)}
 var draft by remember(h){mutableStateOf<Config>(emptyMap())}
 val view=v+draft
 Box(Modifier.fillMaxWidth().height(if(h)155.dp else 228.dp).background(Color(0xffe6edfa))
  .pointerInput(h,v.v("mode")){
   if(v.v("mode")==2)detectDragGestures(onDragEnd={
    change(draft.mapKeys{prefix+it.key});draft=emptyMap()
   },onDragCancel={draft=emptyMap()}){e,_->
    draft=mapOf("x" to (e.position.x*100/size.width).toInt().coerceIn(0,100),"y" to (e.position.y*100/size.height).toInt().coerceIn(0,100))
   }
  }){
  Column(Modifier.fillMaxSize().padding(14.dp),verticalArrangement=Arrangement.SpaceEvenly){
   Text(tr("اجتماع الفريق","Team meeting"),color=Color.Black,style=MaterialTheme.typography.titleLarge)
   repeat(4){Text(tr("ملاحظة خاصة • الساعة 10:30","Private note • 10:30 AM"),color=Color.DarkGray)}
  }
  AndroidView({Filter(it)},Modifier.matchParentSize()){it.style=view;it.alpha=if(compare)0f else strength(view.v("level"),cap())}
 }
 Toggle(tr("مقارنة بلا تأثير","Compare original"),compare){compare=it}
 Note(tr("هذه معاينة محلية. أوقف الخدمة قبل التعديل لتجنب تراكب التأثيرين. تسري التغييرات مباشرة عند التشغيل.","Local preview. Stop the service to avoid double dimming. Changes apply live when active."))
 @Composable fun Adjust(k:String,title:String){Slide(title,view.v(k),rules.getValue(k)){set(prefix+k,it)}}
 Adjust("level",tr("القوة","Strength"))
 Choice(listOf(tr("عادي","Normal"),tr("جانبي","Edges"),tr("قراءة","Reading"),tr("ليلي","Night")),v.v("mode")){set(prefix+"mode",it)}
 if(v.v("mode")==2){
  Note(tr("اسحب الفتحة في المعاينة. يمكن تحريكها أثناء التشغيل بالزر العائم.","Drag the opening here or move the floating button while active."))
  Choice(listOf(tr("مستدير","Rounded"),tr("بيضاوي","Oval"),tr("مستطيل","Rectangle")),v.v("shape")){set(prefix+"shape",it)}
  Adjust("width",tr("العرض","Width"));Adjust("height",tr("الارتفاع","Height"))
  Adjust("x",tr("أفقي","X"));Adjust("y",tr("رأسي","Y"))
 }
 if(v.v("mode")==1){
  Adjust("edge",tr("عرض الحواف","Edge width"));Adjust("soft",tr("النعومة","Softness"))
  Adjust("left",tr("يسار","Left"));Adjust("right",tr("يمين","Right"));Adjust("top",tr("أعلى","Top"));Adjust("bottom",tr("أسفل","Bottom"))
 }
 Label(tr("لون الطبقة","Overlay tint"))
 val palette=listOf(0,0x060809,0x252936,0x071a40,0x072e1c,0x402013,0x754509,v.v("favorite"))
 val color=v.v("color")
 Choice(listOf("AMOLED",tr("أسود","Black"),tr("رمادي","Gray"),tr("أزرق","Blue"),tr("أخضر","Green"),tr("بني","Brown"),tr("كهرماني","Amber"),tr("المفضّل","Favorite")),palette.indexOf(color)){set(prefix+"color",palette[it])}
 Box(Modifier.fillMaxWidth().height(32.dp).background(Color(color or -0x1000000)))
 listOf("R","G","B").forEachIndexed{i,k->
  val shift=16-8*i
  Slide(k,(color shr shift) and 255,0..255){set(prefix+"color",(color and (255 shl shift).inv()) or (it shl shift))}
 }
 Adjust("warm",tr("الدفء","Warmth"))
 Act(tr("حفظ اللون المفضل","Save favorite color")){set(prefix+"favorite",color)}
 Act(tr("استعادة افتراضيات هذا الاتجاه","Reset this orientation")){change(emptyMap(),visual.map{prefix+it}.toSet())}
}
@Composable fun ProfilesPage(c:Config){
 Note(tr("يحفظ كل ملف إعدادات الاتجاهين. تطبيق الملف يغيّر التأثير دون بدء الخدمة.","Each profile stores both orientations. Applying one does not start the service."))
 val names=listOf(tr("العمل","Work"),tr("المنزل","Home"),tr("المواصلات","Transit"),tr("الاجتماعات","Meetings"),tr("الليل","Night"),tr("عام","Public"))
 names.forEachIndexed{i,n->
  val prefix="p$i."
  val values=(visual+visual.map{"h."+it}).associateWith{k->c[prefix+k]?:when(k.removePrefix("h.")){
   "level"->profiles[i].first;"mode"->profiles[i].second;else->emptyMap<String,Int>().v(k)
  }}
  Card(Modifier.fillMaxWidth()){
   Column(Modifier.padding(14.dp)){
    Label(n+"  ·  "+values.v(key("level"))+"%")
    Row{
     TextButton({change(values)}){Text(tr("تطبيق","Apply"))}
     TextButton({change(values.keys.associate{"$prefix$it" to c.v(it)})}){Text(tr("حفظ الحالي","Save current"))}
     if(c.containsKey(prefix+"level"))TextButton({change(emptyMap(),c.keys.filter{it.startsWith(prefix)}.toSet())}){Text(tr("مسح","Reset"))}
    }
   }
  }
 }
}
@Composable fun Main.Scheduling(c:Config){
 Overlay()
 Label(tr("مؤقت بالدقائق","Timer in minutes"))
 val times=listOf(5,10,15,30,60)
 Choice(times.map{it.toString()},times.indexOf(c.v("duration"))){set("duration",times[it])}
 Slide(tr("مدة مخصصة","Custom duration"),c.v("duration"),1..1440){set("duration",it)}
 if(allowed())Act(tr("تشغيل مؤقت","Start timed session")){runCommand("timer")}
 Label(tr("جدول أسبوعي","Weekly schedule"))
 Note(tr("قد يؤخر النظام الموعد أو يطلب نقرة عبر الإشعار. الإيقاف الشامل يلغي الجدول. أيام الأسبوع تبدأ بالاثنين.","Android may delay alarms or require a notification tap. Stop all cancels scheduling. Week begins on Monday."))
 listOf("start","end").forEach{k->
  val n=c.v(k)
  Act((if(k=="start")tr("من","From") else tr("إلى","To"))+String.format(Locale.US,"  %02d:%02d",n/60,n%60)){
   TimePickerDialog(this,{_,h,m->if(h*60+m!=c.v(if(k=="start")"end" else "start")){set(k,h*60+m);runCommand("clock")}},n/60,n%60,true).show()
  }
 }
 Row(Modifier.horizontalScroll(rememberScrollState())){
  listOf("Mo","Tu","We","Th","Fr","Sa","Su").forEachIndexed{i,s->
   val bit=1 shl i
   FilterChip(c.v("days") and bit!=0,{val days=c.v("days") xor bit;if(days!=0){set("days",days);runCommand("clock")}},{
    Text(if(tr("ع","e")=="ع")listOf("اثنين","ثلاثاء","أربعاء","خميس","جمعة","سبت","أحد")[i]else s)})
  }
 }
 if(allowed())Toggle(tr("الجدولة","Schedule"),c.on("schedule")){runCommand("schedule")}
 Toggle(tr("محاولة استعادة الجلسة بعد الإقلاع","Try resuming session at boot"),c.on("boot")){set("boot",if(it)1 else 0)}
}

