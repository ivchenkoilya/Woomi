package io.woomi.vpn

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class AliveTest {
    @Test fun directionalSwipes(){
        assertTrue(commitSwipe(false,.66f))
        assertTrue(commitSwipe(true,.28f))
        assertFalse(commitSwipe(true,.51f))
        assertFalse(commitSwipe(false,.51f))
        assertFalse(commitSwipe(false,0f))
        assertFalse(commitSwipe(true,1f))
    }
    @Test fun debounce(){
        val gate=TapGate()
        assertTrue(gate.accept(0))
        for(t in 10L..499L step 23L)assertFalse(gate.accept(t))
        assertTrue(gate.accept(510))
    }
    @Test fun freshAndBidirectional(){
        val w=ProbeWindow(100,200,1000)
        assertFalse(w.accepts(100,230,1500,true))
        assertFalse(w.accepts(140,200,1500,true))
        assertFalse(w.accepts(140,250,1500,false))
        assertFalse(w.accepts(140,250,30000,true))
        assertTrue(w.accepts(140,250,1500,true))
    }
    @Test fun cinchAndCelebrate(){
        val engine=Alive(Random(4))
        fun step(phase:Phase)=engine.update(1f/60,phase,10f,0f,0f,0f,0f,1f,true)
        repeat(100){step(Phase.STARTING)}
        repeat(30){step(Phase.CHECKING)}
        assertEquals(1f,engine.a[6],.001f)
        repeat(54){step(Phase.ONLINE)}
        assertTrue(engine.a[19]>.9f)
        repeat(240){step(Phase.ONLINE)}
        assertTrue(engine.a[19]<.01f)
        assertEquals(1f,engine.a[6],.001f)
        repeat(90){step(Phase.STOPPING)}
        assertEquals(0f,engine.a[6],.001f)
    }
    @Test fun emotions(){
        assertEquals(Mood.SLEEP,mood(Phase.OFF,70f,70f,70f))
        assertEquals(Mood.CURIOUS,mood(Phase.OFF,71f,.1f,0f))
        assertEquals(Mood.CONNECTED,mood(Phase.ONLINE,0f,8f,0f))
        assertEquals(Mood.PROTECTED,mood(Phase.ONLINE,3f,11f,3f))
        assertEquals(Mood.RECONNECTING,mood(Phase.LOST,5f,12f,5f))
        assertEquals(Mood.ERROR,mood(Phase.FAILED,7f,20f,7f))
        val engine=Alive(Random(157))
        val blinks=mutableListOf<Float>()
        repeat(3600){i->
            engine.update(1/60f,Phase.OFF,100f,i/60f,0f,0f,0f,1f,false)
            assertTrue(engine.a.all{it.isFinite()})
            if(engine.a[16]>.2 && i/60f-(blinks.lastOrNull()?:0f)>1)blinks.add(i/60f)
        }
        assertTrue(blinks.size>6)
        assertTrue(blinks.zipWithNext().all{(a,b)->b-a in 3.99f..8.05f})
        assertEquals(0f,engine.a[21],0f)
    }
}
