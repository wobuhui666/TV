package com.fongmi.android.tv.ui.custom

import org.junit.Assert.assertEquals
import org.junit.Test

class SeekPreviewTest {
    @Test
    fun showsTargetAndSignedJumpFromCurrentPosition() {
        val forward = SeekPreview.offset(2_000, 499_000, 25_000)
        assertEquals(27_000L, forward.positionMs)
        assertEquals(25L, forward.deltaSeconds)
        assertEquals(27f / 499, forward.fraction, 0.00001f)
        val rewind = SeekPreview.offset(3_610_000, 7_200_000, -20_000)
        assertEquals(3_590_000L, rewind.positionMs)
        assertEquals(-20L, rewind.deltaSeconds)
    }

    @Test
    fun stepsFromThePendingPositionAndPreservesTheLiveEdgeAsOrigin() {
        val end = 3_600_000L
        val live = SeekPreview.offset(end, end, 0)
        val replay = live.stepBy(-10_000, end).stepBy(-10_000, end)
        assertEquals(3_580_000L, replay.positionMs)
        assertEquals(-20L, replay.deltaSeconds)
        assertEquals(live, replay.stepBy(30_000, end))
        val smallerWindow = replay.stepBy(-10_000, 3_500_000L)
        assertEquals(3_490_000L, smallerWindow.positionMs)
        assertEquals(-10L, smallerWindow.deltaSeconds)
    }

    @Test
    fun clipsTheJumpAtBothEnds() {
        val start = SeekPreview.offset(3_000, 60_000, -10_000)
        assertEquals(0L, start.positionMs)
        assertEquals(-3L, start.deltaSeconds)
        assertEquals(0f, start.fraction, 0f)
        val end = SeekPreview.offset(58_000, 60_000, 30_000)
        assertEquals(60_000L, end.positionMs)
        assertEquals(2L, end.deltaSeconds)
        assertEquals(1f, end.fraction, 0f)
    }

    @Test
    fun treatsUnknownDurationAsAnOpenWindowWithoutInventingAnEnd() {
        val preview = SeekPreview.offset(11_000, -9223372036854775807L, 10_000)
        assertEquals(21_000L, preview.positionMs)
        assertEquals(0L, preview.durationMs)
        assertEquals(0f, preview.fraction, 0f)
        assertEquals(0L, SeekPreview.offset(-1, 0, -10_000).positionMs)
    }

    @Test
    fun keepsTheAbsoluteScrubTargetWhenTheLiveWindowShrinks() {
        val preview = SeekPreview.scrub(120_000, 90_000, 65_000)
        assertEquals(65_000L, preview.positionMs)
        assertEquals(-25L, preview.deltaSeconds)
        assertEquals(90_000L, SeekPreview.scrub(60_000, 90_000, 130_000).positionMs)
    }

    @Test
    fun scrubUsesItsInitialPositionAndRoundsSymmetrically() {
        assertEquals(1L, SeekPreview.scrub(10_000, 30_000, 10_500).deltaSeconds)
        assertEquals(-1L, SeekPreview.scrub(10_000, 30_000, 9_500).deltaSeconds)
        assertEquals(0L, SeekPreview.scrub(10_000, 30_000, 9_999).deltaSeconds)
        assertEquals(0L, SeekPreview.offset(10_000, 30_000, 0).deltaSeconds)
    }
}
