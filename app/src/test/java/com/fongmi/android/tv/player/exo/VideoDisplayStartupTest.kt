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
    fun waitsForDecodedSecondFrameButNeverRevokesReadiness() {
        val start = VideoDisplayStartup.Transition(layer, 300)
        assertFalse(start.ready(300, false, true))
        assertTrue(start.ready(303, true, true))
        assertTrue(start.ready(305, false, true))
        assertTrue(VideoDisplayStartup.Transition(layer, 300).ready(300, false, false))
        assertTrue(VideoDisplayStartup.Transition(layer, 300).ready(400, false, true))
    }

    @Test
    fun starvationDuringPlaybackOnlyAffectsTheNextTransitionOnThisLayer() {
        val observation = VideoDisplayStartup.Transition(layer, 0)
        assertFalse(observation.finished(450, 450_000, 497_000, 830_000, false, 0))
        assertFalse(observation.finished(500, 500_000, 497_000, 830_000, false, 0))
        assertFalse(observation.finished(950, 950_000, 497_000, 830_000, false, 0))
        assertTrue(observation.ready(950, false, true))
        assertTrue(observation.finished(1180, 1_180_000, 1_210_000, 1_500_000, true, 16))
        val next = VideoDisplayStartup.Transition(layer, 2000)
        assertFalse(next.ready(2679, true, true))
        assertTrue(next.ready(2680, true, true))
        assertTrue(VideoDisplayStartup.Transition(VideoDisplayStartup(), 0).ready(0, true, true))
    }

    @Test
    fun ignoresDrainedInputHeldFramesAndGapsWithoutDrops() {
        val drained = VideoDisplayStartup.Transition(layer, 0)
        drained.finished(10, 10_000, 50_000, 80_000, false, 0)
        assertTrue(drained.finished(100, 100_000, 50_000, 80_000, false, 0))
        val held = VideoDisplayStartup.Transition(layer, 0)
        held.finished(10, 10_000, 50_000, 180_000, false, 0)
        assertFalse(held.finished(60, 60_000, 50_000, 180_000, true, 0))
        assertFalse(held.finished(70, 70_000, 50_000, 180_000, false, 0))
        assertTrue(held.finished(80, 80_000, 90_000, 210_000, true, 0))
        assertTrue(VideoDisplayStartup.Transition(layer, 0).ready(0, true, true))
    }

    @Test
    fun stopsObservingAtTheJoiningDeadline() {
        val start = VideoDisplayStartup.Transition(layer, 0)
        start.finished(1, 0, 40_000, 100_000, true, 0)
        start.finished(60, 60_000, 40_000, 100_000, false, 0)
        assertTrue(start.finished(DefaultRenderersFactory.DEFAULT_ALLOWED_VIDEO_JOINING_TIME_MS,
            5_000_000, 5_100_000, 5_200_000, true, 20))
        assertTrue(VideoDisplayStartup.Transition(layer, 0).ready(0, true, true))
    }
}
