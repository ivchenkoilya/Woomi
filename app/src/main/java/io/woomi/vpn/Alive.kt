package io.woomi.vpn

import kotlin.math.*
import kotlin.random.Random

enum class Mood { IDLE, CURIOUS, CONNECTING, CONNECTED, PROTECTED, RECONNECTING, ERROR, DISCONNECTING, SLEEP }

fun mood(phase: Phase, age: Float, tap: Float, inactive: Float): Mood = when {
    phase == Phase.STOPPING -> Mood.DISCONNECTING
    phase == Phase.LOST || phase == Phase.WAITING -> Mood.RECONNECTING
    phase == Phase.STARTING || phase == Phase.CHECKING -> Mood.CONNECTING
    phase == Phase.ONLINE && age < 2.25f -> Mood.CONNECTED
    tap < 1.65f -> Mood.CURIOUS
    phase == Phase.FAILED -> Mood.ERROR
    inactive > 65f -> Mood.SLEEP
    phase == Phase.ONLINE -> Mood.PROTECTED
    else -> Mood.IDLE
}

// Render thread only. Array indices are shared with Theatre_frame in studio/alive.cpp.
class Alive(private val random: Random = Random.Default) {
    val a = FloatArray(25)
    private var t=0f
    private var raised=0f
    private var last=Phase.OFF
    private var changed=0f
    private var lookAt=1.15f
    private var lookStart=0f
    private var lookDuration=1f
    private var fromX=0f
    private var fromY=0f
    private var targetX=0f
    private var targetY=0f
    private var waveDuration=4.4f
    private var blinkAt=1.2f+random.nextFloat()*.7f
    private var waveAt=5.5f+random.nextFloat()*3.5f
    private var gx=0f
    private var gy=0f
    private var variant=0f
    private var previousTap=10f
    private val offset=random.nextFloat()*15
    fun update(frameTime:Float,phase:Phase,tap:Float,inactive:Float,x:Float,y:Float,lean:Float,amount:Float,background:Boolean){
        // Resume without consuming a whole gesture on the first frame after a stall.
        val dt=frameTime.coerceIn(0f,.05f)
        if(phase!=last){
            last=phase; changed=t;variant=random.nextFloat()
        }
        if(tap<previousTap)variant=random.nextFloat()
        previousTap=tap
        t+=dt
        val age=t-changed
        val state=mood(phase,age,tap,inactive)
        val idle=state==Mood.IDLE || state==Mood.PROTECTED
        val focus=state==Mood.CURIOUS
        val sleep=state==Mood.SLEEP
        val win=state==Mood.CONNECTED
        val worried=state==Mood.RECONNECTING
        val failed=state==Mood.ERROR
        val busy=state==Mood.CONNECTING
        if(t>=lookAt){
            fromX=gx;fromY=gy
            targetX=(random.nextFloat()-.5f)*.98f
            targetY=(random.nextFloat()-.5f)*.60f
            lookDuration=1.18f+random.nextFloat()*.72f
            lookStart=t
            lookAt=t+lookDuration+2.6f+random.nextFloat()*3.6f
        }
        // Zero velocity and acceleration at both ends of an idle gaze.
        fun ease(v:Float):Float {
            val u=v.coerceIn(0f,1f)
            return u*u*u*(10f+u*(6f*u-15f))
        }
        val drift=ease((t-lookStart)/lookDuration)
        gx=fromX+(targetX-fromX)*drift
        gy=fromY+(targetY-fromY)*drift
        if(t>=blinkAt+.34f)blinkAt=t+3.8f+random.nextFloat()*3.55f
        if(t>waveAt+waveDuration){
            waveAt=t+17+random.nextFloat()*19
            waveDuration=4.1f+random.nextFloat()*1.2f
        }
        val wavePhase=(t-waveAt)/waveDuration
        val wave=ease(wavePhase/.43f)*ease((1f-wavePhase)/.46f)
        fun follow(i:Int,target:Float,k:Float=6f){
            a[i]+= (target-a[i])*(if(amount==0f)1f else 1-exp(-dt*k))
        }
        val breath=t*.466f+.067f*sin(t*.37f+offset)
        val glance=when {focus->x;worried->sin(age*(2.9f+variant));busy->gx*.32f;else->gx}
        val bow=when {sleep->1f;failed->.62f+variant*.2f;else->0f}
        a[0]=breath
        follow(1,(glance*.19f+.071f*sin(t*.66f+offset))*amount,2.1f)
        follow(2,(lean+.043f*sin(t*.79f)+.018f*cos(t*.45f)+if(focus)(variant-.5f)*.43f else 0f)*amount,2.6f)
        follow(3,glance*amount,if(focus)6f else 3.8f)
        follow(4,(when{focus->y+.3f;busy->-.36f;win->.42f;else->gy-bow*.62f})*amount,if(focus)6f else 3.8f)
        follow(5,amount*when {win->ease(age/.50f)*ease((1.24f-age)/.74f)*(1.2f+variant*.45f);focus->1.12f*ease(tap/.45f)*ease((1.02f-tap)/.57f);else->0f},10f)
        follow(6,if(busy).12f+.08f*sin(t*3) else 0f)
        follow(7,when {phase==Phase.ONLINE->1f;worried && a[7]>.14f->.14f;else->0f},1.65f)
        follow(8,if(busy)1f else 0f,4f)
        follow(9,amount*when {win->1f;focus && variant>.54f->.8f;idle->.94f*wave;else->0f},3.6f)
        // Blend the two photographed poses while the shoulders are moving.
        val direction=if(phase==Phase.ONLINE)1f else -1f
        raised=if(amount==0f) (if(direction>0)1f else 0f)
            else (raised+direction*dt/.54f).coerceIn(0f,1f)
        a[14]=ease(raised)
        a[22]=amount
        val waveTime=if(focus)tap else age
        val greet=when {
            focus -> ease(tap/.40f)*ease((1.65f-tap)/.68f)
            phase==Phase.ONLINE -> ease(age/.52f)*ease((3.18f-age)/.96f)
            else -> 0f
        }
        val wrist=sin(5.05f*waveTime+variant)*.134f*greet+.025f*sin(t*.82f)+.054f*wave
        follow(23,wrist*amount*a[14],14f)
        follow(15,if(sleep)1f else 0f,3f)
        a[16]=ease((t-blinkAt)/.14f)*ease((blinkAt+.34f-t)/.18f)*amount
        a[17]=if(focus && variant<=.54f)ease((tap-.43f)/.16f)*ease((.81f-tap)/.20f)*amount else 0f
        follow(18,bow)
        follow(19,if(win)amount else 0f)
        follow(20,if(failed)1f else 0f)
        a[24]=if(background)a[2] else 0f
        if(background)a[21]+=dt*amount*1.16f
    }
}
