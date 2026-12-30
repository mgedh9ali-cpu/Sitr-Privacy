package com.sitr.privacy

import android.app.*
import android.app.usage.*
import android.content.*
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.hardware.*
import android.os.*
import android.view.*
import android.view.WindowManager.LayoutParams as LP
import android.graphics.Canvas
import java.time.LocalDateTime

class Shade:Service(),SensorEventListener{
 companion object{var instance:Shade?=null;var elapsed=0L}
 private val wm by lazy{getSystemService(WindowManager::class.java)}
 private val sensors by lazy{getSystemService(SensorManager::class.java)}
 private val shade by lazy{Filter(this)}
 private class StopButton(context:Context):View(context){
  private val stroke=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply{color=-1;strokeWidth=3*resources.displayMetrics.density;strokeCap=android.graphics.Paint.Cap.ROUND}
  override fun onDraw(canvas:Canvas){
   val a=width*.32f;val b=width-a
   canvas.drawLine(a,a,b,b,stroke);canvas.drawLine(b,a,a,b,stroke)
  }
  override fun performClick():Boolean=super.performClick()
 }
 private val handle by lazy{StopButton(this).apply{
  contentDescription=tr("إيقاف الكل","Stop all")
  importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_YES;setBackgroundColor(0xff234d86.toInt())
  setOnClickListener{runCommand("stop")}
  var x=0f;var y=0f;var dragged=false
  setOnTouchListener{v,e->
   when(e.actionMasked){
    MotionEvent.ACTION_DOWN->{x=e.rawX;y=e.rawY;dragged=false}
    MotionEvent.ACTION_MOVE->if(kotlin.math.abs(e.rawX-x)+kotlin.math.abs(e.rawY-y)>8){
     dragged=true;fp.x+=(e.rawX-x).toInt();fp.y+=(e.rawY-y).toInt()
     x=e.rawX;y=e.rawY
     runCatching{wm.updateViewLayout(v,fp)}.exceptionOrNull()?.let(::report)
     if(config.value.v(key("mode"))==2&&!config.value.on("lock")){
      change(mapOf(key("x") to (x*100/shade.width).toInt().coerceIn(0,100),key("y") to (y*100/shade.height).toInt().coerceIn(0,100)))
     }
    }
    MotionEvent.ACTION_UP->if(!dragged)v.performClick()
   };true
  }
 }}
 private val lp=LP(-1,-1,LP.TYPE_APPLICATION_OVERLAY,LP.FLAG_NOT_FOCUSABLE or LP.FLAG_NOT_TOUCHABLE or LP.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT)
 private val fp=LP(100,100,LP.TYPE_APPLICATION_OVERLAY,LP.FLAG_NOT_FOCUSABLE,PixelFormat.TRANSLUCENT)
 private var watching=false
 private var lastNotice=-1
 private val notifyChange=Runnable{
  if(instance===this && status.value>=0){
   lastNotice=status.value
   getSystemService(NotificationManager::class.java).notify(7,notice(lastNotice));sync()
  }
 }
 private var low=false
 private var last=0L
 private var foreground:String?=null
 private val handler=Handler(Looper.getMainLooper())
 private val tick=Runnable{refresh()}
 private val receiver=object:BroadcastReceiver(){
  override fun onReceive(c:Context,i:Intent){
   if(i.action==Intent.ACTION_SCREEN_OFF&&!config.value.on("resume"))runCommand("stop") else refresh()
  }
 }
 private val permission=AppOpsManager.OnOpChangedListener{_,_->handler.post{refresh()}}
 override fun onCreate(){
  super.onCreate()
  startForeground(7,notice(0))
  instance=this
  val filter=IntentFilter().apply{
   addAction(Intent.ACTION_SCREEN_OFF);addAction(Intent.ACTION_USER_PRESENT);addAction(Intent.ACTION_SCREEN_ON)
   addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
  }
  if(Build.VERSION.SDK_INT>=33)registerReceiver(receiver,filter,RECEIVER_NOT_EXPORTED) else registerReceiver(receiver,filter)
  getSystemService(AppOpsManager::class.java).startWatchingMode(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW,packageName,permission)
 }
 override fun onStartCommand(i:Intent?,flags:Int,id:Int):Int{refresh();return START_NOT_STICKY}
 override fun onBind(i:Intent?)=null
 override fun onConfigurationChanged(newConfig:Configuration){super.onConfigurationChanged(newConfig);refresh()}
 override fun onSensorChanged(e:SensorEvent){
  val dim=e.values[0]<if(low)35f else 15f
  if(low!=dim){low=dim;refresh()}
 }
 override fun onAccuracyChanged(s:Sensor?,a:Int){}
 private fun query():String?{
  val now=System.currentTimeMillis()
  val events=getSystemService(UsageStatsManager::class.java).queryEvents(if(last==0L)now-120000 else last,now)?:return null
  val e=UsageEvents.Event()
  while(events.hasNextEvent()){
   events.getNextEvent(e)
   if(e.eventType==UsageEvents.Event.ACTIVITY_RESUMED)foreground=e.packageName
   if(e.eventType==UsageEvents.Event.ACTIVITY_PAUSED&&foreground==e.packageName)foreground=null
  }
  last=now
  return foreground
 }
 fun refresh(){
  if(instance!==this)return
  val started=SystemClock.elapsedRealtimeNanos()
  handler.removeCallbacks(tick)
  try{
   val c=config.value.visualAt(horizontal())
   val remaining=c.v("until")*1000L-System.currentTimeMillis()
   if(c.v("until")!=0&&remaining<=0){change(mapOf("manual" to 0,"panic" to 0,"until" to 0));return}
   val awake=getSystemService(PowerManager::class.java).isInteractive&&!getSystemService(KeyguardManager::class.java).isDeviceLocked
   val auto=c.on("auto")&&!c.saving()&&usage()&&c.keys.any{it.startsWith("pkg:")}
   val manual=c.on("manual")||c.scheduled(LocalDateTime.now())
   if(!allowed()||(!manual&&!auto)){finishShade();return}
   val light=awake&&c.on("light")&&!c.saving()&&!c.on("panic")
   if(light!=watching){
    if(light)sensors.getDefaultSensor(Sensor.TYPE_LIGHT)?.let{sensors.registerListener(this,it,1000000)}
    else sensors.unregisterListener(this)
    watching=light
   }
   val specific=if(awake&&auto)c["pkg:"+query()] else {last=0;foreground=null;null}
   val level=when{
    !awake->0
    c.on("panic")->100
    specific!=null->specific
    !manual->0
    light&&low->c.v("level")/2
    else->c.v("level")
   }
   if(level>0){
    shade.style=if(c.on("panic"))mapOf("color" to 0,"mode" to 0)else c
    val alpha=strength(level,cap())
    val old=lp.alpha;lp.alpha=alpha
    if(shade.parent==null)wm.addView(shade,lp) else if(old!=alpha)wm.updateViewLayout(shade,lp)
    if(c.on("float")&&!c.saving()){
     val previousAlpha=fp.alpha
     fp.width=(resources.displayMetrics.density*c.v("size")).toInt();fp.height=fp.width;fp.alpha=c.v("opacity")/100f
     if(handle.parent==null)wm.addView(handle,fp)else if(!auto||fp.width!=handle.width||fp.alpha!=previousAlpha)wm.updateViewLayout(handle,fp)
    }else detach(handle)
   }else{detach(handle);detach(shade)}
   if(status.value!=level){
    status.value=level
    handler.removeCallbacks(notifyChange)
    if(lastNotice<=0||level==0||c.on("panic"))notifyChange.run() else handler.postDelayed(notifyChange,150)
   }
   val delay=minOf(if(auto&&awake)2500L else Long.MAX_VALUE,if(remaining>0)remaining else Long.MAX_VALUE)
   if(delay!=Long.MAX_VALUE)handler.postDelayed(tick,delay)
   elapsed=(SystemClock.elapsedRealtimeNanos()-started)/1000
  }catch(e:RuntimeException){report(e);finishShade()}
 }
 private fun detach(v:View){if(v.parent!=null)runCatching{wm.removeViewImmediate(v)}.exceptionOrNull()?.let(::report)}
 private fun finishShade(){
  handler.removeCallbacks(tick);handler.removeCallbacks(notifyChange)
  sensors.unregisterListener(this);watching=false
  detach(handle);detach(shade)
  status.value=-1;sync();stopSelf()
 }
 override fun onDestroy(){
  instance=null;handler.removeCallbacksAndMessages(null)
  sensors.unregisterListener(this);unregisterReceiver(receiver)
  getSystemService(AppOpsManager::class.java).stopWatchingMode(permission)
  detach(handle);detach(shade);status.value=-1;sync();super.onDestroy()
 }
 private fun notice(level:Int)=Notification.Builder(this,"control")
  .setSmallIcon(R.drawable.shield).setOngoing(true).setOnlyAlertOnce(true)
  .setContentTitle(if(level>0)tr("سِتر • قوة التأثير $level%","Sitr • Effect $level%")else tr("سِتر • انتظار","Sitr • Standby"))
  .setContentIntent(PendingIntent.getActivity(this,0,Intent(this,Main::class.java),PendingIntent.FLAG_IMMUTABLE))
  .apply{
   for((cmd,label) in mapOf("stop" to tr("إيقاف الكل","Stop all"),"down" to "−","up" to "+"))
    addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?,label,action(cmd)).build())
  }.build()
}

