package com.fongmi.android.tv.player.mpv

import org.junit.Assert.assertEquals
import org.junit.Test

class MpvOffsetTest {
    @Test
    fun preservesSignedDelayInMilliseconds() {
        assertEquals(-500L, MpvPlayer.offsetMs(-0.5))
        assertEquals(-2000L, MpvPlayer.offsetMs(-2.0))
        assertEquals(1001L, MpvPlayer.offsetMs(1.001))
        assertEquals(-1001L, MpvPlayer.offsetMs(-1.001))
    }

    @Test
    fun discardsInvalidNativeDelays() {
        for (value in listOf(Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY)) {
            assertEquals(0L, MpvPlayer.offsetMs(value))
        }
    }
}
