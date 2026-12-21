package io.woomi.vpn

import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class PolishTest {
    @Test fun rollingBoundariesAndSelection() {
        val day = 86400000L
        for (days in listOf(1,7,30)) {
            val n = if(days==1) 24 else days
            val end=days*day
            val history=listOf(-1L,0L,end/n,end,end+1L).map{Visit(it,8,300,100)}
            val view=TrafficWindow(history,days,end)
            assertEquals(n,view.count)
            assertEquals(1200L,view.values.sum())
            assertEquals(400L,view.values.first())
            assertEquals(400L,view.values[1])
            assertEquals(400L,view.values.last())
            assertEquals(0,view.at(-.5f))
            assertEquals(n-1,view.at(1.1f))
            assertEquals(3,view.entries(-1).size)
            assertTrue(view.entries(2).isEmpty())
        }
    }
    @Test fun emptyAndSingleSession() {
        assertEquals(0L,TrafficWindow(emptyList(),7,0).values.sum())
        val one=TrafficWindow(listOf(Visit(0,77,366100,516100)),7,0)
        assertEquals(882200L,one.values.last())
        assertTrue(one.values.dropLast(1).all{it==0L})
        assertEquals(77L,one.entries(one.at(1f)).single().seconds)
    }
    @Test fun smoothIdleAtDifferentFrameRates() {
        for (fps in listOf(30,60,120)) {
            val engine=Alive(Random(46))
            var last=FloatArray(22)
            var moves=0
            repeat(60*fps){frame->
                val dt=1f/fps
                engine.update(dt,Phase.OFF,10f,frame*dt,0f,0f,0f,1f,true)
                val a=engine.a
                if(frame>0) {
                    assertTrue(abs(a[0]-last[0])<.51f*dt)
                    assertTrue(abs(a[3]-last[3])<1.6f*dt)
                    assertTrue(abs(a[9]-last[9])<1.1f*dt)
                    if(abs(a[3]-last[3])>.05f*dt)moves++
                }
                last=a.copyOf()
            }
            assertTrue(moves>3*fps)
            engine.update(.8f,Phase.OFF,10f,61f,0f,0f,0f,1f,true)
            assertTrue(abs(engine.a[0]-last[0])<.027f)
        }
    }
}
