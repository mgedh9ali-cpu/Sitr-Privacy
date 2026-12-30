package com.sitr.privacy

import android.app.*
import androidx.core.content.edit
import android.appwidget.*
import android.content.*
import android.content.pm.*
import android.graphics.drawable.Icon
import android.os.*
import android.service.notification.*
import android.service.quicksettings.*
import android.view.View
import android.widget.RemoteViews
import kotlinx.coroutines.flow.MutableStateFlow

val tiles=listOf(PrivacyTile::class.java,CurtainTile::class.java,EmergencyTile::class.java,SaverTile::class.java,AutoTile::class.java)
val labels=listOf(R.string.t0,R.string.t1,R.string.t2,R.string.t3,R.string.t4)
val widgets=listOf(Mini::class.java,Pair::class.java,Wide::class.java)
val activeTiles=mutableSetOf<ControlTile>()
abstract class ControlTile(val cmd:String):TileService(){
 override fun onStartListening(){activeTiles.add(this);render()}
 override fun onStopListening(){activeTiles.remove(this)}
 override fun onDestroy(){activeTiles.remove(this);super.onDestroy()}
 fun render(){
  val c=config.value
  val enabled=when(cmd){
   "save"->c.on("save")
   "auto"->c.on("auto")&&Shade.instance!=null&&!c.saving()&&usage()
   "panic"->c.on("panic")&&status.value>0
   "read"->c.v(key("mode"))==2&&status.value>0&&!c.on("panic")
   else->status.value>0
  }
  qsTile?.apply{state=if(enabled)Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
   subtitle=if(enabled&&cmd!="save"&&status.value>0)"${status.value}%" else null
   updateTile()}
 }
 override fun onClick(){
  if(isLocked){unlockAndRun{execute()}}else execute()
 }
 // PendingIntent overload is unavailable before Android 14.
 @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
 @Suppress("DEPRECATION")
 private fun execute(){
  if(cmd!="save"&&(!allowed()||cmd=="auto"&&(!usage()||config.value.keys.none{it.startsWith("pkg:")})||cmd in listOf("read","auto","save")&&config.value.on("lock"))){
   val i=Intent(this,Main::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
   if(Build.VERSION.SDK_INT>=34)startActivityAndCollapse(PendingIntent.getActivity(this,0,i,PendingIntent.FLAG_IMMUTABLE))
   else startActivityAndCollapse(i)
  }else runCommand(if(cmd in listOf("panic","read")&&qsTile?.state==Tile.STATE_ACTIVE)"stop" else cmd)
  render()
 }
}
class PrivacyTile:ControlTile("toggle")
class CurtainTile:ControlTile("read")
class EmergencyTile:ControlTile("panic")
class SaverTile:ControlTile("save")
class AutoTile:ControlTile("auto")
fun action(cmd:String):PendingIntent=PendingIntent.getBroadcast(app,0,Intent(app,Command::class.java).setAction(cmd),PendingIntent.FLAG_IMMUTABLE)
class Command:BroadcastReceiver(){
 override fun onReceive(context:Context,intent:Intent){
  when(val a=intent.action?:return){
   Intent.ACTION_BOOT_COMPLETED->{if(config.value.on("boot")&&config.value.on("manual"))runCommand("boot") else runCommand("clock")}
   Intent.ACTION_TIME_CHANGED,Intent.ACTION_TIMEZONE_CHANGED->runCommand("clock")
   else->runCommand(a)
  }
 }
}
open class Panel:AppWidgetProvider(){
 override fun onUpdate(c:Context,m:AppWidgetManager,ids:IntArray){sync()}
}
class Mini:Panel()
class Pair:Panel()
class Wide:Panel()
fun sync(){
 activeTiles.toList().forEach{it.render()}
 val m=AppWidgetManager.getInstance(app)
 widgets.forEachIndexed{i,w->
  val ids=m.getAppWidgetIds(ComponentName(app,w))
  if(ids.isEmpty())return@forEachIndexed
  val view=RemoteViews(app.packageName,R.layout.widget)
  view.setInt(R.id.panel,"setBackgroundColor",0xff15191f.toInt())
  val level=status.value
  val title=if(level>0)"$level%" else if(level==0)tr("انتظار","Idle") else tr("تشغيل","Start")
  listOf(R.id.power,R.id.down,R.id.up,R.id.mode).forEachIndexed{j,id->
   view.setViewVisibility(id,if(j<listOf(1,3,4)[i])View.VISIBLE else View.GONE)
   view.setTextViewText(id,listOf(title,"−","+",tr("الوضع","Mode"))[j])
   view.setOnClickPendingIntent(id,action(listOf("toggle","down","up","mode")[j]))
  }
  m.updateAppWidget(ids,view)
 }
}
val quickNames get()=mapOf("start" to tr("تشغيل","Start"),"stop" to tr("إيقاف","Stop"),"max" to tr("أقصى","Max"),"read" to tr("قراءة","Read"),"settings" to tr("الإعدادات","Settings"))
private val shortcutToken by lazy {
 val prefs=app.getSharedPreferences("shortcuts",Context.MODE_PRIVATE)
 prefs.getString("token",null)?:java.util.UUID.randomUUID().toString().also{
  val token=it; prefs.edit{putString("token",token)}
 }
}
fun quick(a:String)=ShortcutInfo.Builder(app,a).setShortLabel(quickNames.getValue(a))
 .setIcon(Icon.createWithResource(app,R.drawable.shield)).setIntent(Intent(app,Quick::class.java).setAction(a).putExtra("token",shortcutToken)).build()
fun shortcuts(){
 val manager=app.getSystemService(ShortcutManager::class.java)
 runCatching{if(manager.dynamicShortcuts.isEmpty())manager.dynamicShortcuts=quickNames.keys.take(manager.maxShortcutCountPerActivity).map(::quick)}.exceptionOrNull()?.let(::report)
}
class Quick:Activity(){
 override fun onCreate(b:Bundle?){
  super.onCreate(b)
  val a=intent.action
  if(a=="settings")openMain() else if(a!=null&&a in quickNames&& intent.getStringExtra("token")==shortcutToken){
   if(a=="stop"||!getSystemService(KeyguardManager::class.java).isDeviceLocked)runCommand(a)
  }
  finish()
 }
}
class Inbox:NotificationListenerService(){
 companion object{val connected=MutableStateFlow<Inbox?>(null)}
 override fun onListenerConnected(){connected.value=this}
 override fun onListenerDisconnected(){connected.value=null}
 override fun onDestroy(){connected.value=null;super.onDestroy()}
 fun entries()=runCatching{activeNotifications.orEmpty().filter{it.packageName!=packageName&&it.isClearable&&!it.isOngoing}
  .map{Triple(it.packageName,it.postTime,it.key)}}.getOrDefault(emptyList())
}
