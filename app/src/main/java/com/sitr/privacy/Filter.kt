package com.sitr.privacy

import android.content.Context
import android.graphics.*
import android.view.View
import android.os.Build
import android.hardware.input.InputManager

fun cap()=if(Build.VERSION.SDK_INT>=31)minOf(.76f,app.getSystemService(InputManager::class.java).maximumObscuringOpacityForTouch) else .76f
fun strength(level:Int,limit:Float)=level.coerceIn(0,100)*limit.coerceIn(0f,.76f)/100f
class Filter(context:Context):View(context){
 private val p=Paint(Paint.ANTI_ALIAS_FLAG)
 private val box=RectF()
 private val path=Path()
 private fun gradient(x:Float,y:Float,u:Float,v:Float,fill:Int,color:Int,soft:Int)=
  LinearGradient(x,y,u,v,intArrayOf(fill,fill,color and 0xffffff),
   floatArrayOf(0f,(100-soft)*.0099f,1f),Shader.TileMode.CLAMP)
 private val gradients=mutableMapOf<String,LinearGradient>()
 override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){gradients.clear()}
 var style:Config=emptyMap()
  set(value){if(value!=field){field=value;gradients.clear();invalidate()}}
 override fun onDraw(canvas:Canvas){
  val c=style
  val w=width.toFloat();val h=height.toFloat()
  if(w<=0||h<=0)return
  p.shader=null
  val tint=c.v("color")
  val heat=if(c.v("mode")==3)maxOf(c.v("warm"),50)else c.v("warm")
  val color=Color.rgb((Color.red(tint)+heat).coerceAtMost(255),(Color.green(tint)+heat/3).coerceAtMost(255),Color.blue(tint))
  p.color=color
  when(c.v("mode")){
   2->{
    val dx=w*c.v("width")/200;val dy=h*c.v("height")/200
    val x=dx+(w-2*dx)*c.v("x")/100;val y=dy+(h-2*dy)*c.v("y")/100
    box.set(x-dx,y-dy,x+dx,y+dy)
    path.rewind();path.apply{
     fillType=Path.FillType.EVEN_ODD
     addRect(0f,0f,w,h,Path.Direction.CW)
     when(c.v("shape")){
      0->addRoundRect(box,dy*.3f,dy*.3f,Path.Direction.CW)
      1->addOval(box,Path.Direction.CW)
      else->addRect(box,Path.Direction.CW)
     }
    }
    canvas.drawPath(path,p)
   }
   1->{
    p.alpha=36;canvas.drawPaint(p)
    val span=c.v("edge")/200f
    fun edge(k:String,x:Float,y:Float,u:Float,v:Float){
     val a=c.v(k)*255/100
     if(a==0)return
     val fill=(color and 0xffffff) or (a shl 24)
     p.shader=gradients.getOrPut(k){gradient(x,y,u,v,fill,color,c.v("soft"))}
     p.alpha=255;canvas.drawRect(0f,0f,w,h,p)
    }
    edge("left",0f,0f,w*span,0f);edge("right",w,0f,w*(1-span),0f)
    edge("top",0f,0f,0f,h*span);edge("bottom",0f,h,0f,h*(1-span))
   }
   else->canvas.drawPaint(p)
  }
 }
}




