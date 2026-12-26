package com.fongmi.android.tv.player.engine

import androidx.media3.common.C
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerEngineTest {
    @Test
    fun allowsSeekingShortClipsWithoutAssumingUnknownOrBufferedRangesAreVod() {
        assertTrue(PlayerEngine.hasVodDuration(30_000, true))
        assertFalse(PlayerEngine.hasVodDuration(30_000, false))
        assertFalse(PlayerEngine.hasVodDuration(C.TIME_UNSET, true))
        assertFalse(PlayerEngine.hasVodDuration(0, true))
        assertTrue(PlayerEngine.hasVodDuration(60_000, false))
    }
}
