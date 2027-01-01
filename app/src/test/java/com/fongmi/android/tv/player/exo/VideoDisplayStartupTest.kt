package com.fongmi.android.tv.player.exo

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.exoplayer.DefaultRenderersFactory
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoDisplayStartupTest {
    private val layer = VideoDisplayStartup()

    @Test
    fun onlyKnownTransferChangesRequireFeedback() {
        assertFalse(layer.transitionTo(C.COLOR_TRANSFER_SDR))
        assertTrue(layer.transitionTo(C.COLOR_TRANSFER_ST2084))
        assertFalse(layer.transitionTo(Format.NO_VALUE))
        assertFalse(layer.transitionTo(C.COLOR_TRANSFER_ST2084))
        assertTrue(layer.transitionTo(C.COLOR_TRANSFER_HLG))
        assertTrue(layer.transitionTo(C.COLOR_TRANSFER_SDR))
        assertFalse(layer.transitionTo(C.COLOR_TRANSFER_SDR))
    }

    @Test
    fun normalPlaybackNeverWaitsForAClockDeadline() {
        val transition = VideoDisplayStartup.Transition(layer, 500)
        transition.update(500, 0, 0, 125_000, false)
        assertFalse(transition.stalled)
        transition.update(540, 40_000, 80_000, 250_000, false)
        assertFalse(transition.stalled)
        transition.update(580, 80_000, 80_000, 250_000, true)
        assertFalse(transition.stalled)
    }

    @Test
    fun stopsOnlyWhenSubmittedVideoRunsOutAndResumesWithNextOutput() {
        for (delay in listOf(14L, 307L, 742L, 1_950L)) {
            val transition = VideoDisplayStartup.Transition(layer, 0)
            transition.update(450, 450_000, 497_000, 830_000, false)
            assertFalse(transition.stalled)
            transition.update(500, 500_000, 497_000, 830_000, false)
            assertTrue(transition.stalled)
            transition.update(500 + delay, 500_000, 497_000, 830_000, true)
            assertFalse(transition.stalled)
            assertTrue(transition.finished)
            transition.update(600 + delay, 600_000, 590_000, 930_000, false)
            assertFalse(transition.stalled)
        }
    }

    @Test
    fun missingOrDrainedInputRemainsUnderNormalLoadControl() {
        val transition = VideoDisplayStartup.Transition(layer, 0)
        transition.update(0, 0, C.TIME_UNSET, C.TIME_UNSET, false)
        transition.update(20, 20_000, 40_000, 40_000, false)
        transition.update(50, 50_000, 40_000, 40_000, false)
        assertFalse(transition.stalled)
        transition.update(60, 60_000, C.TIME_UNSET, 200_000, false)
        assertFalse(transition.stalled)
    }

    @Test
    fun stopsObservingAfterMedia3JoiningBudget() {
        val transition = VideoDisplayStartup.Transition(layer, 20)
        val deadline = 20 + DefaultRenderersFactory.DEFAULT_ALLOWED_VIDEO_JOINING_TIME_MS
        transition.update(30, 10_000, 40_000, 100_000, false)
        transition.update(70, 50_000, 40_000, 100_000, false)
        assertTrue(transition.stalled)
        transition.update(deadline, 50_000, 40_000, 100_000, false)
        assertTrue(transition.finished)
        assertFalse(transition.stalled)
    }
}
