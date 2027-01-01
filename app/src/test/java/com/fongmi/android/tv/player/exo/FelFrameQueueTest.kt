package com.fongmi.android.tv.player.exo

import org.junit.Assert.*
import org.junit.Test

class FelFrameQueueTest {
    private val queue = FelFrameQueue()
    private val discarded = mutableListOf<Long>()

    private fun finished() = queue.finished { discarded.add(it) }

    private fun output(index: Int, ptsUs: Long) = FelFrameQueue.Buffer(index, ptsUs, 100, 0)

    @Test fun pairsReorderedEnhancementsByPtsInBaseDisplayOrder() {
        for (pts in listOf(30L, 10L, 20L)) queue.queued(pts, false)
        queue.baseOutput(output(1, 10), false)
        queue.enhancementOutput(output(6, 30), false)
        assertNull(queue.acquire())
        assertFalse(queue.needBase)
        queue.enhancementOutput(output(4, 10), false)
        assertFalse(queue.needEnhancement)
        assertEquals(4, queue.acquire()!!.enhancement.index)
        assertEquals(10L, queue.release(1).base.ptsUs)

        queue.enhancementOutput(output(5, 20), false)
        queue.baseOutput(output(2, 20), false)
        assertEquals(5, queue.acquire()!!.enhancement.index)
        queue.release(2)
        queue.baseOutput(output(3, 30), false)
        assertEquals(6, queue.acquire()!!.enhancement.index)
        queue.release(3)
    }

    @Test fun waitsForBothEosAndReleaseOfTheLastNonEmptyFrame() {
        queue.queued(100, true)
        assertFalse(queue.canFeed)
        queue.baseOutput(output(1, 100), true)
        assertNull(queue.acquire())
        assertFalse(finished())
        queue.enhancementOutput(output(2, 100), true)
        assertNotNull(queue.acquire())
        assertFalse(finished())
        queue.release(1)
        assertTrue(finished())
    }

    @Test fun decodeOnlyAndEmptyEosDoNotRequirePictures() {
        queue.queued(10, false, decodeOnly = true)
        queue.queued(null, true)
        queue.enhancementOutput(null, true)
        assertFalse(finished())
        queue.baseOutput(null, true)
        assertNull(queue.acquire())
        assertTrue(finished())
        assertTrue(discarded.isEmpty())
    }

    @Test fun discardsLeadingPicturesSuppressedByBothDecodersAfterRandomAccess() {
        queue.queued(100, false)
        queue.queued(80, false)
        queue.queued(90, true)
        queue.baseOutput(output(1, 100), true)
        queue.enhancementOutput(output(2, 100), true)
        queue.acquire()
        queue.release(1)
        assertTrue(finished())
        assertEquals(setOf(80L, 90L), discarded.toSet())
    }

    @Test fun rejectsLeadingPicturesMissingFromOnlyOneDecoder() {
        queue.queued(100, false, decodeOnly = true)
        queue.queued(80, true)
        queue.enhancementOutput(output(1, 80), true)
        queue.baseOutput(null, true)
        assertThrows(IllegalStateException::class.java) { queue.acquire() }
        assertThrows(IllegalStateException::class.java) { finished() }
        assertTrue(discarded.isEmpty())
    }

    @Test fun rejectsMissingAndDuplicateOutputsInsteadOfMixingFrames() {
        queue.queued(100, false)
        assertThrows(IllegalStateException::class.java) { queue.queued(100, false) }
        queue.queued(200, true)
        assertThrows(IllegalStateException::class.java) { queue.baseOutput(output(1, 50), false) }
        queue.enhancementOutput(output(2, 200), false)
        assertThrows(IllegalStateException::class.java) { queue.enhancementOutput(output(3, 200), false) }
        queue.baseOutput(output(1, 100), true)
        queue.enhancementOutput(null, true)
        assertThrows(IllegalStateException::class.java) { queue.acquire() }
    }

    @Test fun failsIfBothDecodersEndWithUndeliveredPictures() {
        queue.queued(10, true)
        queue.baseOutput(null, true)
        queue.enhancementOutput(null, true)
        assertThrows(IllegalStateException::class.java) { finished() }
    }

    @Test fun holdsBackInputUntilTheRendererReleasesItsFrame() {
        repeat(40) { queue.queued(it.toLong(), false) }
        assertFalse(queue.canFeed)
        queue.baseOutput(output(1, 0), false)
        queue.enhancementOutput(output(2, 0), false)
        queue.acquire()
        assertFalse(queue.canFeed)
        queue.release(1)
        assertTrue(queue.canFeed)
    }

    @Test fun boundsTheNumberOfUnmatchedCodecBuffers() {
        repeat(7) { queue.queued(it.toLong(), false) }
        repeat(6) { queue.enhancementOutput(output(it, it.toLong()), false) }
        assertFalse(queue.needEnhancement)
        queue.baseOutput(output(1, 6), false)
        assertThrows(IllegalStateException::class.java) { queue.acquire() }
    }

    @Test fun timeoutAppliesToCodecStallsAndExcludesPausedFrames() {
        queue.blocked(0)
        queue.queued(10, false)
        queue.blocked(2_000)
        queue.baseOutput(output(1, 10), false)
        queue.enhancementOutput(output(2, 10), false)
        queue.acquire()
        queue.blocked(60_000)
        queue.release(1)
        queue.blocked(60_001)
        queue.blocked(62_000)
        assertThrows(IllegalStateException::class.java) { queue.blocked(62_001) }
    }
}
