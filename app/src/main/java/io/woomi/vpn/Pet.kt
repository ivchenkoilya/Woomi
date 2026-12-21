package io.woomi.vpn

import android.animation.ValueAnimator
import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.view.Surface
import android.hardware.*
import android.media.*
import android.opengl.GLSurfaceView
import android.opengl.GLES30.*
import android.opengl.GLUtils
import android.graphics.BitmapFactory
import android.os.*
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.Choreographer
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.*

class Feedback(val ctx: Context) {
    private val pool =
        SoundPool.Builder()
            .setMaxStreams(3)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .build()
    private val sounds =
        listOf(R.raw.tick, R.raw.rustle, R.raw.tuck, R.raw.untie, R.raw.pop).map {
            pool.load(ctx, it, 1)
        }

    fun play(index: Int) {
        val v = ctx.vault
        if (!v.yes("sound", true)) return
        val volume = v.num("volume", 40) / 100f
        pool.play(sounds[index], volume, volume, 1, 0, 1f)
    }

    fun close() = pool.release()
}

val LocalSounds = staticCompositionLocalOf<Feedback> { error("No sound context") }

// Only the GL thread touches native scene state. Gesture targets are sampled at frame boundaries.
class Theatre(ctx:Context): GLSurfaceView(ctx), GLSurfaceView.Renderer, SensorEventListener {
    companion object { init { System.loadLibrary("stage") } }
    private external fun initScene(): Long
    private external fun destroyScene(id:Long,current:Boolean)
    private external fun frame(id:Long,w:Int,h:Int,params:FloatArray)
    private val textures=IntArray(4)
    @Volatile var mascot=true
    private var scene=0L
    private var sw=0
    private var sh=0
    private var last=0L
    private val alive=Alive()
    private val a=alive.a
    private val sensors=ctx.getSystemService(SensorManager::class.java)
    @Volatile var color=Color.Black
    @Volatile var phase=Phase.OFF
        set(value){
            if(field!=value){field=value;lastInput=SystemClock.uptimeMillis()}
        }
    @Volatile var detail=2
    @Volatile var tilt=true
    @Volatile var animate=true
    @Volatile private var lean=0f
    @Volatile var backgroundMotion=true
    @Volatile var intensity=1f
    @Volatile private var pointerX=0f
    @Volatile private var pointerY=0f
    @Volatile private var lastInput=SystemClock.uptimeMillis()
    @Volatile private var tapped=-5000L
    var react: (Int)->Unit = {}
    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8,8,8,8,0,0)
        setRenderer(this)
        renderMode=RENDERMODE_WHEN_DIRTY
        isClickable=true
        preserveEGLContextOnPause=true
    }
    // Cap fill rate on QHD displays, without stretching or resizing on a phase change.
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
        super.onSizeChanged(w,h,oldw,oldh)
        if(w<=0 || h<=0)return
        val scale=minOf(1f, (if(detail>=3)1440f else if(detail==1)720f else 1080f)/w, (if(detail>=3)1650f else 1320f)/h)
        if(scale<1f)holder.setFixedSize((w*scale).roundToInt(),(h*scale).roundToInt())
        else holder.setSizeFromLayout()
    }
    fun listen(enabled:Boolean){
        sensors.unregisterListener(this)
        if(!enabled)lean=0f
        if(enabled && tilt && animate) sensors.getDefaultSensor(Sensor.TYPE_GRAVITY)?.let{
            sensors.registerListener(this,it,SensorManager.SENSOR_DELAY_UI)
        }
    }
    override fun onSensorChanged(e:SensorEvent){lean=(-e.values[0]*.026f).coerceIn(-.17f,.17f)}
    override fun onAccuracyChanged(s:Sensor?,i:Int){}
    override fun onSurfaceCreated(gl:GL10?,config:EGLConfig?){
        if(scene!=0L)destroyScene(scene,false)
        scene=initScene()
        val small=detail==1 || context.getSystemService(android.app.ActivityManager::class.java).isLowRamDevice
        val options=BitmapFactory.Options().apply{inScaled=false;inSampleSize=if(small)2 else 1}
        glGenTextures(4,textures,0)
        intArrayOf(R.drawable.dusk,R.drawable.aurora,R.drawable.plush,R.drawable.hello).forEachIndexed { i,id ->
            glActiveTexture(GL_TEXTURE0+i)
            glBindTexture(GL_TEXTURE_2D,textures[i])
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR_MIPMAP_LINEAR)
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE)
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE)
            val bmp=BitmapFactory.decodeResource(resources,id,options)
            GLUtils.texImage2D(GL_TEXTURE_2D,0,bmp,0)
            glGenerateMipmap(GL_TEXTURE_2D)
            bmp.recycle()
        }
    }
    fun matchDisplay(){
        // Hint only. Adaptive-refresh devices always retain the final rate decision.
        val target=when{!animate->0f;detail>=3->120f;detail==1->30f;else->60f}
        if(holder.surface.isValid)runCatching{
            holder.surface.setFrameRate(target,Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
        }
    }
    override fun onSurfaceChanged(gl:GL10?,w:Int,h:Int){sw=w;sh=h;matchDisplay()}
    override fun onDetachedFromWindow(){
        listen(false)
        queueEvent{if(scene!=0L){destroyScene(scene,true);glDeleteTextures(4,textures,0);scene=0L}}
        super.onDetachedFromWindow()
    }
    override fun onDrawFrame(gl:GL10?){
        if(scene==0L || sw==0 || sh==0)return
        val now=SystemClock.uptimeMillis()
        val time=System.nanoTime()
        val dt=if(last==0L) .016f else ((time-last)*1e-9f).coerceIn(.001f,.15f)
        last=time
        val active=animate && detail>0
        alive.update(if(active)dt else 0f,phase,(now-tapped)*.001f,(now-lastInput)*.001f,
            pointerX,pointerY,if(tilt && backgroundMotion)lean else 0f,if(active) intensity else 0f,backgroundMotion)
        a[10]=color.red;a[11]=color.green;a[12]=color.blue;a[13]=if(mascot)detail.toFloat() else -1f
        frame(scene,sw,sh,a)
    }
    override fun performClick():Boolean{
        super.performClick()
        tapped=SystemClock.uptimeMillis()
        lastInput=tapped
        react(4);requestRender()
        return true
    }
    override fun onTouchEvent(e:MotionEvent):Boolean {
        if(!mascot)return false
        if(e.actionMasked==MotionEvent.ACTION_DOWN){
            pointerX=(e.x/width.coerceAtLeast(1)*2-1).coerceIn(-1f,1f)
            pointerY=(1-e.y/height.coerceAtLeast(1)*2).coerceIn(-1f,1f)
        }
        return super.onTouchEvent(e)
    }
}

