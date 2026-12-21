package io.woomi.vpn

import kotlin.math.*
import kotlin.random.Random

enum class Mood { IDLE, CURIOUS, CONNECTING, CONNECTED, PROTECTED, RECONNECTING, ERROR, DISCONNECTING, SLEEP }

fun mood(phase: Phase, age: Float, tap: Float, inactive: Float): Mood = when {
    phase == Phase.STOPPING -> Mood.DISCONNECTING
    phase == Phase.LOST || phase == Phase.WAITING -> Mood.RECONNECTING
    phase == Phase.STARTING || phase == Phase.CHECKING -> Mood.CONNECTING
    phase == Phase.ONLINE && age < 2.92f -> Mood.CONNECTED
    tap < 1.65f -> Mood.CURIOUS
    phase == Phase.FAILED -> Mood.ERROR
    inactive > 65f -> Mood.SLEEP
    phase == Phase.ONLINE -> Mood.PROTECTED
    else -> Mood.IDLE
}

// Render thread only. Array indices are shared with Theatre_frame in studio/plush.inc.
class Alive(private val random: Random = Random.Default) {
    val a = FloatArray(25)
    private var t=0f
    private var last=Phase.OFF
    private var changed=0f
    private var drawProgress=0f
    private var starting=true
    var onlineAge=0f
    private var lookAt=1.55f
    private var lookStart=0f
    private var lookDuration=1f
    private var fromX=.34f
    private var fromY=0f
    private var targetX=.34f
    private var targetY=0f
    private var waveDuration=4.4f
    private var blinkAt=1.2f+random.nextFloat()*.7f
    private var waveAt=5.5f+random.nextFloat()*3.5f
    private var gx=.34f
    private var gy=0f
    private var variant=0f
    private var previousTap=10f
    private val offset=random.nextFloat()*15
    fun update(frameTime:Float,phase:Phase,tap:Float,inactive:Float,x:Float,y:Float,lean:Float,amount:Float,background:Boolean){
        // Resume without consuming a whole gesture on the first frame after a stall.
        val dt=frameTime.coerceIn(0f,.05f)
        if(phase!=last){
            last=phase; changed=t;variant=random.nextFloat()
            // Returning from another screen must not restart the celebration.
            if(starting && phase==Phase.ONLINE && onlineAge>0f){
                changed-=onlineAge
                drawProgress=1f
                a[7]=1f
            }
        }
        starting=false
        if(tap<previousTap && phase!=Phase.ONLINE)variant=random.nextFloat()
        previousTap=tap
        t+=dt
        val age=t-changed
        val state=mood(phase,age,tap,inactive)
        val idle=state==Mood.IDLE || state==Mood.PROTECTED
        val focus=state==Mood.CURIOUS
        val sleep=state==Mood.SLEEP
        val win=state==Mood.CONNECTED && amount>0f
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
        val glance=when {win->0f;focus->x;worried->sin(age*(2.9f+variant));busy->gx*.32f;else->gx}
        val bow=when {sleep->1f;failed->.62f+variant*.2f;else->0f}
        a[0]=breath
        follow(1,(glance*.085f+.052f*sin(t*.66f+offset))*amount,2.1f)
        follow(2,(lean*.47f+.049f*sin(t*.79f)+.018f*cos(t*.45f)+if(focus)(variant-.5f)*.43f else 0f)*amount,2.6f)
        follow(3,glance*amount,if(focus)6f else 3.8f)
        follow(4,(when{focus->y+.3f;busy->-.36f;win->.42f;else->gy-bow*.62f})*amount,if(focus)6f else 3.8f)
        // The cord stays cinched across checking, verification and network handover.
        val hold=busy || phase==Phase.ONLINE || phase==Phase.LIMITED || worried
        drawProgress=if(amount==0f) (if(hold)1f else 0f) else
            (drawProgress+dt*(if(hold) .74f else -.88f)).coerceIn(0f,1f)
        a[6]=ease(drawProgress)
        follow(7,if(phase==Phase.ONLINE)1f else 0f,2.25f)
        follow(8,if(busy)1f else 0f,4f)
        val cheers=if(win)ease(age/.57f)*ease((2.92f-age)/.72f) else 0f
        val beat=(age-.24f)*5.62f
        val hop=cheers*(.35f+.95f*abs(sin(beat)).pow(2))
        follow(5,amount*(if(focus) .88f*ease(tap/.53f)*ease((1.3f-tap)/.77f) else hop),13f)
        // Separate symmetric arm lift and hip sway from the one-paw wave.
        val greet=when {
            focus -> ease(tap/.62f)*ease((1.65f-tap)/.63f)
            idle -> wave
            else -> 0f
        }
        follow(9,greet*amount,6.4f)
        val handTime=if(focus)tap else t-waveAt
        val wrist=sin(handTime*(4.55f+variant*.46f))*.26f
        follow(23,wrist*a[9]+cheers*.16f*cos(beat*2f)*amount,10f)
        follow(17,cheers*sin(beat)*amount,14f)
        follow(19,cheers*amount,11f)
        a[22]=amount
        follow(15,if(sleep)1f else 0f,3f)
        a[16]=ease((t-blinkAt)/.14f)*ease((blinkAt+.34f-t)/.18f)*amount
        follow(18,bow)
        follow(20,if(failed)1f else 0f)
        follow(24,if(background)lean*amount*(.15f+.85f*a[7]) else 0f,2.85f)
        if(background)a[21]+=dt*amount*(.065f+.22f*a[8]+1.36f*a[7])
    }
}
