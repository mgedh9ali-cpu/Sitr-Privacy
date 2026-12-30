package com.sitr.privacy

import android.app.*
import android.appwidget.AppWidgetManager
import android.content.*
import android.content.pm.*
import android.graphics.drawable.Icon
import android.hardware.biometrics.*
import androidx.core.net.toUri
import android.os.*
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.*
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.*
import java.time.*

class Hub:ViewModel(){
 val settings:kotlinx.coroutines.flow.StateFlow<Config> = config
 val current=status
 var page by mutableIntStateOf(0)
}

class Main:ComponentActivity(){
 var authenticated by mutableStateOf(false)
 var revision by mutableIntStateOf(0)
 private var cancel:CancellationSignal?=null
 private var pending:Config?=null
 val export=registerForActivityResult(CreateDocument("application/json")){uri->
  if(uri!=null)runCatching{requireNotNull(contentResolver.openOutputStream(uri,"wt")).bufferedWriter().use{it.write(config.value.exported().json())}
   toast(tr("تم الحفظ","Saved"))}.onFailure(::report)
 }
 val load=registerForActivityResult(OpenDocument()){uri->
  if(uri!=null)runCatching{
   val bytes=requireNotNull(contentResolver.openInputStream(uri)).use{input->
    val buffer=ByteArray(131073);var count=0
    while(count<buffer.size){val n=input.read(buffer,count,buffer.size-count);if(n<0)break;count+=n}
    require(count<buffer.size);buffer.copyOf(count)
   }
   pending=parse(bytes.decodeToString(),true).also{require(it.v("start")!=it.v("end"))}
   if(!config.value.on("lock"))applyImport()
  }.onFailure(::report)
 }
 fun applyImport(){
  pending?.let{val lock=config.value.v("lock");runCommand("stop");change(it+("lock" to lock),config.value.keys);pending=null;toast(tr("استُوردت الإعدادات والتشغيل متوقف","Imported with automation off"))}
 }
 val notifications=registerForActivityResult(RequestPermission()){revision++}
 fun toast(s:String)=Toast.makeText(this,s,Toast.LENGTH_SHORT).show()
 fun go(action:String,data:android.net.Uri?=null){
  runCatching{startActivity(Intent(action,data))}.onFailure{startActivity(Intent(Settings.ACTION_SETTINGS))}
 }
 fun unlock(enable:Boolean=false){
  val signal=CancellationSignal();cancel=signal
  val builder=BiometricPrompt.Builder(this).setTitle(tr("فتح إعدادات سِتر","Unlock Sitr settings"))
  if(Build.VERSION.SDK_INT>=30)builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
  else @Suppress("DEPRECATION") builder.setDeviceCredentialAllowed(true)
  builder.build().authenticate(signal,mainExecutor,object:BiometricPrompt.AuthenticationCallback(){
   override fun onAuthenticationSucceeded(result:BiometricPrompt.AuthenticationResult){
    authenticated=true;if(enable)set("lock",1);applyImport()
   }
   override fun onAuthenticationError(code:Int,msg:CharSequence){toast(msg.toString())}
  })
 }
 override fun onStop(){authenticated=false;super.onStop()}
 override fun onDestroy(){cancel?.cancel();super.onDestroy()}
 override fun onResume(){super.onResume();revision++}
 override fun onCreate(savedInstanceState:Bundle?){
  super.onCreate(savedInstanceState);enableEdgeToEdge()
  
  setContent{
   val vm:Hub=viewModel()
   val c by vm.settings.collectAsState()
   val level by vm.current.collectAsState()
   val err by error.collectAsState()
   val dark=when(c.v("theme")){0->isSystemInDarkTheme();1->false;else->true}
   val scheme=when{
    Build.VERSION.SDK_INT>=31&&c.on("dynamic")->if(dark)dynamicDarkColorScheme(this)else dynamicLightColorScheme(this)
    dark->darkColorScheme(primary=Color(0xff75b8ff),background=if(c.v("theme")==3)Color.Black else Color(0xff090b0e),surface=Color(0xff15191f),onBackground=Color(0xfff5f7fa))
    else->lightColorScheme(primary=Color(0xff1959b9),background=Color(0xfff5f6f8))
   }
   key(c.v("language")){
   CompositionLocalProvider(LocalLayoutDirection provides if(arabic())LayoutDirection.Rtl else LayoutDirection.Ltr){
   MaterialTheme(colorScheme=scheme){
    Surface(Modifier.fillMaxSize(),color=scheme.background){
     val page=vm.page
     SideEffect {
      if(c.on("lock")||page in listOf(4,5,9))window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
      else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
     }
     BackHandler(page!=0){vm.page=0}
     Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal=18.dp)){
      Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
       if(page!=0)TextButton({vm.page=0}){Text(tr("رجوع","Back"))}
       if(page==0)TextButton({set("language",if(arabic())2 else 1);sync()}){Text(tr("EN","عربي"))}
       Text(if(page==0)tr("سِتر","Sitr Privacy")else titles()[page],Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
       if(level>=0||c.on("schedule"))TextButton({runCommand("stop")}){Text(tr("إيقاف الكل","Stop all"),color=scheme.error)}
       if(page==0)TextButton({vm.page=8}){Text(tr("الإعدادات","Settings"))}
      }
      if(err.isNotEmpty())TextButton({error.value=""}){Text(tr("تعذرت العملية • ","Operation failed • ")+err)}
      if(c.on("lock")&&!authenticated) {
       Act(tr("فتح القفل","Unlock")){unlock()}
      }else key(page,if(page==9)0 else revision){
       Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
        when(page){
         0->Home(c,level,vm)
         1->Editor(c)
         2->ProfilesPage(c)
         3->Scheduling(c)
         4->Applications(c)
         5->InboxPage()
         6->Integration()
         7->Diagnostics(c,level)
         8->Preferences(c)
         9->Vision(c.saving())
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
}}
fun titles()=listOf("",tr("مختبر التأثير والستارة","Effect & curtain lab"),tr("ملفات الاستخدام","Profiles"),tr("الجدولة والمؤقت","Schedule & timer"),tr("حسب التطبيق","App rules"),tr("خصوصية الإشعارات","Notification privacy"),tr("الاختصارات والويدجت","Tiles & widgets"),tr("التشخيص والتوافق","Diagnostics & support"),tr("الإعدادات والطاقة","Settings & power"),tr("تنبيه الوجه الإضافي","Extra face alert"))
@Composable fun Act(s:String,f:()->Unit){FilledTonalButton(f,Modifier.fillMaxWidth(),shape=RoundedCornerShape(16.dp)){Text(s)}}
@Composable fun Note(s:String){Text(s,style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)}
@Composable fun Label(s:String){Text(s,style=MaterialTheme.typography.titleMedium,color=MaterialTheme.colorScheme.primary)}
@Composable fun Toggle(s:String,b:Boolean,f:(Boolean)->Unit){
 Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Text(s,Modifier.weight(1f));Switch(b,f)}
}
@Composable fun Choice(items:List<String>,n:Int,f:(Int)->Unit){
 Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
  items.forEachIndexed{i,s->FilterChip(i==n,{f(i)},{Text(s)})}
 }
}
@Composable fun Slide(s:String,n:Int,range:IntRange=0..100,f:(Int)->Unit){
 Column{Text("$s  ·  $n");val slider=remember(range){SliderState(n.toFloat(),trackRange=range.first.toFloat()..range.last.toFloat())};SideEffect{slider.value=n.toFloat()};Slider(slider,{slider.value=it;f(it.toInt())})}
}
@Composable fun Main.Overlay(){
 if(!allowed()){
  Note(tr("يحتاج التعتيم إلى السماح بالظهور فوق التطبيقات. قد تحجبه نوافذ النظام والتطبيقات المحمية.","Allow display over other apps for dimming. Protected apps and system windows may block it."))
  Act(tr("السماح بالظهور","Allow overlay")){go(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,"package:$packageName".toUri())}
 }
}
@Composable fun Main.Home(c:Config,level:Int,vm:Hub){
 val on=level>0
 val hue=if(on)Color(0xff35c98b)else MaterialTheme.colorScheme.primary
 Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface),shape=RoundedCornerShape(28.dp)){
  Column(Modifier.fillMaxWidth().padding(18.dp),horizontalAlignment=Alignment.CenterHorizontally){
   Box(Modifier.size(116.dp).border(2.dp,hue,CircleShape).background(hue.copy(alpha=.08f),CircleShape)
    .clickable{if(c.on("buzz"))window.decorView.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
     if(allowed()||level>=0)runCommand("toggle")else go(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,"package:$packageName".toUri())},contentAlignment=Alignment.Center){
    Icon(painterResource(R.drawable.shield),tr("تبديل الخصوصية","Toggle privacy"),Modifier.size(68.dp),tint=hue)
   }
   Spacer(Modifier.height(10.dp))
   Text(when{on->tr("التأثير نشط","Effect active")+" · $level%";level==0->tr("انتظار • بلا تأثير","Standby • No effect");else->tr("متوقف","Off")},color=hue)
   Slide(tr("قوة التأثير","Effect strength"),c.v(key("level"))){set(key("level"),it)}
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
    for(n in 0..100 step 20) Text("$n",Modifier.clip(CircleShape).background(if(n==c.v(key("level")))hue.copy(alpha=.2f)else Color.Transparent).clickable{set(key("level"),n)}.padding(10.dp),color=hue)
   }
   Note(tr("القوة للتعتيم فقط. لا تتغير زاوية الرؤية.","Strength controls dimming only. Viewing angles do not change."))
  }
 }
 Overlay()
 if(allowed())Button({runCommand("panic")},Modifier.fillMaxWidth(),colors=ButtonDefaults.buttonColors(containerColor=MaterialTheme.colorScheme.error)){Text(tr("طوارئ • أقصى تعتيم آمن","Emergency • Maximum dimming"))}
 if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
  Act(tr("السماح بإشعار التحكم والإيقاف","Allow control and stop notification")){notifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)}
 }
 titles().forEachIndexed{i,t->if(i==1)Label(tr("التأثير والتشغيل","Display & automation")) else if(i==5)Label(tr("النظام والخصوصية","System & privacy"));if(i>0&&(i!=9||hasFace))ListItem(modifier=Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable{vm.page=i},trailingContent={Text(if(arabic())"‹" else "›")}){Text(t)}}
}








