package io.woomi.vpn

import android.animation.ValueAnimator
import android.content.Context
import android.hardware.*
import android.media.*
import android.opengl.GLSurfaceView
import android.os.*
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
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
    private external fun destroyScene(id:Long)
    private external fun frame(id:Long,w:Int,h:Int,params:FloatArray)
    private var scene=0L
    private var sw=0
    private var sh=0
    private var last=0L
    private val a=FloatArray(14)
    private val sensors=ctx.getSystemService(SensorManager::class.java)
    @Volatile var color=Color.Black
    @Volatile var phase=Phase.OFF
    @Volatile var detail=2
    @Volatile var tilt=true
    @Volatile var animate=true
    @Volatile private var lean=0f
    @Volatile private var yaw=0f
    @Volatile private var pointerX=0f
    @Volatile private var pointerY=0f
    @Volatile private var stretch=0f
    @Volatile private var down=false
    @Volatile private var interaction=0L
    @Volatile private var tapped=-5000L
    @Volatile private var spin=-5000L
    private var originX=0f
    private var originY=0f
    private var draggingCord=false
    private var tapBefore=0L
    private var startAngle=0f
    var react: (Int)->Unit = {}
    var toggle: ()->Unit = {}
    var swipe: ()->Unit = {}
    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8,8,8,8,24,0)
        setRenderer(this)
        renderMode=RENDERMODE_WHEN_DIRTY
        isClickable=true
        preserveEGLContextOnPause=true
    }
    fun listen(enabled:Boolean){
        sensors.unregisterListener(this)
        if(enabled && tilt && animate) sensors.getDefaultSensor(Sensor.TYPE_GRAVITY)?.let{
            sensors.registerListener(this,it,SensorManager.SENSOR_DELAY_UI)
        }
    }
    override fun onSensorChanged(e:SensorEvent){lean=(-e.values[0]*.026f).coerceIn(-.17f,.17f)}
    override fun onAccuracyChanged(s:Sensor?,i:Int){}
    override fun onSurfaceCreated(gl:GL10?,config:EGLConfig?){
        if(scene!=0L)destroyScene(scene)
        scene=initScene()
    }
    override fun onSurfaceChanged(gl:GL10?,w:Int,h:Int){sw=w;sh=h}
    override fun onDetachedFromWindow(){
        listen(false)
        queueEvent{if(scene!=0L){destroyScene(scene);scene=0L}}
        super.onDetachedFromWindow()
    }
    override fun onDrawFrame(gl:GL10?){
        if(scene==0L || sw==0 || sh==0)return
        val now=SystemClock.uptimeMillis()
        val dt=((now-last)/1000f).coerceIn(.001f,.085f)
        last=now
        fun smooth(i:Int,value:Float,k:Float=11f){a[i]+=(value-a[i])*min(1f,dt*k)}
        val active=animate && detail>0
        if(active)a[0]=(a[0]+dt)%2000f else a[0]=0f
        val t=a[0]
        val elapsed=(now-tapped)*.001f
        val holding=down||now-interaction<1250L
        val turn=((now-spin)*.001f).coerceIn(0f,1f)
        val idle=.055f*sin(t*1.8f)-.075f
        if(!holding && abs(a[1]-idle)>PI.toFloat()) a[1]-=sign(a[1]-idle)*2f*PI.toFloat()
        smooth(1,if(holding)yaw else idle,if(down)20f else 4f)
        smooth(2,if(tilt && active)lean else 0f)
        smooth(3,if(holding)pointerX else sin(t*1.16f)*.46f+.11f)
        smooth(4,if(holding)pointerY else cos(t*.91f)*.29f)
        a[5]=if(active && elapsed<.55f) sin(elapsed*5.71f).coerceAtLeast(0f) else 0f
        smooth(6,stretch,18f)
        smooth(7,if(phase==Phase.ONLINE)1f else 0f,if(active)6f else 1000f)
        smooth(8,if(phase==Phase.CHECKING || phase==Phase.STARTING)1f else 0f)
        smooth(9,if(active && elapsed<1.12f)1f else 0f,10f)
        a[10]=color.red;a[11]=color.green;a[12]=color.blue;a[13]=detail.toFloat()
        val orig=a[1]
        if(turn<1f && active)a[1]+=6.283185f*turn*turn*(3f-2f*turn)
        frame(scene,sw,sh,a)
        a[1]=orig
    }
    override fun performClick():Boolean{
        super.performClick()
        val now=SystemClock.uptimeMillis()
        if(now-tapBefore<340L)spin=now else tapped=now
        tapBefore=now
        react(4);requestRender()
        return true
    }
    override fun onTouchEvent(e:MotionEvent):Boolean{
        val unit=min(width/3.38f,height/3.94f).coerceAtLeast(1f)
        val x=(e.x-width*.5f)/unit
        val y=(e.y-height*.5f)/unit
        val dx=x-originX; val dy=y-originY
        val d=hypot(dx,dy)
        pointerX=x.coerceIn(-1f,1f);pointerY=(-y).coerceIn(-1f,1f)
        val now=SystemClock.uptimeMillis()
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN->{
                parent?.requestDisallowInterceptTouchEvent(true)
                if(now-interaction>1250L) yaw=-.075f
                originX=x;originY=y;startAngle=yaw
                draggingCord=abs(x)<.41f && y in .12f..1.12f && abs(yaw)<.6f
                down=true
            }
            MotionEvent.ACTION_MOVE->{
                if(draggingCord) stretch=(d/.79f).coerceIn(0f,1f)
                else yaw=(startAngle+dx*2.7f).coerceIn(-7f,7f)
            }
            MotionEvent.ACTION_CANCEL,MotionEvent.ACTION_UP->{
                down=false
                if(e.actionMasked==MotionEvent.ACTION_UP) {
                    if(draggingCord && d>.62f && (dy>.43f || abs(dx)>.48f)) {react(1);toggle()}
                    else if(d<.085f) {
                        if(phase==Phase.ONLINE && y in .04f.. .43f && abs(x)<.4f)toggle()
                        else performClick()
                    } else if(!draggingCord && dy<-.95f && abs(dx)<.3f)swipe()
                }
                stretch=0f
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        interaction=now;requestRender();return true
    }
}

