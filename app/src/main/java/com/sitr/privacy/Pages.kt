package com.sitr.privacy

import android.app.*
import android.appwidget.AppWidgetManager
import android.content.*
import android.content.pm.*
import android.graphics.drawable.Icon
import android.hardware.*
import android.os.*
import android.provider.Settings
import android.widget.ImageView
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.*
import java.util.Date

@Composable fun Main.Applications(c:Config){
 Overlay()
 Note(tr("وصول الاستخدام يتيح تقدير التطبيق الأمامي كل 2.5 ثانية أثناء نشاط الشاشة. قد يتأخر أو يخطئ مع النوافذ المتعددة. لا نحفظ سجل الاستخدام.","Usage access estimates the foreground app every 2.5 seconds with screen on. Switching may lag or be inaccurate in split screen. No usage history is stored."))
 if(!usage())Act(tr("منح وصول الاستخدام","Grant usage access")){go(Settings.ACTION_USAGE_ACCESS_SETTINGS)}
 else if(allowed()&&!c.saving()&&c.keys.any{it.startsWith("pkg:")})Toggle(tr("تشغيل قواعد التطبيقات","Run app rules"),c.on("auto")&&Shade.instance!=null){
  if(it&&Shade.instance==null)set("auto",0)
  runCommand("auto")
 }
 if(c.saving())Note(tr("القواعد متوقفة لتوفير الطاقة","Rules paused for power saving"))
 var search by remember{mutableStateOf("")}
 OutlinedTextField(search,{search=it},label={Text(tr("بحث","Search"))})
 val apps by produceState<List<kotlin.Pair<String,ResolveInfo>>>(emptyList()){
  value=withContext(Dispatchers.IO){
   packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0)
    .distinctBy{it.activityInfo.packageName}.filter{it.activityInfo.packageName!=packageName}
    .map{it.loadLabel(packageManager).toString() to it}.sortedBy{it.first}
  }
 }
 var count by remember(search){mutableIntStateOf(20)}
 val results=apps.filter{it.first.contains(search,true)||it.second.activityInfo.packageName.contains(search,true)}
 results.take(count).forEach{(name,info)->
  val k="pkg:"+info.activityInfo.packageName
  key(k){
   Row(verticalAlignment=Alignment.CenterVertically){
    AndroidView({ImageView(it).apply{setImageDrawable(info.loadIcon(packageManager))}},Modifier.size(36.dp))
    Spacer(Modifier.width(12.dp))
    Toggle(name,k in c){if(it)set(k,60)else change(emptyMap(),setOf(k))}
   }
   if(k in c)Slide(tr("القوة","Strength"),c.v(k),1..100){set(k,it)}
  }
 }
 if(results.size>count)Act(tr("المزيد","More")){count+=20}
}
@Composable fun Main.InboxPage(){
 Label(tr("إخفاء المحتوى من النظام","Hide previews in Android"))
 Note(tr("اختر إخفاء المحتوى الحساس على شاشة القفل. في HyperOS جرّب الإعدادات ← التطبيقات ← قفل التطبيقات ← إخفاء محتوى الإشعارات. عطّل الإشعارات العائمة للتطبيقات الحساسة عند الحاجة.","Hide sensitive content on the lock screen. On HyperOS try Settings › Apps › App lock › Hide notification content. Disable floating alerts for sensitive apps as needed."))
 Act(tr("إعدادات الإشعارات","Notification settings")){go(if(Build.VERSION.SDK_INT>=33)Settings.ACTION_ALL_APPS_NOTIFICATION_SETTINGS else Settings.ACTION_SOUND_SETTINGS)}
 Act(tr("إعدادات الأمان","Security settings")){go(Settings.ACTION_SECURITY_SETTINGS)}
 HorizontalDivider()
 Label(tr("تأجيل اختياري","Optional snooze"))
 Note(tr("وصول الإشعارات يمنح الخدمة إمكانية الاطلاع عليها. يستخدم سِتر اسم الحزمة والوقت والمفتاح مؤقتاً دون قراءة نص الرسائل أو حفظه. التأجيل بعد الوصول ولا يمنع الظهور الأول.","Notification access can expose notifications to the service. Sitr uses package, time and key in memory without reading or saving message text. Snoozing cannot prevent initial display."))
 Act(tr("منح الوصول أو سحبه","Grant or revoke access")){go(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)}
 val listener by Inbox.connected.collectAsState()
 listener?.let{service->
  var revision by remember{mutableIntStateOf(0)}
  val rows=remember(revision){service.entries()}
  Act(tr("تحديث القائمة","Refresh list")){revision++}
  rows.forEach{(pkg,time,id)->
   Note(pkg+" • "+android.text.format.DateFormat.getTimeFormat(this).format(Date(time)))
   Act(tr("تأجيل 15 دقيقة","Snooze 15 min")){runCatching{service.snoozeNotification(id,900000L)}.onFailure(::report);revision++}
  }
 }
}
@Composable fun Main.Integration(){
 Note(tr("اسحب لوحة التحكم وافتح تحرير، ثم اسحب بلاطة سِتر إلى الأعلى. في شاومي افتح مركز التحكم من اليمين. الضغط المطوّل يفتح الإعدادات حيث يدعم النظام ذلك.","Open Quick Settings › Edit and drag a Sitr tile up. On Xiaomi pull from the right. Long press opens settings where supported."))
 if(Build.VERSION.SDK_INT>=33)tiles.forEachIndexed{i,t->
  val title=getString(labels[i])
  Act(tr("إضافة إلى لوحة التحكم • ","Add tile • ")+title){
   getSystemService(StatusBarManager::class.java).requestAddTileService(ComponentName(this,t),title,Icon.createWithResource(this,R.drawable.shield),mainExecutor){
    toast(when(it){1->tr("موجودة","Already added");2->tr("أضيفت","Added");else->tr("استخدم التحرير اليدوي","Use manual editing")})
   }
  }
 }
 val aw=AppWidgetManager.getInstance(this)
 if(aw.isRequestPinAppWidgetSupported)widgets.forEachIndexed{i,w->
  Act(tr("تثبيت ويدجت ","Pin widget ")+listOf("1×1","2×1","4×1")[i]){aw.requestPinAppWidget(ComponentName(this,w),null,null)}
 }else Note(tr("استخدم قائمة الويدجت في الشاشة الرئيسية","Use the launcher widget picker"))
 val shortcuts=getSystemService(ShortcutManager::class.java)
 if(shortcuts.isRequestPinShortcutSupported)quickNames.forEach{(a,s)->Act(tr("تثبيت اختصار • ","Pin shortcut • ")+s){shortcuts.requestPinShortcut(quick(a),null)}}
}
@Composable fun Main.Preferences(c:Config){
 fun flip(k:String,b:Boolean)=set(k,if(b)1 else 0)
 Label("اللغة  /  Language")
 Choice(listOf(tr("النظام","System"),"العربية","English"),c.v("language")){set("language",it);sync()}
 Label(tr("المظهر","Appearance"))
 Choice(listOf(tr("النظام","System"),tr("فاتح","Light"),tr("داكن","Dark"),"AMOLED"),c.v("theme")){set("theme",it)}
 if(Build.VERSION.SDK_INT>=31)Toggle(tr("ألوان النظام","Dynamic colors"),c.on("dynamic")){flip("dynamic",it)}
 Toggle(tr("اهتزاز التبديل","Haptic toggle"),c.on("buzz")){flip("buzz",it)}
 Toggle(tr("قفل الإعدادات ببصمة أو قفل الجهاز","Lock settings with biometrics or device credentials"),c.on("lock")){if(it)unlock(true)else set("lock",0)}
 Label(tr("الطاقة","Power"))
 Toggle(tr("توفير الطاقة","Power saver"),c.on("save")){flip("save",it)}
 Note(tr("يوقف تتبّع التطبيقات وحساس الضوء والزر العائم والكاميرا. إذا توقف الرصد وحده فأعد تشغيله يدوياً. يتبع توفير النظام أيضاً.","Disables app polling, light sensor, floating control and camera. Restart stopped monitoring manually. System power saver also applies."))
 Toggle(tr("استئناف بعد فتح الشاشة","Resume after unlock"),c.on("resume")){flip("resume",it)}
 if(getSystemService(SensorManager::class.java).getDefaultSensor(Sensor.TYPE_LIGHT)!=null)Toggle(tr("خفض القوة للنصف في الظلام","Halve effect in low light"),c.on("light")){flip("light",it)}
 Toggle(tr("زر عائم • اسحب للتحريك واضغط للإيقاف","Floating control • drag to move, tap to stop"),c.on("float")){flip("float",it)}
 if(c.on("float")){
  Slide(tr("الحجم","Size"),c.v("size"),32..80){set("size",it)}
  Slide(tr("العتامة","Opacity"),c.v("opacity"),30..100){set("opacity",it)}
 }
 Act(tr("إعدادات البطارية","Battery settings")){go(Settings.ACTION_BATTERY_SAVER_SETTINGS)}
 Label(tr("نسخة محلية","Local backup"))
 Note(tr("اختر ملفاً محلياً. يشمل أسماء حزم التطبيقات المحددة. لا ينقل الأذونات أو القفل. يحل الاستيراد محل الإعدادات ويوقف الجلسة.","Choose local storage. Includes selected package names. Permissions and lock are excluded. Import replaces settings and stops the session."))
 Act(tr("تصدير","Export")){export.launch("Sitr.json")}
 Act(tr("استيراد","Import")){load.launch(arrayOf("application/json","text/plain"))}
 Act(tr("استعادة الافتراضيات","Restore defaults")){runCommand("stop");change(emptyMap(),config.value.keys-"lock")}
}
@Composable fun Main.Diagnostics(c:Config,level:Int){
 Label(Build.MANUFACTURER+" "+Build.MODEL+" • Android "+Build.VERSION.RELEASE)
 Text(if(level<0)tr("الخدمة متوقفة","Service stopped")else if(level==0)tr("انتظار","Standby")else tr("طبقة مضافة • ","Overlay attached • ")+"$level%")
 Note(tr("إضافة الطبقة لا تضمن ظهورها على كل نافذة.","An attached overlay may still be hidden on protected windows."))
 var sample by remember{mutableStateOf("")}
 var seq by remember{mutableIntStateOf(0)}
 LaunchedEffect(seq){
  withContext(Dispatchers.Default){
   val before=android.os.Process.getElapsedCpuTime();val start=SystemClock.elapsedRealtime()
   delay(2000)
   val cpu=android.os.Process.getElapsedCpuTime()-before
   val wall=SystemClock.elapsedRealtime()-start
   sample="CPU $cpu ms / $wall ms • PSS ${Debug.getPss()/1024} MiB"
  }
 }
 Text(sample)
 if(Shade.elapsed>0)Note(tr("آخر تحديث للخدمة","Last service update")+" • ${Shade.elapsed} μs")
 Act(tr("قياس جديد لثانيتين","Sample for two seconds")){sample="";seq++}
 val ok=tr("مدعومة","Supported");val grant=tr("تحتاج صلاحية","Permission needed")
 val manual=tr("تحتاج إعداداً يدوياً","Manual setup");val no=tr("غير مدعومة على هذا الجهاز","Unsupported on this device")
 val overlay=if(allowed())ok else if(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).resolveActivity(packageManager)!=null)grant else manual
 val nm=getSystemService(NotificationManager::class.java)
 val items=listOf(
  tr("التعتيم","Overlay") to overlay,tr("الستارة","Curtain") to overlay,tr("الطوارئ","Emergency") to overlay,
  titles()[1] to ok,titles()[2] to ok,titles()[3] to if(allowed())manual else overlay,
  titles()[4] to if(usage())overlay else grant,titles()[5] to manual,
  tr("التأجيل","Snooze") to if(nm.isNotificationListenerAccessGranted(ComponentName(this,Inbox::class.java)))ok else grant,
  tr("إشعار التحكم","Control notification") to if(nm.areNotificationsEnabled())ok else grant,
  tr("البلاطات","Tiles") to manual,
  tr("الويدجت","Widgets") to if(packageManager.hasSystemFeature(PackageManager.FEATURE_APP_WIDGETS))manual else no,
  tr("قفل الإعدادات","Settings lock") to if(getSystemService(KeyguardManager::class.java).isDeviceSecure)ok else manual,
  tr("الضوء","Light sensor") to if(packageManager.hasSystemFeature(PackageManager.FEATURE_SENSOR_LIGHT))ok else no,
  tr("توفير الطاقة","Power saver") to ok,
  titles()[9] to when{!packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FRONT)->no;!hasFace->manual;checkSelfPermission(android.Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED->grant;else->ok})
 items.forEach{(s,r)->HorizontalDivider();Text(s);Note(r)}
 if(!hasFace)Note(tr("يتطلب تنبيه الوجه النسخة الاختيارية المنفصلة.","Face alert requires the separate optional edition."))
 Overlay()
}






