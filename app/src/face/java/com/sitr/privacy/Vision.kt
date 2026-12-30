package com.sitr.privacy

import android.Manifest
import android.content.*
import android.os.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.*
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.*

const val hasFace=true
@androidx.annotation.OptIn(ExperimentalGetImage::class)
@Composable fun Main.Vision(saving:Boolean){
 var running by remember{mutableStateOf(false)}
 var state by remember{mutableStateOf("")}
 var system by remember{mutableStateOf(saving)}
 val ask=rememberLauncherForActivityResult(RequestPermission()){running=it}
 DisposableEffect(Unit){
  val observer=LifecycleEventObserver{_,e->if(e==Lifecycle.Event.ON_PAUSE)running=false}
  lifecycle.addObserver(observer)
  val receiver=object:BroadcastReceiver(){
   override fun onReceive(c:Context,i:Intent){system=config.value.saving();if(system)running=false}
  }
  val filter=IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
  if(Build.VERSION.SDK_INT>=33)registerReceiver(receiver,filter,Context.RECEIVER_NOT_EXPORTED)else registerReceiver(receiver,filter)
  onDispose{lifecycle.removeObserver(observer);unregisterReceiver(receiver)}
 }
 Note(tr("يعمل فقط هنا وأثناء ظهور الصفحة. تُحلّل الكاميرا الأمامية عدد الوجوه محلياً دون حفظ الصور أو تحديد الهوية. قد يخطئ الكشف.","Only while this page is visible. The front camera counts faces locally without saving images or identifying anyone. Detection may be wrong."))
 if(saving||system){Note(tr("متوقف لتوفير الطاقة","Disabled for power saving"));return}
 if(!running){
  Act(tr("أوافق على تشغيل الكاميرا لهذه الجلسة","I agree to use the camera this session")){
   if(checkSelfPermission(Manifest.permission.CAMERA)==android.content.pm.PackageManager.PERMISSION_GRANTED)running=true else ask.launch(Manifest.permission.CAMERA)
  }
  return
 }
 Text(tr("الكاميرا • جلسة نشطة","Camera • Active session"),color=MaterialTheme.colorScheme.error)
 Label(state)
 Act(tr("إيقاف الكاميرا","Stop camera")){running=false}
 DisposableEffect(Unit){
  state=tr("بدء التشغيل","Starting")
  val detector=FaceDetection.getClient(FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST).build())
  val future=ProcessCameraProvider.getInstance(this@Vision)
  var closed=false
  val analysis=ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
  var last=0L
  analysis.setAnalyzer(mainExecutor){frame->
   val image=frame.image
   val now=SystemClock.elapsedRealtime()
   if(image==null||closed||now-last<800)frame.close() else{
    last=now
    runCatching{
     detector.process(InputImage.fromMediaImage(image,frame.imageInfo.rotationDegrees))
      .addOnSuccessListener{if(!closed)state=if(it.size>1)tr("تنبيه • أكثر من وجه","Alert • Multiple faces")else tr("عدد الوجوه: ","Face count: ")+it.size}
      .addOnFailureListener{report(it);running=false}
      .addOnCompleteListener{frame.close()}
    }.onFailure{frame.close();report(it);running=false}
   }
  }
  future.addListener({
   if(!closed)runCatching{future.get().bindToLifecycle(this@Vision,CameraSelector.DEFAULT_FRONT_CAMERA,analysis)}
    .onFailure{report(it);running=false}
  },mainExecutor)
  onDispose{closed=true;analysis.clearAnalyzer();if(future.isDone)runCatching{future.get().unbind(analysis)}.exceptionOrNull()?.let(::report);detector.close()}
 }
}
