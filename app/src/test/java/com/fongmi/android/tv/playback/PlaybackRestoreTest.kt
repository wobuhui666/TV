package com.fongmi.android.tv.playback

import com.fongmi.android.tv.bean.Channel
import com.fongmi.android.tv.bean.Episode
import com.fongmi.android.tv.bean.Flag
import com.fongmi.android.tv.bean.Group
import com.fongmi.android.tv.bean.History
import com.fongmi.android.tv.bean.Result
import com.fongmi.android.tv.bean.Vod
import com.fongmi.android.tv.playback.live.LivePlayRequest
import com.fongmi.android.tv.playback.live.LivePlaybackController
import com.fongmi.android.tv.playback.live.LivePlaybackHost
import com.fongmi.android.tv.playback.live.LivePlaybackState
import com.fongmi.android.tv.playback.vod.VodPlayRequest
import com.fongmi.android.tv.playback.vod.VodPlaybackController
import com.fongmi.android.tv.playback.vod.VodPlaybackHost
import com.fongmi.android.tv.playback.vod.VodPlaybackState
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy

class PlaybackRestoreTest {
    @Test fun shouldRestoreVodSelectionWithoutResolvingStoppingOrStartingMedia() {
        val calls = mutableListOf<String>()
        val state = vodState()
        val controller = VodPlaybackController(host(VodPlaybackHost::class.java, calls), state)
        assertTrue(controller.restorePlayback())
        assertTrue(calls.containsAll(listOf("renderDetail", "renderEpisodes", "renderEpisodeSelection", "renderQuality")))
        assertFalse(calls.any { it.startsWith("request") || it.startsWith("start") || it.startsWith("stop") })
        assertEquals(42_000L, state.history.position)
        assertEquals(1.5f, state.history.speed, 0.001f)
        assertEquals("episode-2", state.episode.url)
        assertNull(state.pendingRequest)
    }

    @Test fun shouldNotRestoreAnIncompleteOrDifferentVodRequest() {
        val calls = mutableListOf<String>()
        val state = vodState()
        val controller = VodPlaybackController(host(VodPlaybackHost::class.java, calls), state)
        state.pendingRequest = state.playingRequest
        assertFalse(controller.restorePlayback())
        state.pendingRequest = null
        state.history.key = "other"
        assertFalse(controller.restorePlayback())
        assertTrue(calls.none { it.startsWith("render") })
    }

    @Test fun shouldRestoreTheLiveChannelWithoutReloadingItsUrl() {
        val calls = mutableListOf<String>()
        val state = LivePlaybackState()
        val channel = Channel.create("fixture")
        state.channel = channel
        state.group = Group("fixture")
        state.result = Result.empty()
        val controller = LivePlaybackController(host(LivePlaybackHost::class.java, calls), state)
        assertTrue(controller.restorePlayback())
        assertEquals(listOf("renderGroupSelection", "renderGroupChannels", "renderChannelSelection"), calls)
        assertSame(channel, state.channel)
        calls.clear()
        state.pendingRequest = LivePlayRequest.live(channel, 0)
        assertFalse(controller.restorePlayback())
        assertTrue(calls.isEmpty())
    }

    private fun vodState(): VodPlaybackState {
        val state = VodPlaybackState()
        val first = Episode.create("1", "episode-1")
        val second = Episode.create("2", "episode-2")
        val flag = Flag.create("line")
        flag.episodes.addAll(listOf(first, second))
        flag.toggle(true, second)
        state.flags = listOf(flag)
        state.media = Vod()
        state.history = History().apply { key = "fixture"; position = 42_000; speed = 1.5f }
        state.quality = com.google.gson.Gson().fromJson("{\"desc\":\"fixture description\",\"artwork\":\"fixture.jpg\"}", Result::class.java)
        state.playingRequest = VodPlayRequest.create("site", flag, second)
        return state
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> host(type: Class<T>, calls: MutableList<String>): T = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, _ ->
        calls += method.name
        when {
            method.name == "getHistoryKey" -> "fixture"
            method.name == "isTimeshiftPlayback" -> true // Keep external metadata lookup outside this UI restore test.
            method.returnType == String::class.java -> ""
            method.returnType == Boolean::class.javaPrimitiveType -> false
            method.returnType == Long::class.javaPrimitiveType -> 0L
            method.returnType == Int::class.javaPrimitiveType -> 0
            else -> null
        }
    } as T
}
