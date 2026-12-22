package com.fongmi.android.tv.ui.activity

import androidx.media3.common.Player
import com.fongmi.android.tv.setting.PauseScreensaver
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackScreenTest {
    private val none = Player.PLAYBACK_SUPPRESSION_REASON_NONE

    @Test fun playbackKeepsScreenOnAcrossBufferingUntilUserPauses() {
        for (state in listOf(Player.STATE_READY, Player.STATE_BUFFERING)) {
            assertEquals(PlaybackScreen.PLAYING, PlaybackScreen.from(state, true, none))
            assertEquals(PlaybackScreen.PAUSED, PlaybackScreen.from(state, false, none))
        }
    }

    @Test fun suppressionAloneDoesNotStartThePauseTimer() {
        val loss = Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS
        assertEquals(PlaybackScreen.IDLE, PlaybackScreen.from(Player.STATE_READY, true, loss))
        assertEquals(PlaybackScreen.IDLE, PlaybackScreen.from(Player.STATE_BUFFERING, true, loss))
    }

    @Test fun stoppedOrEndedPlaybackNeitherKeepsScreenOnNorStartsTheTimer() {
        for (state in listOf(Player.STATE_IDLE, Player.STATE_ENDED)) {
            assertEquals(PlaybackScreen.IDLE, PlaybackScreen.from(state, true, none))
            assertEquals(PlaybackScreen.IDLE, PlaybackScreen.from(state, false, none))
        }
    }

    @Test fun onlyConfiguredDelaysEnableTheBlackScreen() {
        assertEquals(60_000L, PauseScreensaver.fromMinutes(1).delayMs)
        assertEquals(180_000L, PauseScreensaver.fromMinutes(3).delayMs)
        assertEquals(300_000L, PauseScreensaver.fromMinutes(5).delayMs)
        for (minutes in listOf(0, -1, 2, 4, Int.MAX_VALUE)) {
            assertEquals(PauseScreensaver.SYSTEM, PauseScreensaver.fromMinutes(minutes))
            assertEquals(0L, PauseScreensaver.fromMinutes(minutes).delayMs)
        }
    }
}
