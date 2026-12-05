package com.fongmi.android.tv.player.exo

import com.fongmi.android.tv.player.exo.VideoDecodeTrialWindow.Result
import com.fongmi.android.tv.player.exo.VideoDecodeTrialWindow.Sample
import org.junit.Assert.assertEquals
import org.junit.Test

class VideoDecodeTrialWindowTest {
    private val window = VideoDecodeTrialWindow()

    @Test fun shouldVerifyOnlyAfterSustainedVideoOutput() {
        assertEquals(Result.WAIT, window.sample(Sample(0, 0, 0, 0, 0, 0), 24f, true))
        assertEquals(Result.WAIT, window.sample(Sample(4_999, 4_999, 119, 0, 120, 1), 24f, true))
        assertEquals(Result.VERIFIED, window.sample(Sample(5_000, 5_000, 120, 0, 121, 1), 24f, true))
    }

    @Test fun shouldRequireQueuedInputBeforeRejectingNoFirstFrame() {
        window.sample(Sample(0, 0, 0, 0, 0, 0), 24f, false)
        assertEquals(Result.WAIT, window.sample(Sample(5_000, 0, 0, 0, 4, 4), 24f, false))
        assertEquals(Result.FAILED, window.sample(Sample(10_000, 0, 0, 0, 4, 4), 24f, false))
    }

    @Test fun shouldResetForSeekBufferingOrSurfaceReplacement() {
        window.sample(Sample(0, 0, 0, 0, 4, 4), 24f, false)
        window.reset()
        assertEquals(Result.WAIT, window.sample(Sample(8_000, 30_000, 0, 0, 4, 4), 24f, false))
        assertEquals(Result.VERIFIED, window.sample(Sample(13_000, 35_000, 120, 0, 124, 4), 24f, true))
    }

    @Test fun shouldRequireRepeatedLowThroughputWhileReceivingVideo() {
        window.sample(Sample(0, 0, 0, 0, 0, 0), 24f, true)
        assertEquals(Result.WAIT, window.sample(Sample(5_000, 5_000, 32, 88, 120, 0), 24f, true))
        assertEquals(Result.FAILED, window.sample(Sample(10_000, 10_000, 64, 176, 240, 0), 24f, true))
    }

    @Test fun shouldIgnoreLowOutputWhenVideoInputIsSparse() {
        window.sample(Sample(0, 0, 0, 0, 0, 0), 24f, true)
        assertEquals(Result.WAIT, window.sample(Sample(5_000, 5_000, 8, 0, 8, 0), 24f, true))
        assertEquals(Result.WAIT, window.sample(Sample(10_000, 10_000, 16, 0, 16, 0), 24f, true))
    }
}
