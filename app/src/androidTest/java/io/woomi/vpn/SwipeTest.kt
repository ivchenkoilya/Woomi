package io.woomi.vpn

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.*
import org.junit.Assert.*

class SwipeTest {
    @get:Rule val compose=createComposeRule()
    @Test fun switchInput(){
        var on by mutableStateOf(false)
        var calls=0
        compose.setContent { PulseSwitch("Switch",on,false,false,true){calls++;on=!on} }
        val button=compose.onNodeWithText("Switch")
        button.performTouchInput{swipe(centerLeft,centerRight,480)}
        compose.runOnIdle{assertTrue(on);assertEquals(1,calls)}
        button.performTouchInput{swipe(centerRight,centerLeft,480)}
        compose.runOnIdle{assertFalse(on);assertEquals(2,calls)}
        button.performTouchInput{swipe(centerLeft,center,400)}
        compose.runOnIdle{assertFalse(on);assertEquals(2,calls)}
        button.performTouchInput{click()}
        compose.runOnIdle{assertTrue(on);assertEquals(3,calls)}
        button.performClick()
        compose.runOnIdle{assertFalse(on);assertEquals(4,calls)}
    }
}
