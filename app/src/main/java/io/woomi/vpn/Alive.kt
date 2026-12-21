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

// Render thread only. Array indices are shared with Theatre_frame in studio/plush.inc.
class Alive(private val random: Random = Random.Default) {
    val a = FloatArray(22)
    private var t=0f
    private var last=Phase.OFF
    private var changed=0f
    private var lookAt=1.8f
    private var blinkAt=4+random.nextFloat()*4
    private var waveAt=14+random.nextFloat()*21
    private var gx=0f
    private var gy=0f
    private var variant=0f
    private var previousTap=10f
    private val offset=random.nextFloat()*15
    fun update(dt:Float,phase:Phase,tap:Float,inactive:Float,x:Float,y:Float,lean:Float,amount:Float,background:Boolean){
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
            lookAt=t+1.9f+random.nextFloat()*4.8f
            gx=(random.nextFloat()-.5f)*1.32f;gy=(random.nextFloat()-.5f)*.76f
        }
        if(t>blinkAt+.2f)blinkAt=t+4+random.nextFloat()*3.8f
        if(t>waveAt+2)waveAt=t+16+random.nextFloat()*31
        fun pulse(time:Float,span:Float)=if(time>0 && time<span)sin(time*PI.toFloat()/span) else 0f
        fun follow(i:Int,target:Float,k:Float=6f){
            a[i]+= (target-a[i])*(if(amount==0f)1f else 1-exp(-dt*k))
        }
        val breath=t*.65f+.16f*sin(t*.61f+offset)
        val glance=when {focus->x;worried->sin(age*(2.9f+variant));busy->gx*.32f;else->gx}
        val bow=when {sleep->1f;failed->.62f+variant*.2f;else->0f}
        a[0]=breath
        follow(1,(glance*.22f+.064f*sin(t*.77f+offset))*amount,2.5f)
        follow(2,(lean+.042f*sin(t*.81f)+if(focus)(variant-.5f)*.43f else 0f)*amount)
        follow(3,glance*amount,10f)
        follow(4,(when{focus->y+.3f;busy->-.36f;win->.42f;else->gy-bow*.62f})*amount,8f)
        a[5]=amount*when {win->pulse(age-.12f,.68f)*(1.2f+variant*.45f);focus->pulse(tap,.57f);else->0f}
        follow(6,if(busy).12f+.08f*sin(t*3) else 0f)
        follow(7,when {phase==Phase.ONLINE->1f;worried->.21f;else->0f},3.8f)
        follow(8,if(busy)1f else 0f,4f)
        follow(9,amount*when {win->1f;focus && variant>.54f->.8f;idle->.72f*pulse(t-waveAt,1.8f);else->0f})
        a[14]=0f
        follow(15,if(sleep)1f else 0f,3f)
        a[16]=pulse(t-blinkAt,.19f)*amount
        a[17]=if(focus && variant<=.54f)pulse(tap-.51f,.31f)*amount else 0f
        follow(18,bow)
        follow(19,if(win)amount else 0f)
        follow(20,if(failed)1f else 0f)
        if(background)a[21]+=dt*amount*.50f
    }
}