@Composable
fun Pet(s:Live, modifier:Modifier) {
    LocalRevision.current
    val host=LocalHost.current
    val show=host.vault.yes("mascot",true)
    val sky=host.vault.yes("sky",true)
    val sounds=LocalSounds.current
    val v=host.vault
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val scene=remember(host){Theatre(host)}
    val power=remember(host){host.getSystemService(PowerManager::class.java)}
    var saving by remember{mutableStateOf(power.isPowerSaveMode)}
    DisposableEffect(host){
        val receiver=object:BroadcastReceiver(){
            override fun onReceive(context:Context,intent:Intent){saving=power.isPowerSaveMode}
        }
        host.registerReceiver(receiver,IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED))
        onDispose{host.unregisterReceiver(receiver)}
    }
    val fx=if(saving)minOf(1,v.num("fx",2)) else v.num("fx",2)
    val motion=(show || sky) && fx>0 && v.num("motion",100)>0 && ValueAnimator.areAnimatorsEnabled()
    val bg=MaterialTheme.colorScheme.background
    val tilt=sky && v.yes("tilt",true)
    val label=t("Поздороваться с Вуми","Say hello to Woomi")
    AndroidView(factory={scene},modifier=modifier,update={
        it.mascot=show;it.isClickable=show;it.phase=s.phase;it.detail=fx;it.animate=motion;it.color=bg
        it.tilt=tilt;it.backgroundMotion=sky;it.intensity=v.num("motion",100)/100f;it.contentDescription=if(show)label else null
        it.react={ i ->
            if(v.yes("haptic",true))it.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            sounds.play(i)
        }

        if(!motion)it.requestRender()
    })
    DisposableEffect(scene,lifecycle,tilt,motion,fx){
        val clock=Choreographer.getInstance()
        // GLSurfaceView coalesces requests when the GPU is busy. No timer or render queue backlog.
        val loop=object:Choreographer.FrameCallback {
            var last=0L
            override fun doFrame(time:Long){
                val interval=when {
                    fx>=3 -> 0L
                    fx==1 -> 30_000_000L
                    (scene.display?.refreshRate ?: 60f)<110f -> 0L
                    else -> 14_000_000L
                }
                if(time-last>=interval) { scene.requestRender(); last=time }
                clock.postFrameCallback(this)
            }
        }
        val observer=LifecycleEventObserver{_,event->
            when(event){
                Lifecycle.Event.ON_RESUME->{scene.onResume();scene.listen(true);scene.matchDisplay();if(motion)clock.postFrameCallback(loop) else scene.requestRender()}
                Lifecycle.Event.ON_PAUSE->{clock.removeFrameCallback(loop);scene.listen(false);scene.onPause()}
                else->Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer);clock.removeFrameCallback(loop);scene.listen(false) }
    }
}
