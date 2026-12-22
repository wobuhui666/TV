package com.fongmi.android.tv.player.audio;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.Tracks;

import com.fongmi.android.tv.player.engine.SoftwareEngineFallback;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AudioTrackRecoveryTest {

    private static final int AUDIO = C.TRACK_TYPE_AUDIO;

    private static Tracks tracks(boolean withAudio, int audioSupport, boolean audioSelected) {
        List<Tracks.Group> groups = new ArrayList<>();
        TrackGroup video = new TrackGroup(new Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H264).setWidth(640).setHeight(360).build());
        groups.add(new Tracks.Group(video, false, new int[]{C.FORMAT_HANDLED}, new boolean[]{true}));
        if (withAudio) {
            TrackGroup audio = new TrackGroup(new Format.Builder().setSampleMimeType(MimeTypes.AUDIO_E_AC3).setChannelCount(6).setSampleRate(48000).build());
            groups.add(new Tracks.Group(audio, false, new int[]{audioSupport}, new boolean[]{audioSelected}));
        }
        return new Tracks(groups);
    }

    @Test
    public void silentBecauseMediaHasNoAudioTrackIsNotAFault() {
        Tracks tracks = tracks(false, C.FORMAT_HANDLED, false);
        assertFalse(AudioTrackRecovery.hasUnrenderedAudio(tracks));
        assertEquals(AudioTrackRecovery.Action.NONE, AudioTrackRecovery.decide(tracks, false, true, true, 0));
    }

    @Test
    public void playingAudioIsLeftAlone() {
        Tracks tracks = tracks(true, C.FORMAT_HANDLED, true);
        assertFalse(AudioTrackRecovery.hasUnrenderedAudio(tracks));
        assertEquals(AudioTrackRecovery.Action.NONE, AudioTrackRecovery.decide(tracks, false, true, true, 0));
    }

    @Test
    public void userDisabledAudioIsRespected() {
        Tracks tracks = tracks(true, C.FORMAT_UNSUPPORTED_TYPE, false);
        assertEquals(AudioTrackRecovery.Action.NONE, AudioTrackRecovery.decide(tracks, true, true, true, 0));
    }

    @Test
    public void unselectedButSupportedAudioIsReselected() {
        Tracks tracks = tracks(true, C.FORMAT_HANDLED, false);
        assertTrue(AudioTrackRecovery.hasUnrenderedAudio(tracks));
        assertEquals(AudioTrackRecovery.Action.RESELECT_TRACK, AudioTrackRecovery.decide(tracks, false, true, true, 0));
    }

    @Test
    public void stillUnselectedAfterReselectSwitchesToTheSoftwareEngine() {
        Tracks tracks = tracks(true, C.FORMAT_UNSUPPORTED_TYPE, false);
        assertEquals(AudioTrackRecovery.Action.SWITCH_ENGINE, AudioTrackRecovery.decide(tracks, false, true, true, 1));
    }

    @Test
    public void undecodableAudioSwitchesToTheSoftwareEngine() {
        Tracks tracks = tracks(true, C.FORMAT_UNSUPPORTED_TYPE, false);
        assertEquals(AudioTrackRecovery.Action.SWITCH_ENGINE, AudioTrackRecovery.decide(tracks, false, true, true, 0));
    }

    @Test
    public void withoutTheSoftwareEngineTheUserIsToldInstead() {
        Tracks tracks = tracks(true, C.FORMAT_UNSUPPORTED_TYPE, false);
        assertEquals(AudioTrackRecovery.Action.NOTIFY_ONLY, AudioTrackRecovery.decide(tracks, false, true, false, 0));
    }

    @Test
    public void theSoftwareEngineIsLeftAloneOnceItPlays() {
        // MPV reports its own tracks; switching again or notifying would be wrong.
        Tracks tracks = tracks(true, C.FORMAT_UNSUPPORTED_TYPE, false);
        assertEquals(AudioTrackRecovery.Action.NONE, AudioTrackRecovery.decide(tracks, false, false, false, 1));
        assertEquals(AudioTrackRecovery.Action.NONE, AudioTrackRecovery.decide(tracks, false, false, true, 2));
    }

    @Test
    public void aTimeoutOnExoIsRetriedOnceOnTheSoftwareEngine() {
        assertTrue(AudioTrackRecovery.shouldRetryOnTimeout(true, true, false));
        assertFalse(AudioTrackRecovery.shouldRetryOnTimeout(true, true, true));
        assertFalse(AudioTrackRecovery.shouldRetryOnTimeout(true, false, false));
        assertFalse(AudioTrackRecovery.shouldRetryOnTimeout(false, true, false));
    }

    @Test
    public void failedTimeoutFallbackDoesNotTriggerAnotherSwitchFromAudioRecovery() {
        SoftwareEngineFallback fallback = new SoftwareEngineFallback();
        assertTrue(AudioTrackRecovery.shouldRetryOnTimeout(true, true, !fallback.canAttempt()));
        assertTrue(fallback.tryFallback());
        fallback.onEngineCreated(false);
        Tracks tracks = tracks(true, C.FORMAT_UNSUPPORTED_TYPE, false);

        assertFalse(AudioTrackRecovery.shouldRetryOnTimeout(true, true, !fallback.canAttempt()));
        assertEquals(AudioTrackRecovery.Action.NOTIFY_ONLY,
                AudioTrackRecovery.decide(tracks, false, true, fallback.canAttempt(), 0));
    }

    @Test
    public void spentEngineFallbackStillAllowsOneSupportedTrackReselection() {
        SoftwareEngineFallback fallback = new SoftwareEngineFallback();
        assertTrue(fallback.tryFallback());
        fallback.onEngineCreated(false);
        Tracks tracks = tracks(true, C.FORMAT_HANDLED, false);

        assertEquals(AudioTrackRecovery.Action.RESELECT_TRACK,
                AudioTrackRecovery.decide(tracks, false, true, fallback.canAttempt(), 0));
        assertEquals(AudioTrackRecovery.Action.NOTIFY_ONLY,
                AudioTrackRecovery.decide(tracks, false, true, fallback.canAttempt(), 1));
    }

    @Test
    public void manualExoChoiceIsNotUndoneByAudioRecoveryOrTimeout() {
        SoftwareEngineFallback fallback = new SoftwareEngineFallback();
        assertTrue(fallback.tryFallback());
        fallback.onEngineCreated(true);
        fallback.stopAutomaticFallback();
        Tracks tracks = tracks(true, C.FORMAT_UNSUPPORTED_TYPE, false);

        assertEquals(AudioTrackRecovery.Action.NOTIFY_ONLY,
                AudioTrackRecovery.decide(tracks, false, true, fallback.canAttempt(), 1));
        assertFalse(AudioTrackRecovery.shouldRetryOnTimeout(true, true, !fallback.canAttempt()));
    }

    @Test
    public void audioFallbackConsumesTheTimeoutAttemptEvenWhenMpvCreationFails() {
        SoftwareEngineFallback fallback = new SoftwareEngineFallback();
        Tracks tracks = tracks(true, C.FORMAT_UNSUPPORTED_TYPE, false);
        assertEquals(AudioTrackRecovery.Action.SWITCH_ENGINE,
                AudioTrackRecovery.decide(tracks, false, true, fallback.canAttempt(), 0));
        assertTrue(fallback.tryFallback());
        fallback.onEngineCreated(false);

        assertFalse(AudioTrackRecovery.shouldRetryOnTimeout(true, true, !fallback.canAttempt()));
    }

    @Test
    public void recoveryStopsAfterItsAttemptsAreUsedUp() {
        Tracks tracks = tracks(true, C.FORMAT_UNSUPPORTED_TYPE, false);
        assertEquals(AudioTrackRecovery.Action.NONE,
                AudioTrackRecovery.decide(tracks, false, true, true, AudioTrackRecovery.MAX_ATTEMPTS));
    }
}
