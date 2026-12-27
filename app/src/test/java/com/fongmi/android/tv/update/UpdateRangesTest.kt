package com.fongmi.android.tv.update

import com.fongmi.android.tv.update.UpdateRanges.Action.KEEP
import com.fongmi.android.tv.update.UpdateRanges.Action.TRY_SPARE
import com.fongmi.android.tv.update.UpdateRanges.Action.USE_IDLE
import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateRangesTest {
    private val window = UpdateRanges.SpeedWindow(0, 0)
    private var now = 0L
    private var next = 0L

    private fun sample(kibPerSecond: Int, idle: Int = 0, remaining: Long = 32L * 1024 * 1024): UpdateRanges.Action {
        now += 3_000
        next += kibPerSecond * 3L * 1024
        return window.evaluate(now, next, remaining, idle * 1024L)
    }

    @Test fun slowStartAndOneShortDipDoNotDiscardTheConnection() {
        assertEquals(KEEP, sample(0, idle = 2048))
        assertEquals(KEEP, sample(1024))
        assertEquals(KEEP, sample(64))
        assertEquals(KEEP, sample(1024))
    }

    @Test fun repeatedPollsDoNotCountAsSlowWindows() {
        assertEquals(KEEP, sample(64))
        assertEquals(KEEP, window.evaluate(5_999, next, 1_000_000, 0))
        assertEquals(TRY_SPARE, sample(64, idle = 32))
    }

    @Test fun recoveringConnectionGetsMoreTimeUntilSpeedLevelsOff() {
        assertEquals(KEEP, sample(64))
        assertEquals(KEEP, sample(256, idle = 2048))
        assertEquals(KEEP, sample(512))
        assertEquals(TRY_SPARE, sample(550))
    }

    @Test fun spareRequiresTwoWindowsStrictlyBelowTheThreshold() {
        assertEquals(KEEP, sample(768))
        assertEquals(KEEP, sample(767))
        assertEquals(TRY_SPARE, sample(767))
    }

    @Test fun provenSourceMustBeFasterThanBothSamplesAndLeaveEnoughWork() {
        assertEquals(KEEP, sample(1280))
        assertEquals(KEEP, sample(1024, idle = 1700))
        assertEquals(USE_IDLE, sample(1024, idle = 1700))
        assertEquals(KEEP, sample(1024, idle = 2048, remaining = 2L * 1024 * 1024))
    }
}
