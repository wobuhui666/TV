package com.fongmi.android.tv.player;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;

import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.player.media.PlaySpec;
import com.github.catvod.crawler.Spider;
import com.github.catvod.utils.Json;
import com.google.gson.Gson;
import com.google.gson.JsonObject;

import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class PlaybackReporterTest {

    private final Gson gson = new Gson();
    private final List<JsonObject> actions = new ArrayList<>();
    private int code = 200;
    private final Spider spider = new Spider() {
        @Override public String action(String action) {
            actions.add(Json.parse(action).getAsJsonObject());
            return "{\"code\":" + code + "}";
        }
    };

    private Result result(String item) {
        return gson.fromJson("{\"parse\":1,\"playbackReport\":" + item + "}", Result.class);
    }

    @Test
    public void onlyLocalObjectOptInBindsAndPrivatePayloadIsConsumed() {
        Result remote = result("{\"id\":42}");
        remote.consumePlaybackReport(null);
        assertNull(remote.getPlaybackReporter());
        assertFalse(remote.consumePlaybackReport(spider));
        for (String value : List.of("false", "null", "[]", "\"invalid\"")) {
            Result malformed = result(value);
            malformed.consumePlaybackReport(spider);
            assertEquals(1, malformed.getParse().intValue());
            assertNull(malformed.getPlaybackReporter());
        }
        Result local = result("{\"id\":42}");
        assertTrue(local.consumePlaybackReport(spider));
        assertSame(spider, local.getPlaybackReporter().spider());
        assertFalse(gson.toJson(local).contains("playbackReport"));
        PlaySpec parsed = PlaySpec.fromParse(local, "show", null);
        assertSame(local.getPlaybackReporter(), parsed.getPlaybackReporter());
        assertSame(parsed.getPlaybackReporter(), parsed.withSource("next", null, Map.of()).getPlaybackReporter());
    }

    @Test
    public void reportsSeekAlongsidePauseAndStopsOnceAtFinalPosition() {
        Fixture fixture = new Fixture();
        fixture.playWhenReady = false;
        fixture.reporter.onEvents();
        assertTrue(actions.isEmpty());
        fixture.playWhenReady = true;
        fixture.reporter.onEvents();
        assertEquals(10_000L, fixture.delay);
        fixture.heartbeat.run();
        fixture.playWhenReady = false;
        fixture.reporter.onPositionDiscontinuity(fixture.at(0), fixture.at(4000), Player.DISCONTINUITY_REASON_SEEK);
        fixture.position = 4000;
        fixture.reporter.onEvents();
        fixture.playWhenReady = true;
        fixture.reporter.onEvents();
        fixture.position = 4500;
        fixture.reporter.clear();
        fixture.reporter.clear();
        assertEquals(-1L, fixture.delay);
        assertEquals(List.of("start", "progress", "pause", "seek", "resume", "stop"), events());
        assertEquals("paused", actions.get(3).get("state").getAsString());
        assertEquals(4500, actions.get(5).get("positionMs").getAsInt());
        assertEquals(1, actions.stream().map(a -> a.get("sessionId")).distinct().count());
        JsonObject start = actions.get(0);
        assertEquals("playbackReport", start.get("type").getAsString());
        assertEquals(42, start.getAsJsonObject("item").get("id").getAsInt());
        assertEquals(Set.of("type", "item", "sessionId", "state", "event", "positionMs", "durationMs", "canSeek"), start.keySet());
    }

    @Test
    public void deniedSessionStopsSendingAndRepeatUsesFreshSession() {
        Fixture fixture = new Fixture();
        code = 403;
        fixture.reporter.onEvents();
        code = 200;
        fixture.heartbeat.run();
        fixture.reporter.onPositionDiscontinuity(fixture.at(9000), fixture.at(0), Player.DISCONTINUITY_REASON_AUTO_TRANSITION);
        fixture.reporter.onEvents();
        assertEquals(List.of("start", "start"), events());
        assertNotEquals(actions.get(0).get("sessionId"), actions.get(1).get("sessionId"));
    }

    private List<String> events() {
        return actions.stream().map(action -> action.get("event").getAsString()).toList();
    }

    private final class Fixture {
        final MediaItem media = new MediaItem.Builder().setMediaId("show").build();
        final PlaybackReporter reporter;
        boolean playWhenReady = true;
        long position;
        long delay;
        Runnable heartbeat;

        Fixture() {
            Player player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "getCurrentMediaItem" -> media;
                        case "getPlaybackState" -> Player.STATE_READY;
                        case "getPlaybackSuppressionReason" -> Player.PLAYBACK_SUPPRESSION_REASON_NONE;
                        case "isPlaying", "getPlayWhenReady" -> playWhenReady;
                        case "isCurrentMediaItemSeekable" -> true;
                        case "getDuration" -> 9000L;
                        case "getCurrentPosition" -> position;
                        default -> throw new AssertionError(method.getName());
                    });
            reporter = new PlaybackReporter(() -> player, ignored -> Runnable::run, (task, ms) -> {
                heartbeat = task;
                delay = ms;
            });
            Result result = result("{\"id\":42}");
            result.consumePlaybackReport(spider);
            reporter.bind(result.getPlaybackReporter(), media.mediaId);
        }

        Player.PositionInfo at(long offset) {
            return new Player.PositionInfo(null, 0, media, null, 0, offset, offset, C.INDEX_UNSET, C.INDEX_UNSET);
        }
    }
}
