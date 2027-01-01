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
    fun fastAndSlowSurfacesResumeOnTheirOwnCallback() {
        for (delay in listOf(0L, 16L, 350L, 1_830L)) {
            val frame = VideoDisplayStartup.FirstFrame(layer, 47_000, 500)
            assertTrue(frame.waiting(layer, 500 + delay))
            frame.onRendered(47_000)
            assertFalse(frame.waiting(layer, 500 + delay))
        }
    }

    @Test
    fun rejectsOldListenerAndUnrelatedTimestamps() {
        val old = VideoDisplayStartup.FirstFrame(layer, 0, 0)
        val current = VideoDisplayStartup.FirstFrame(layer, 0, 200)
        old.onRendered(0)
        current.onRendered(41_667)
        assertTrue(current.waiting(layer, 250))
        current.onRendered(0)
        assertFalse(current.waiting(layer, 250))
    }

    @Test
    fun missingOrRecreatedSurfaceCancelsWait() {
        val frame = VideoDisplayStartup.FirstFrame(layer, 0, 0)
        assertFalse(frame.waiting(null, 0))
        assertFalse(frame.waiting(VideoDisplayStartup(), 0))
    }

    @Test
    fun absentCallbackIsBoundedByMedia3JoiningBudget() {
        val frame = VideoDisplayStartup.FirstFrame(layer, 0, 20)
        val deadline = 20 + DefaultRenderersFactory.DEFAULT_ALLOWED_VIDEO_JOINING_TIME_MS
        assertTrue(frame.waiting(layer, deadline - 1))
        assertFalse(frame.waiting(layer, deadline))
        assertFalse(frame.rendered)
    }
}
