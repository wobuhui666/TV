package com.fongmi.android.tv.playback.vod;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.bean.Flag;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.player.skip.SkipSegment;
import com.google.gson.Gson;

import org.junit.Test;

import java.lang.reflect.Proxy;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class VodPlaybackControllerTest {

    private static final long DURATION_MS = 30 * 60 * 1000L;
    private static final long ENDING_START_MS = DURATION_MS - 60_000;
    private static final MediaItem MEDIA_ITEM = new MediaItem.Builder().setMediaId("episode-1").build();

    @Test
    public void shouldCaptureCurrentPositionBeforeStoppingAndRequestingRefresh() {
        Fixture fixture = new Fixture();
        fixture.playerPosition = 42_345;

        fixture.controller.refresh();

        assertEquals(List.of("position", "stop", "request"), fixture.calls);
        assertEquals(42_345, fixture.positionAtStop);
        assertEquals(42_345, fixture.positionAtRequest);
        assertEquals(42_345, fixture.controller.startPositionMs());
    }

    @Test
    public void shouldCaptureTheNewPositionOnEveryRefresh() {
        Fixture fixture = new Fixture();
        for (long position : new long[]{42_345, 57_891, 83_210}) {
            fixture.playerPosition = position;

            fixture.controller.refresh();

            assertEquals(position, fixture.positionAtStop);
            assertEquals(position, fixture.positionAtRequest);
        }
    }

    @Test
    public void shouldPreserveZeroInsteadOfResumingAnOlderHistoryPosition() {
        Fixture fixture = new Fixture();
        fixture.playerPosition = 0;

        fixture.controller.refresh();

        assertEquals(0, fixture.positionAtStop);
        assertEquals(0, fixture.controller.startPositionMs());
    }

    @Test
    public void shouldKeepHistoryWhenThePlayerPositionIsInvalid() {
        for (long position : new long[]{C.TIME_UNSET, -1}) {
            Fixture fixture = new Fixture();
            fixture.playerPosition = position;

            fixture.controller.refresh();

            assertEquals(12_000, fixture.positionAtStop);
            assertEquals(12_000, fixture.positionAtRequest);
        }
    }

    @Test
    public void shouldNotCopyTimeshiftPositionIntoVodHistory() {
        Fixture fixture = new Fixture();
        fixture.timeshift = true;
        fixture.playerPosition = 42_345;

        fixture.controller.refresh();

        assertEquals(List.of("stop", "request"), fixture.calls);
        assertEquals(12_000, fixture.positionAtStop);
    }

    @Test
    public void shouldNotCopyAnEmptyPlayerPositionIntoHistory() {
        Fixture fixture = new Fixture();
        fixture.playerEmpty = true;

        fixture.controller.refresh();

        assertEquals(List.of("stop", "request"), fixture.calls);
        assertEquals(12_000, fixture.positionAtStop);
    }

    @Test
    public void shouldKeepReplayAtTheBeginningWhenThePlayerIsEmpty() {
        Fixture fixture = new Fixture();
        fixture.playerEmpty = true;
        fixture.playerPosition = 42_345;

        fixture.controller.replay();

        assertEquals(List.of("stop", "request"), fixture.calls);
        assertEquals(C.TIME_UNSET, fixture.positionAtStop);
        assertEquals(C.TIME_UNSET, fixture.controller.startPositionMs());
    }

    @Test
    public void shouldReloadStoppedVodAfterErrorAndIgnoreSourceResume() throws Exception {
        Fixture fixture = new Fixture().withEnding(false).playing();
        fixture.playerPosition = 35_000;
        fixture.controller.playbackError("timeout");

        fixture.controller.replay();

        assertEquals(List.of("stop", "request"), fixture.calls);
        assertEquals("episode-1", fixture.request.getId());
        assertEquals(C.TIME_UNSET, fixture.positionAtRequest);
        fixture.applyPlayerResult(sourceResult("episode-1"));
        assertEquals(List.of(10_000L), fixture.startPositions);
    }

    @Test
    public void shouldSeekDirectlyWhenReplayingReadyVod() {
        Fixture fixture = new Fixture().withEnding(false).playing();

        fixture.controller.replay();

        assertEquals(List.of(10_000L), fixture.replayPositions);
        assertNull(fixture.request);
    }

    @Test
    public void shouldKeepTimeshiftReplayAtLiveEdgeWhileIdle() {
        Fixture fixture = new Fixture().withEnding(true).playing();
        fixture.timeshift = true;
        fixture.playerIdle = true;

        fixture.controller.replay();

        assertEquals(List.of(C.TIME_UNSET), fixture.replayPositions);
        assertNull(fixture.request);
    }

    @Test
    public void shouldStartEmptyReplayAtOpeningInsteadOfSourceResumePosition() throws Exception {
        Fixture fixture = new Fixture().withEnding(false);
        fixture.playerEmpty = true;
        fixture.controller.replay();
        Result result = sourceResult("episode-1");

        fixture.applyPlayerResult(result);

        assertEquals(List.of(10_000L), fixture.startPositions);
        assertEquals(C.TIME_UNSET, fixture.history.getPosition());
    }

    @Test
    public void shouldStartEmptyReplayAtZeroWhenOpeningOverlapsEnding() throws Exception {
        Fixture fixture = new Fixture().withEnding(false);
        fixture.playerEmpty = true;
        fixture.controller.setOpening(ENDING_START_MS);
        fixture.controller.replay();

        fixture.applyPlayerResult(sourceResult("episode-1"));

        assertEquals(List.of(0L), fixture.startPositions);
    }

    @Test
    public void shouldAcceptSourceResumeForEpisodeSelectedAfterPendingReplay() throws Exception {
        Fixture fixture = new Fixture().withEnding(false);
        fixture.playerEmpty = true;
        fixture.controller.replay();
        fixture.controller.selectEpisode(fixture.secondEpisode);
        Result result = sourceResult("episode-2");

        fixture.applyPlayerResult(result);

        assertEquals(List.of(42_345L), fixture.startPositions);
    }

    @Test
    public void shouldAcceptSourceResumeForOrdinaryRequestAfterPendingReplay() throws Exception {
        Fixture fixture = new Fixture().withEnding(false);
        fixture.playerEmpty = true;
        fixture.controller.replay();
        fixture.controller.refresh();
        Result result = sourceResult("episode-1");

        fixture.applyPlayerResult(result);

        assertEquals(List.of(42_345L), fixture.startPositions);
    }

    @Test
    public void shouldClearReplayResumeOverrideWhenPlaybackIsCancelled() throws Exception {
        Fixture fixture = new Fixture().withEnding(false);
        fixture.playerEmpty = true;
        fixture.controller.replay();
        fixture.controller.stopCommunitySkip();
        Result result = sourceResult("episode-1");

        fixture.applyPlayerResult(result);

        assertEquals(List.of(42_345L), fixture.startPositions);
    }

    @Test
    public void shouldShowOnlyTheLocalQuarkHintAfterSwitchingLines() {
        Fixture fixture = new Fixture();
        fixture.changeable = true;
        Flag backup = Flag.create("backup");
        backup.getEpisodes().add(Episode.create("Episode 1", "backup-1"));
        fixture.state.getFlags().add(backup);

        fixture.controller.playbackError("[quark](saveDir) 夸克 Cookie 已失效，请重新登录 https://example.invalid/?token=private");

        assertEquals("backup", fixture.request.getFlag());
        assertEquals(List.of("stop", "request", "hint"), fixture.calls);
        assertEquals("message-" + R.string.error_play_quark_cookie_expired, fixture.message);
    }

    @Test
    public void shouldClearReplayResumeOverrideWhenPlaybackFails() throws Exception {
        Fixture fixture = new Fixture().withEnding(false);
        fixture.playerEmpty = true;
        fixture.controller.replay();

        fixture.controller.playbackError("failed replay");
        fixture.applyPlayerResult(sourceResult("episode-1"));

        assertEquals(List.of(42_345L), fixture.startPositions);
    }

    @Test
    public void shouldBindReplayResumeOverrideToOneRequestInstance() throws Exception {
        Fixture fixture = new Fixture().withEnding(false);
        fixture.playerEmpty = true;
        fixture.controller.replay();
        VodPlayRequest replacement = VodPlayRequest.create("", fixture.flag, fixture.firstEpisode);
        fixture.state.setPendingRequest(replacement);

        fixture.applyPlayerResult(sourceResult("episode-1"), replacement);

        assertEquals(List.of(42_345L), fixture.startPositions);
    }

    @Test
    public void shouldNotCopyPreviousEpisodePositionWhenSelectingAnotherEpisode() {
        Fixture fixture = new Fixture();
        fixture.playerPosition = 42_345;

        fixture.controller.selectEpisode(fixture.secondEpisode);

        assertEquals(List.of("stop", "request"), fixture.calls);
        assertEquals(C.TIME_UNSET, fixture.positionAtStop);
        assertEquals(C.TIME_UNSET, fixture.positionAtRequest);
        assertEquals("episode-2", fixture.request.getId());
    }

    @Test
    public void shouldReplayCurrentEpisodeAtEndingWhenRepeating() {
        Fixture fixture = new Fixture().withEnding(true);

        fixture.tick(ENDING_START_MS - 1_000);
        fixture.tick(ENDING_START_MS);

        assertEquals(List.of("replay"), fixture.calls);
        assertEquals(List.of(10_000L), fixture.replayPositions);
        assertTrue(fixture.firstEpisode.isSelected());
        assertNull(fixture.request);
    }

    @Test
    public void shouldRepeatOnEveryPassWithoutRetriggeringFromStaleEndingTicks() {
        Fixture fixture = new Fixture().withEnding(true);
        fixture.tick(ENDING_START_MS - 1_000);
        fixture.tick(ENDING_START_MS);

        fixture.tick(ENDING_START_MS + 1_000);
        fixture.tick(ENDING_START_MS + 2_000);
        assertEquals(1, fixture.replayPositions.size());
        fixture.tick(10_000);
        fixture.tick(11_000);
        fixture.tick(ENDING_START_MS - 1_000);
        fixture.tick(ENDING_START_MS);

        assertEquals(List.of(10_000L, 10_000L), fixture.replayPositions);
        assertNull(fixture.request);
    }

    @Test
    public void shouldReturnAcrossAutomaticEpisodeAdvanceAndKeepTheOriginalPosition() throws Exception {
        Fixture fixture = new Fixture().withEnding(false).playing();
        fixture.tick(ENDING_START_MS - 500);
        fixture.tick(ENDING_START_MS + 250);
        assertEquals("episode-2", fixture.request.getId());
        assertTrue(fixture.offers.isEmpty());
        fixture.applyPlayerResult(sourceResult("episode-2"));
        fixture.tick(42_500);
        assertEquals(List.of(SkipSegment.Type.CREDITS), fixture.offers);

        fixture.controller.undoSkip();
        assertEquals("episode-1", fixture.request.getId());
        fixture.applyPlayerResult(sourceResult("episode-1"));
        assertEquals(List.of(42_345L, ENDING_START_MS + 250), fixture.startPositions);
        fixture.tick(ENDING_START_MS + 600);
        assertTrue(fixture.firstEpisode.isSelected());
        fixture.controller.undoSkip();
        assertTrue(fixture.replayPositions.isEmpty());
    }

    @Test
    public void shouldUndoManualOpeningAndForgetItWhenChangingEpisode() {
        Fixture fixture = new Fixture().withEnding(false).playing();
        fixture.controller.replay();
        fixture.tick(10_200);
        assertEquals(List.of(SkipSegment.Type.INTRO), fixture.offers);
        fixture.controller.undoSkip();
        assertEquals(List.of(10_000L, 0L), fixture.replayPositions);
        fixture.controller.replay();
        fixture.tick(10_100);
        fixture.controller.nextEpisode(true);
        fixture.controller.undoSkip();
        assertEquals(List.of(10_000L, 0L, 10_000L), fixture.replayPositions);
    }

    @Test
    public void shouldOfferReturnOnlyIfManualCreditsActuallyAdvancePlayback() {
        Fixture fixture = new Fixture().withEnding(false).playing();
        fixture.flag.getEpisodes().remove(fixture.secondEpisode);
        fixture.tick(ENDING_START_MS - 500);
        fixture.tick(ENDING_START_MS);
        fixture.tick(ENDING_START_MS + 500);
        assertTrue(fixture.offers.isEmpty());
        fixture.repeatOne = true;
        fixture.tick(ENDING_START_MS - 500);
        fixture.tick(ENDING_START_MS);
        fixture.tick(10_000);
        assertEquals(List.of(SkipSegment.Type.CREDITS), fixture.offers);
        fixture.controller.undoSkip();
        assertEquals(List.of(10_000L, ENDING_START_MS), fixture.replayPositions);
    }

    @Test
    public void shouldAdvanceAtEndingWithoutRepeat() {
        Fixture fixture = new Fixture().withEnding(false);

        fixture.tick(ENDING_START_MS - 1_000);
        fixture.tick(ENDING_START_MS);

        assertEquals(List.of("stop", "request"), fixture.calls);
        assertEquals("episode-2", fixture.request.getId());
        assertTrue(fixture.replayPositions.isEmpty());
    }

    @Test
    public void shouldReplayCurrentEpisodeAfterNaturalEndWhenRepeating() {
        Fixture fixture = new Fixture().withEnding(true);

        fixture.controller.playbackEnded();

        assertEquals(List.of(10_000L), fixture.replayPositions);
        assertTrue(fixture.firstEpisode.isSelected());
        assertNull(fixture.request);
    }

    @Test
    public void shouldAdvanceAfterNaturalEndWithoutRepeat() {
        Fixture fixture = new Fixture().withEnding(false);

        fixture.controller.playbackEnded();

        assertEquals("episode-2", fixture.request.getId());
        assertTrue(fixture.replayPositions.isEmpty());
    }

    @Test
    public void shouldHonorManualNextAndPreviousWhileRepeating() {
        Fixture fixture = new Fixture().withEnding(true);

        fixture.controller.nextEpisode(true);
        assertEquals("episode-2", fixture.request.getId());
        fixture.controller.prevEpisode(true);

        assertEquals("episode-1", fixture.request.getId());
        assertTrue(fixture.replayPositions.isEmpty());
    }

    @Test
    public void shouldHonorReverseOrderAtEndingWithoutRepeat() {
        Fixture fixture = new Fixture().withEnding(false);
        fixture.flag.toggle(true, fixture.secondEpisode);
        fixture.history.setVodRemarks(fixture.secondEpisode.getName());
        fixture.history.setEpisodeUrl(fixture.secondEpisode.getUrl());
        fixture.history.setRevPlay(true);

        fixture.tick(ENDING_START_MS - 1_000);
        fixture.tick(ENDING_START_MS);

        assertEquals("episode-1", fixture.request.getId());
        assertTrue(fixture.replayPositions.isEmpty());
    }

    @Test
    public void shouldSkipOpeningOnNativeRepeatAndRearmTheEnding() {
        Fixture fixture = new Fixture().withEnding(true).playing();
        fixture.tick(ENDING_START_MS - 1_000);
        fixture.playerPosition = 0;

        fixture.controller.onPositionDiscontinuity(position(DURATION_MS), position(0), Player.DISCONTINUITY_REASON_AUTO_TRANSITION);

        assertEquals(List.of(10_000L), fixture.replayPositions);
        fixture.tick(10_000);
        fixture.tick(ENDING_START_MS - 1_000);
        fixture.tick(ENDING_START_MS);
        assertEquals(List.of(10_000L, 10_000L), fixture.replayPositions);
        assertNull(fixture.request);
    }

    @Test
    public void shouldSkipOpeningWhenMpvWrapIsReportedAsInternal() {
        Fixture fixture = new Fixture().withEnding(true).playing();
        fixture.playerPosition = 0;

        fixture.controller.onPositionDiscontinuity(position(DURATION_MS - 500), position(0), Player.DISCONTINUITY_REASON_INTERNAL);

        assertEquals(List.of(10_000L), fixture.replayPositions);
        assertNull(fixture.request);
    }

    @Test
    public void shouldPreserveManualSeekToBeginningWhileRepeating() {
        Fixture fixture = new Fixture().withEnding(true).playing();
        fixture.playerPosition = 0;

        fixture.controller.onPositionDiscontinuity(position(DURATION_MS), position(0), Player.DISCONTINUITY_REASON_SEEK);

        assertTrue(fixture.replayPositions.isEmpty());
        fixture.tick(ENDING_START_MS - 1_000);
        fixture.tick(ENDING_START_MS);
        assertEquals(List.of(10_000L), fixture.replayPositions);
    }

    @Test
    public void shouldIgnoreInternalSeekAwayFromTheEndAndStaleRepeatAfterOpening() {
        Fixture fixture = new Fixture().withEnding(true).playing();
        fixture.controller.onPositionDiscontinuity(position(60_000), position(0), Player.DISCONTINUITY_REASON_INTERNAL);
        fixture.playerPosition = 15_000;
        fixture.controller.onPositionDiscontinuity(position(DURATION_MS), position(0), Player.DISCONTINUITY_REASON_AUTO_TRANSITION);

        assertTrue(fixture.replayPositions.isEmpty());
    }

    @Test
    public void shouldIgnoreAdsAndOtherMediaItemsDuringRepeat() {
        Fixture fixture = new Fixture().withEnding(true).playing();
        Player.PositionInfo ad = new Player.PositionInfo(null, 0, MEDIA_ITEM, null, 0, DURATION_MS, DURATION_MS, 0, 0);
        Player.PositionInfo nextItem = new Player.PositionInfo(null, 1, MEDIA_ITEM, null, 0, 0, 0, C.INDEX_UNSET, C.INDEX_UNSET);
        MediaItem replacement = new MediaItem.Builder().setMediaId("replacement").build();
        Player.PositionInfo changedItem = new Player.PositionInfo(null, 0, replacement, null, 0, 0, 0, C.INDEX_UNSET, C.INDEX_UNSET);

        fixture.controller.onPositionDiscontinuity(ad, position(0), Player.DISCONTINUITY_REASON_AUTO_TRANSITION);
        fixture.controller.onPositionDiscontinuity(position(DURATION_MS), nextItem, Player.DISCONTINUITY_REASON_AUTO_TRANSITION);
        fixture.controller.onPositionDiscontinuity(position(DURATION_MS), changedItem, Player.DISCONTINUITY_REASON_AUTO_TRANSITION);

        assertTrue(fixture.replayPositions.isEmpty());
    }

    @Test
    public void shouldIgnoreNativeRepeatWhileAnotherEpisodeIsResolving() {
        Fixture fixture = new Fixture().withEnding(true).playing();
        fixture.state.setPendingRequest(VodPlayRequest.create("", fixture.flag, fixture.secondEpisode));

        fixture.controller.onPositionDiscontinuity(position(DURATION_MS), position(0), Player.DISCONTINUITY_REASON_AUTO_TRANSITION);

        assertTrue(fixture.replayPositions.isEmpty());
    }

    @Test
    public void shouldLeaveNativeRepeatOpeningAloneWhenSeekingIsUnavailable() {
        Fixture fixture = new Fixture().withEnding(true).playing();
        fixture.canSeek = false;

        fixture.controller.onPositionDiscontinuity(position(DURATION_MS), position(0), Player.DISCONTINUITY_REASON_AUTO_TRANSITION);

        assertTrue(fixture.replayPositions.isEmpty());
        assertNull(fixture.request);
    }

    @Test
    public void shouldApplyNativeRepeatOpeningAfterBufferingEnds() {
        Fixture fixture = new Fixture().withEnding(true).playing();
        fixture.canSeek = false;
        fixture.controller.onPositionDiscontinuity(position(DURATION_MS), position(0), Player.DISCONTINUITY_REASON_AUTO_TRANSITION);
        fixture.tick(0);
        assertTrue(fixture.replayPositions.isEmpty());

        fixture.canSeek = true;
        fixture.tick(500);
        fixture.tick(10_000);

        assertEquals(List.of(10_000L), fixture.replayPositions);
    }

    @Test
    public void shouldKeepPendingRepeatOpeningAcrossNativePositionCorrection() {
        Fixture fixture = new Fixture().withEnding(true).playing();
        fixture.canSeek = false;
        fixture.controller.onPositionDiscontinuity(position(DURATION_MS), position(0), Player.DISCONTINUITY_REASON_AUTO_TRANSITION);

        fixture.controller.onPositionDiscontinuity(position(0), position(500), Player.DISCONTINUITY_REASON_INTERNAL);
        fixture.canSeek = true;
        fixture.tick(500);

        assertEquals(List.of(10_000L), fixture.replayPositions);
    }

    @Test
    public void shouldCancelPendingRepeatOpeningOnManualSeek() {
        Fixture fixture = new Fixture().withEnding(true).playing();
        fixture.canSeek = false;
        fixture.controller.onPositionDiscontinuity(position(DURATION_MS), position(0), Player.DISCONTINUITY_REASON_AUTO_TRANSITION);

        fixture.controller.onSeek();
        fixture.canSeek = true;
        fixture.tick(0);

        assertTrue(fixture.replayPositions.isEmpty());
    }

    @Test
    public void shouldLeaveAutoTransitionAloneWhenRepeatIsDisabled() {
        Fixture fixture = new Fixture().withEnding(false).playing();

        fixture.controller.onPositionDiscontinuity(position(DURATION_MS), position(0), Player.DISCONTINUITY_REASON_AUTO_TRANSITION);

        assertTrue(fixture.replayPositions.isEmpty());
        assertNull(fixture.request);
    }

    @Test
    public void shouldAvoidReplayingIntoAnOpeningThatOverlapsEnding() {
        Fixture fixture = new Fixture().withEnding(true);
        fixture.controller.setOpening(ENDING_START_MS);

        fixture.tick(ENDING_START_MS - 1_000);
        fixture.tick(ENDING_START_MS);
        fixture.tick(0);
        fixture.tick(1_000);

        assertEquals(List.of(0L), fixture.replayPositions);
        assertNull(fixture.request);
    }

    @Test
    public void shouldNotAdvanceAfterSeekingIntoEnding() {
        Fixture fixture = new Fixture().withEnding(false);
        fixture.tick(ENDING_START_MS - 1_000);

        fixture.controller.onSeek();
        fixture.tick(ENDING_START_MS + 1_000);
        fixture.tick(ENDING_START_MS + 2_000);

        assertNull(fixture.request);
        assertTrue(fixture.replayPositions.isEmpty());
    }

    private static Player.PositionInfo position(long positionMs) {
        return new Player.PositionInfo(null, 0, MEDIA_ITEM, null, 0, positionMs, positionMs, C.INDEX_UNSET, C.INDEX_UNSET);
    }

    private static Result sourceResult(String episode) {
        // Supply valid empty presentation fields instead of relying on mockable TextUtils null handling.
        Result result = new Gson().fromJson("{\"desc\":\"\",\"artwork\":\"\",\"playUrl\":\"\",\"flag\":\"\"}", Result.class);
        result.setUrl("https://example.com/" + episode + ".mp4");
        result.setPosition(42_345L);
        return result;
    }

    private static final class Fixture {
        final History history = new History() {
            // Controller tests verify playback actions, without scheduling Room writes.
            @Override public boolean canSave() { return false; }
        };
        final List<String> calls = new ArrayList<>();
        final List<SkipSegment.Type> offers = new ArrayList<>();
        final List<Long> replayPositions = new ArrayList<>();
        final List<Long> startPositions = new ArrayList<>();
        final Episode firstEpisode = Episode.create("Episode 1", "episode-1");
        final Episode secondEpisode = Episode.create("Episode 2", "episode-2");
        final Flag flag = Flag.create("line");
        final VodPlaybackState state = new VodPlaybackState();
        final VodPlaybackController controller;
        long playerPosition;
        long positionAtStop;
        long positionAtRequest;
        boolean timeshift;
        boolean playerEmpty;
        boolean playerIdle;
        boolean changeable;
        String message;
        boolean repeatOne;
        boolean canSeek = true;
        VodPlayRequest request;

        Fixture() {
            history.setVodRemarks("Episode 1");
            history.setEpisodeUrl("episode-1");
            history.setOpening(C.TIME_UNSET);
            history.setPosition(12_000);
            // No duration has arrived, so refresh must retain progress without a database write.
            history.setDuration(C.TIME_UNSET);
            flag.getEpisodes().add(firstEpisode);
            flag.getEpisodes().add(secondEpisode);
            flag.toggle(true, flag.getEpisodes().get(0));
            state.setHistory(history);
            state.setFlags(Collections.singletonList(flag));
            VodPlaybackHost host = (VodPlaybackHost) Proxy.newProxyInstance(
                    VodPlaybackHost.class.getClassLoader(), new Class[]{VodPlaybackHost.class}, (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "isPlayerEmpty": return playerEmpty;
                            case "isIdle": return playerIdle;
                            case "getString": return "message-" + args[0];
                            case "isSiteChangeable": return changeable;
                            case "showDetailMessage":
                                calls.add("hint");
                                message = (String) args[0];
                                return null;
                            case "resetPlaybackForError":
                                // PlaybackReset stops the player but keeps the resolved URL.
                                playerIdle = true;
                                return null;
                            case "isTimeshiftPlayback": return timeshift;
                            case "isRepeatOne": return repeatOne;
                            case "canSkipCommunitySegment": return canSeek;
                            case "startPlayback":
                                startPositions.add((Long) args[2]);
                                return null;
                            case "showSkipUndo":
                                offers.add((SkipSegment.Type) args[0]);
                                return null;
                            case "replay":
                                calls.add("replay");
                                replayPositions.add((Long) args[0]);
                                playerPosition = (long) args[0];
                                return null;
                            case "getPlayerPosition":
                                calls.add("position");
                                return playerPosition;
                            case "stopPlaybackForRefresh":
                                calls.add("stop");
                                positionAtStop = history.getPosition();
                                playerPosition = 0;
                                return null;
                            case "requestPlayer":
                                calls.add("request");
                                positionAtRequest = history.getPosition();
                                request = (VodPlayRequest) args[0];
                                return null;
                        }
                        if (method.getReturnType() == String.class) return "";
                        if (method.getReturnType() == boolean.class) return false;
                        return null;
                    });
            controller = new VodPlaybackController(host, state);
        }

        Fixture withEnding(boolean repeat) {
            repeatOne = repeat;
            history.setDuration(DURATION_MS);
            controller.setOpening(10_000);
            controller.setEnding(60_000);
            return this;
        }

        Fixture playing() {
            state.setPlayingRequest(VodPlayRequest.create("", flag, firstEpisode));
            return this;
        }

        void tick(long position) {
            playerPosition = position;
            controller.onTimeChanged(0, position, DURATION_MS);
        }

        void applyPlayerResult(Result result) throws Exception {
            applyPlayerResult(result, request);
        }

        void applyPlayerResult(Result result, VodPlayRequest acceptedRequest) throws Exception {
            // Android's mockable TextUtils.equals rejects all onPlayerResult matches in plain JVM tests.
            // Exercise the actual accepted-result path using the request captured by this host.
            Method method = VodPlaybackController.class.getDeclaredMethod("applyPlayerResult", Result.class, VodPlayRequest.class);
            method.setAccessible(true);
            method.invoke(controller, result, acceptedRequest);
        }
    }
}
