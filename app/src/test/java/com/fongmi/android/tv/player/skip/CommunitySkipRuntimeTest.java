package com.fongmi.android.tv.player.skip;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;

import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.bean.Flag;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.playback.vod.VodPlayRequest;
import com.fongmi.android.tv.playback.vod.VodPlaybackController;
import com.fongmi.android.tv.playback.vod.VodPlaybackHost;
import com.fongmi.android.tv.playback.vod.VodPlaybackState;

import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class CommunitySkipRuntimeTest {

    private static final long DURATION_MS = 90_000;

    @Test
    public void shouldReuseLookupAndRangesWhileResettingConsumptionOnReplay() throws Exception {
        Fixture fixture = new Fixture();
        Object session = field(fixture.runtime, "active");
        fixture.skipBothRanges();

        fixture.runtime.start(fixture.media, fixture.history, fixture.episode);

        assertSame(session, field(fixture.runtime, "active"));
        assertEquals(1, fixture.worker.tasks.size());
        fixture.skipBothRanges();
    }

    @Test
    public void shouldReplaceTheSessionForAnotherEpisodeWithoutReusingOldRanges() throws Exception {
        Fixture fixture = new Fixture();
        Object session = field(fixture.runtime, "active");
        fixture.skipBothRanges();
        Episode next = Episode.create("S01E02", "episode-2");
        fixture.history.setVodRemarks(next.getName());
        fixture.history.setEpisodeUrl(next.getUrl());

        fixture.runtime.start(fixture.media, fixture.history, next);

        assertNotSame(session, field(fixture.runtime, "active"));
        assertEquals(2, fixture.worker.tasks.size());
        assertTrue(((Future<?>) fixture.worker.tasks.get(0)).isCancelled());
        assertEquals(C.TIME_UNSET, fixture.runtime.target(5_000, DURATION_MS, fixture.history, true));
    }

    @Test
    public void shouldResetRangesThroughExplicitReplayAndBothNaturalRepeatEntrypoints() throws Exception {
        for (int entrypoint = 0; entrypoint < 4; entrypoint++) {
            Fixture fixture = new Fixture();
            VodPlaybackController controller = fixture.controller();
            Object session = field(fixture.runtime, "active");
            fixture.skipBothRanges();

            if (entrypoint == 0) controller.replay();
            else if (entrypoint == 1) controller.playbackEnded();
            else {
                MediaItem item = new MediaItem.Builder().setMediaId("episode-1").build();
                Player.PositionInfo oldPosition = new Player.PositionInfo(null, 0, item, null, 0,
                        DURATION_MS - 500, DURATION_MS - 500, C.INDEX_UNSET, C.INDEX_UNSET);
                Player.PositionInfo newPosition = new Player.PositionInfo(null, 0, item, null, 0,
                        0, 0, C.INDEX_UNSET, C.INDEX_UNSET);
                controller.onPositionDiscontinuity(oldPosition, newPosition, entrypoint == 2
                        ? Player.DISCONTINUITY_REASON_AUTO_TRANSITION : Player.DISCONTINUITY_REASON_INTERNAL);
            }

            assertSame("entrypoint " + entrypoint, session, field(fixture.runtime, "active"));
            assertEquals("entrypoint " + entrypoint, 1, fixture.worker.tasks.size());
            fixture.skipBothRanges();
        }
    }

    @Test
    public void shouldKeepConsumedRangesWhenUserSeeksBack() throws Exception {
        Fixture fixture = new Fixture();
        VodPlaybackController controller = fixture.controller();
        fixture.skipBothRanges();

        controller.onSeek();

        assertEquals(C.TIME_UNSET, fixture.runtime.target(5_000, DURATION_MS, fixture.history, true));
        assertEquals(C.TIME_UNSET, fixture.runtime.target(74_000, DURATION_MS, fixture.history, true));
    }

    private static Object field(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static final class Fixture {
        final HoldingExecutor worker = new HoldingExecutor();
        final CommunitySkipRuntime runtime = new CommunitySkipRuntime(worker,
                () -> new EpisodeIdentityResolver(""), CommunitySkipApi::new);
        final Vod media = new Vod();
        final History history = new History();
        final Episode episode = Episode.create("S01E01", "episode-1");
        final Flag flag = new Flag("line");

        Fixture() throws Exception {
            media.setId("tmdb:tv:123");
            media.setName("Repeat fixture");
            media.setTypeName("tv");
            flag.getEpisodes().add(episode);
            flag.toggle(true, episode);
            media.setFlags(List.of(flag));
            history.setKey("repeat-fixture");
            history.setVodFlag(flag.getFlag());
            history.setVodRemarks(episode.getName());
            history.setEpisodeUrl(episode.getUrl());
            history.setDuration(DURATION_MS);
            runtime.prepare(media, history, episode);
            // Deterministic provider ranges; the held identity job never performs network IO.
            setField(field(runtime, "active"), "policy", new SegmentSkipPolicy(List.of(
                    new SkipSegment(SkipSegment.Type.INTRO, 5_000, 9_000, "fixture"),
                    new SkipSegment(SkipSegment.Type.CREDITS, 73_000, 87_000, "fixture")), DURATION_MS));
        }

        void skipBothRanges() {
            assertEquals(9_000, runtime.target(5_000, DURATION_MS, history, true));
            assertEquals(C.TIME_UNSET, runtime.target(5_000, DURATION_MS, history, true));
            assertEquals(87_000, runtime.target(74_000, DURATION_MS, history, true));
            assertEquals(C.TIME_UNSET, runtime.target(74_000, DURATION_MS, history, true));
        }

        VodPlaybackController controller() throws Exception {
            VodPlaybackState state = new VodPlaybackState();
            state.setMedia(media);
            state.setHistory(history);
            state.setFlags(List.of(flag));
            state.setPlayingRequest(VodPlayRequest.create("", flag, episode));
            VodPlaybackHost host = (VodPlaybackHost) Proxy.newProxyInstance(VodPlaybackHost.class.getClassLoader(),
                    new Class<?>[]{VodPlaybackHost.class}, (proxy, method, args) -> {
                        if (method.getName().equals("isRepeatOne")) return true;
                        if (method.getReturnType() == String.class) return "";
                        if (method.getReturnType() == boolean.class) return false;
                        if (method.getReturnType() == long.class) return 0L;
                        return null;
                    });
            VodPlaybackController controller = new VodPlaybackController(host, state);
            setField(controller, "communitySkip", runtime);
            return controller;
        }
    }

    /** Queues production FutureTasks without starting any thread or metadata request. */
    private static final class HoldingExecutor extends AbstractExecutorService {
        final List<Runnable> tasks = new ArrayList<>();
        boolean shutdown;

        @Override public void execute(Runnable command) { tasks.add(command); }
        @Override public void shutdown() { shutdown = true; }
        @Override public List<Runnable> shutdownNow() { shutdown = true; return List.copyOf(tasks); }
        @Override public boolean isShutdown() { return shutdown; }
        @Override public boolean isTerminated() { return shutdown; }
        @Override public boolean awaitTermination(long timeout, TimeUnit unit) { return shutdown; }
    }
}
