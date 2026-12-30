package com.sitr.privacy

import android.app.*
import android.content.*
import android.os.*
import android.provider.Settings
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONObject
import java.time.*

val Context.store by preferencesDataStore("privacy")
val scope = CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
lateinit var app:Sitr
fun arabic()=when(config.value.v("language")){
 1->true
 2->false
 else->app.resources.configuration.locales[0].language=="ar"
}
fun tr(ar:String,en:String)=if(arabic()) ar else en
val defaults=mapOf("level" to 40,"x" to 50,"y" to 50,"width" to 80,"height" to 26,
 "edge" to 40,"left" to 70,"right" to 70,"top" to 0,"bottom" to 0,"soft" to 80,
 "end" to 1020,"start" to 540,"days" to 127,"size" to 46,"opacity" to 85,"duration" to 15)
val profiles=listOf(40 to 0,20 to 0,80 to 1,60 to 2,35 to 3,90 to 1)
val visual=listOf("level","mode","x","y","width","height","shape","color","edge","soft","left","right","top","bottom","warm","favorite")
val rules=buildMap<String,IntRange>{
 for(k in visual) for(p in listOf("","h.")) put(p+k,when(k){
 "mode"->0..3
 "color","favorite"->0..0xffffff
 "shape"->0..2
 "width","height","edge"->5..100
 else->0..100})
 for(k in listOf("save","light","float","resume","boot","dynamic","buzz")) put(k,0..1)
 put("size",32..80);put("opacity",30..100);put("theme",0..3);put("language",0..2)
 put("days",1..127);put("start",0..1439);put("end",0..1439);put("duration",1..1440)
}
fun range(k:String)=rules[k] ?: if(k.matches(Regex("pkg:[a-zA-Z0-9_.]{1,200}"))) 1..100
 else if(k.matches(Regex("p[0-5]\\..+"))) rules[k.drop(3)] else null