@Composable
fun Pet(s:Live, modifier:Modifier, onSwipe:()->Unit, toggle:()->Unit) {
    LocalRevision.current
    val host=LocalHost.current
    val sounds=LocalSounds.current
    val v=host.vault
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val scene=remember(host){Theatre(host)}
    val fx=v.num("fx",2)
    val motion=fx>0 && ValueAnimator.areAnimatorsEnabled() && !host.getSystemService(PowerManager::class.java).isPowerSaveMode
    val bg=MaterialTheme.colorScheme.background
    val tilt=v.yes("tilt",true)
    val label=t("Вуми. Коснись лапки или поверни пальцем","Woomi. Tap or drag to rotate")
    AndroidView(factory={scene},modifier=modifier,update={
        it.phase=s.phase;it.detail=fx;it.animate=motion;it.color=bg
        it.tilt=tilt;it.toggle=toggle;it.swipe=onSwipe;it.contentDescription=label
        it.react={ i ->
            if(v.yes("haptic",true))it.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            sounds.play(i)
        }
        it.requestRender()
    })
    DisposableEffect(scene,lifecycle,tilt,motion,fx){
        val handler=Handler(Looper.getMainLooper())
        val loop=object:Runnable{
            override fun run(){
                scene.requestRender()
                handler.postDelayed(this,if(!motion)180L else when(fx){3->16L;1->50L;else->32L})
            }
        }
        val observer=LifecycleEventObserver{_,event->
            when(event){
                Lifecycle.Event.ON_RESUME->{scene.onResume();scene.listen(true);handler.post(loop)}
                Lifecycle.Event.ON_PAUSE->{handler.removeCallbacks(loop);scene.listen(false);scene.onPause()}
                else->Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer);handler.removeCallbacks(loop);scene.listen(false) }
    }
}