typealias Config=Map<String,Int>
fun Config.v(k:String)=get(k)?:defaults[k.removePrefix("h.")]?:0
fun Config.on(k:String)=v(k)==1
fun Config.visualAt(horizontal:Boolean)=if(horizontal) this+visual.associateWith{v("h."+it)} else this
fun Config.exported()=filterKeys{range(it)!=null}
fun parse(raw:String,external:Boolean):Config {
 val obj=JSONObject(raw)
 require(obj.length() in 1..2500 && obj.getInt("version")==1)
 return obj.keys().asSequence().filter{it!="version"}.associate{k->
  val n=obj.get(k) as Int
  if(external) require(n in requireNotNull(range(k)))
  k to n
 }
}
fun Config.json()=JSONObject(this+("version" to 1)).toString()
val config=MutableStateFlow<Config>(emptyMap())
val status=MutableStateFlow(-1)
val error=MutableStateFlow("")
fun report(t:Throwable){error.value=t.javaClass.simpleName}
class Sitr:Application(){
 override fun onCreate(){
  super.onCreate();app=this
  runBlocking {
   val data=store.data.first()[stringPreferencesKey("state")]
   if(data!=null) config.value=parse(data,false)
  }
  getSystemService(NotificationManager::class.java).createNotificationChannel(
   NotificationChannel("control","Sitr",NotificationManager.IMPORTANCE_LOW).apply{setSound(null,null);enableVibration(false)})
  shortcuts()
  plan()
  sync()
 }
}
private var writer:Job?=null
fun change(delta:Config,remove:Set<String> = emptySet()){
 val next=config.value-remove+delta
 if(config.value==next)return
 config.value=next
 writer?.cancel()
 writer=scope.launch { if(delta.keys.any{it.removePrefix("h.") in visual})delay(100)
  runCatching { app.store.edit{it[stringPreferencesKey("state")]=next.json()} }.onFailure{if(it !is CancellationException)report(it)} }
 Shade.instance?.refresh()
 if(delta.keys.any{it in listOf("save","auto","panic","mode","h.mode","lock")})sync()
}
fun set(k:String,n:Int)=change(mapOf(k to n))
fun usage():Boolean {
 val ops=app.getSystemService(AppOpsManager::class.java)
 if(Build.VERSION.SDK_INT>=36)return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,android.os.Process.myUid(),app.packageName)==AppOpsManager.MODE_ALLOWED
 @Suppress("DEPRECATION")
 return ops.unsafeCheckOpNoThrow(
 AppOpsManager.OPSTR_GET_USAGE_STATS,android.os.Process.myUid(),app.packageName)==AppOpsManager.MODE_ALLOWED
}
fun allowed()=Settings.canDrawOverlays(app)
fun Config.saving()=on("save")||app.getSystemService(PowerManager::class.java).isPowerSaveMode
fun Config.scheduled(now:LocalDateTime):Boolean {
 val minute=now.hour*60+now.minute
 val from=v("start");val to=v("end")
 val day=if(from>to && minute<to)now.minusDays(1) else now
 return on("schedule") && (v("days") and (1 shl (day.dayOfWeek.value-1)))!=0 &&
  if(from<=to)minute in from until to else minute>=from||minute<to
}
fun plan(){
 val c=config.value
 val alarm=app.getSystemService(AlarmManager::class.java)
 val p=action("clock")
 alarm.cancel(p)
 if(!c.on("schedule"))return
 val now=ZonedDateTime.now()
 val next=(0L..1L).flatMap{d->listOf("start","end").map{
  now.toLocalDate().plusDays(d).atTime(LocalTime.ofSecondOfDay(c.v(it)*60L)).atZone(now.zone)
 }}.filter{it>now}.minOrNull()?:return
 alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,next.toInstant().toEpochMilli(),p)
}
fun horizontal()=app.resources.configuration.orientation==2
fun key(k:String)=if(horizontal()) "h."+k else k
fun runCommand(a:String){
 val c=config.value
 val k=key("level")
 when(a){
  "stop"->{change(mapOf("schedule" to 0,"auto" to 0,"manual" to 0,"panic" to 0,"until" to 0));plan();app.getSystemService(NotificationManager::class.java).cancel(8);return}
  "toggle"->return runCommand(if(Shade.instance!=null)"stop" else "start")
  "save"->{if(c.on("lock"))return openMain();set("save",1-c.v("save"));return}
  "auto"->if(c.on("lock"))return openMain() else if(c.on("auto")&&Shade.instance!=null) {set("auto",0);return} else if(!usage()||c.saving()||c.keys.none{it.startsWith("pkg:")})return openMain()
  "schedule"-> {set("schedule",1-c.v("schedule"));plan();return runCommand("clock")}
  "clock"->{plan();Shade.instance?.refresh()
   if(!c.scheduled(LocalDateTime.now())){app.getSystemService(NotificationManager::class.java).cancel(8);return}
   if(Shade.instance!=null)return
  }
  "up","down","mode"->{
   if(c.on("panic"))return runCommand("stop")
   if(c.on("lock"))return openMain()
   if(a=="mode")set(key("mode"),(c.v(key("mode"))+1)%4)
   else set(k,(c.v(k)+if(a=="up")10 else -10).coerceIn(0,100))
   return
  }
 }
 if(!allowed()){if(a!="clock"&&a!="boot")openMain();return}
 if(a in listOf("read","max","auto","save")&&c.on("lock"))return openMain()
 val changes=when(a){
  "auto"->mapOf("auto" to 1)
  "clock","boot"->emptyMap()
  "panic"->mapOf("panic" to 1,"manual" to 1,"until" to 0)
  else->mapOf("manual" to 1,"panic" to 0,"until" to if(a=="timer") (System.currentTimeMillis()/1000+c.v("duration")*60).toInt() else 0)+
   (if(a=="read")mapOf(key("mode") to 2) else if(a=="max")mapOf(k to 100,key("mode") to 0) else emptyMap())+
   (if(c.v(k)==0&&a!="max")mapOf(k to 40) else emptyMap())
 }
 try{
  if(Shade.instance==null)app.startForegroundService(Intent(app,Shade::class.java))
  change(changes)
 }catch(t:RuntimeException){
  report(t)
  app.getSystemService(NotificationManager::class.java).notify(8,Notification.Builder(app,"control")
   .setSmallIcon(R.drawable.shield).setContentTitle(tr("اضغط لتشغيل سِتر","Tap to start Sitr")).setAutoCancel(true).setContentIntent(action("start")).build())
 }
}
fun openMain(){runCatching{app.startActivity(Intent(app,Main::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}.exceptionOrNull()?.let(::report)}
