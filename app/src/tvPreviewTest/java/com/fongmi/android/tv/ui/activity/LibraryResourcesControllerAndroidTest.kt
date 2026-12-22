package com.fongmi.android.tv.ui.activity

import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fongmi.android.tv.R
import com.fongmi.android.tv.bean.Episode
import com.fongmi.android.tv.bean.Flag
import com.fongmi.android.tv.bean.Site
import com.fongmi.android.tv.bean.Vod
import com.fongmi.android.tv.source.EpisodeLabel
import com.fongmi.android.tv.source.EpisodeTarget
import com.fongmi.android.tv.source.LibrarySourceVersions
import com.fongmi.android.tv.source.SmartSourceSelector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class LibraryResourcesControllerAndroidTest {
    @Test
    fun exhaustedFallbackKeepsPlaybackFailureAndANewSelectionStartsClean() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val finished = CountDownLatch(1)
        val source = Vod().apply {
            name = "Fixture"; id = "playback"; site = Site.get("fixture-playback", "Fixture")
            flags = listOf(Flag("one").apply { episodes.add(Episode.create("第1集", "one")) })
        }
        val failures = mutableListOf<Pair<Int, Int>>()
        lateinit var controller: LibraryResourcesController
        controller = LibraryResourcesController(object : LibraryResourcesController.Listener {
            override fun onResources(resources: List<Vod>, running: Boolean, partialError: Boolean) = Unit
            override fun onSelected(source: Vod, flag: Flag, episode: Episode) { throw AssertionError("Must not play") }
            override fun onSelectionFailed(source: Vod?, playbackMessage: Int, selectionMessage: Int) {
                assertTrue(Looper.myLooper() == Looper.getMainLooper())
                assertFalse(controller.isSelecting)
                failures.add(playbackMessage to selectionMessage)
                if (failures.size == 2) finished.countDown()
            }
        })
        try {
            instrumentation.runOnMainSync {
                controller.seed(listOf(source))
                controller.metadata(source.name, emptyList(), "", false, 1, null, source, emptySet())
                controller.playbackFailed(source, R.string.error_play_timeout)
                controller.retryAfterPlayback(EpisodeTarget.coordinate(1, 1))
                assertEquals(listOf(R.string.error_play_timeout to R.string.library_sources_exhausted), failures)
                controller.seed(listOf(source))
                controller.choose(EpisodeTarget.coordinate(1, 2), null)
            }
            assertTrue(finished.await(5, TimeUnit.SECONDS))
            assertEquals(listOf(R.string.error_play_timeout to R.string.library_sources_exhausted, 0 to R.string.library_episode_missing), failures)
        } finally { instrumentation.runOnMainSync { controller.close() } }
    }

    @Test
    fun candidateRequestErrorsAreDeliveredOnMainAndDoNotReportMissingEpisodes() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        for ((problem, expected) in listOf(TimeoutException() to R.string.library_resource_timeout,
            IllegalStateException() to R.string.library_resource_error)) {
            val finished = CountDownLatch(1)
            val source = fixture("request-error", object : Episode() {
                override fun getName() = "第1集"
                override fun getUrl() = "one"
                override fun getLabel(): EpisodeLabel { throw problem }
            })
            lateinit var controller: LibraryResourcesController
            controller = LibraryResourcesController(object : LibraryResourcesController.Listener {
                override fun onResources(resources: List<Vod>, running: Boolean, partialError: Boolean) = Unit
                override fun onSelected(source: Vod, flag: Flag, episode: Episode) { throw AssertionError("Must not play") }
                override fun onSelectionFailed(source: Vod?, playbackMessage: Int, selectionMessage: Int) {
                    assertTrue(Looper.myLooper() == Looper.getMainLooper())
                    assertFalse(controller.isSelecting)
                    assertEquals(0, playbackMessage)
                    assertEquals(expected, selectionMessage)
                    finished.countDown()
                }
            })
            try {
                instrumentation.runOnMainSync {
                    controller.seed(listOf(source))
                    controller.metadata(source.name, emptyList(), "", false, 1, null, source, emptySet())
                    controller.choose(EpisodeTarget.coordinate(1, 1), null)
                }
                assertTrue(finished.await(5, TimeUnit.SECONDS))
            } finally { instrumentation.runOnMainSync { controller.close() } }
        }
    }

    @Test
    fun canceledRequestCannotAttachItsTimeoutToANewManualSelection() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val completed = CountDownLatch(1)
        val failures = AtomicInteger()
        val old = fixture("old-request", object : Episode() {
            override fun getName() = "第1集"
            override fun getUrl() = "one"
            override fun getLabel(): EpisodeLabel {
                entered.countDown()
                try { release.await(10, TimeUnit.SECONDS) } catch (_: InterruptedException) { }
                throw TimeoutException()
            }
        })
        val replacement = fixture("replacement", Episode.create("第9集", "nine"))
        lateinit var controller: LibraryResourcesController
        controller = LibraryResourcesController(object : LibraryResourcesController.Listener {
            override fun onResources(resources: List<Vod>, running: Boolean, partialError: Boolean) = Unit
            override fun onSelected(source: Vod, flag: Flag, episode: Episode) { throw AssertionError("Must not play") }
            override fun onSelectionFailed(source: Vod?, playbackMessage: Int, selectionMessage: Int) {
                assertEquals(replacement.id, source?.id)
                assertEquals(0, playbackMessage)
                assertEquals(R.string.library_episode_missing, selectionMessage)
                assertFalse(controller.isSelecting)
                failures.incrementAndGet()
                completed.countDown()
            }
        })
        try {
            instrumentation.runOnMainSync {
                controller.seed(listOf(old, replacement))
                controller.metadata(old.name, emptyList(), "", false, 1, null, old, emptySet())
                controller.choose(EpisodeTarget.coordinate(1, 1), old)
            }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            instrumentation.runOnMainSync {
                controller.cancelSelection()
                controller.choose(EpisodeTarget.coordinate(1, 2), replacement)
            }
            release.countDown()
            assertTrue(completed.await(5, TimeUnit.SECONDS))
            instrumentation.waitForIdleSync()
            assertEquals(1, failures.get())
        } finally {
            release.countDown()
            instrumentation.runOnMainSync { controller.close() }
        }
    }

    @Test
    fun directOriginalListPlaybackClearsAnEarlierPlaybackFailure() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val source = fixture("manual-replay", Episode.create("第1集", "one"))
        val failures = mutableListOf<Pair<Int, Int>>()
        val controller = LibraryResourcesController(object : LibraryResourcesController.Listener {
            override fun onResources(resources: List<Vod>, running: Boolean, partialError: Boolean) = Unit
            override fun onSelected(source: Vod, flag: Flag, episode: Episode) { throw AssertionError("Must not play") }
            override fun onSelectionFailed(source: Vod?, playbackMessage: Int, selectionMessage: Int) {
                failures.add(playbackMessage to selectionMessage)
            }
        })
        try {
            instrumentation.runOnMainSync {
                controller.seed(listOf(source))
                controller.metadata(source.name, emptyList(), "", false, 1, null, source, emptySet())
                controller.playbackFailed(source, R.string.error_play_timeout)
                controller.beginManualPlayback(source)
                controller.playbackFailed(source, R.string.library_decode_failed)
                controller.retryAfterPlayback(EpisodeTarget.coordinate(1, 1))
                assertEquals(listOf(R.string.library_decode_failed to R.string.library_sources_exhausted), failures)
                controller.cancelSelection()
                controller.playbackFailed(source, R.string.error_play_timeout)
                controller.retryAfterPlayback(EpisodeTarget.coordinate(1, 2))
                assertEquals(listOf(R.string.library_decode_failed to R.string.library_sources_exhausted,
                    R.string.error_play_timeout to R.string.library_sources_exhausted), failures)
            }
        } finally { instrumentation.runOnMainSync { controller.close() } }
    }

    @Test
    fun seasonMetadataRefreshPreservesTheAutomaticFallbackFailure() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val source = fixture("season-refresh", Episode.create("第1集", "one"))
        val failures = mutableListOf<Pair<Int, Int>>()
        val controller = LibraryResourcesController(object : LibraryResourcesController.Listener {
            override fun onResources(resources: List<Vod>, running: Boolean, partialError: Boolean) = Unit
            override fun onSelected(source: Vod, flag: Flag, episode: Episode) { throw AssertionError("Must not play") }
            override fun onSelectionFailed(source: Vod?, playbackMessage: Int, selectionMessage: Int) {
                failures.add(playbackMessage to selectionMessage)
            }
        })
        try {
            instrumentation.runOnMainSync {
                controller.seed(listOf(source))
                controller.metadata(source.name, emptyList(), "", false, 1, null, source, emptySet())
                controller.playbackFailed(source, R.string.error_play_url)
                controller.metadata(source.name, emptyList(), "", false, 2, null, source, emptySet())
                controller.retryAfterPlayback(EpisodeTarget.coordinate(2, 1))
                assertEquals(listOf(R.string.error_play_url to R.string.library_sources_exhausted), failures)
            }
        } finally { instrumentation.runOnMainSync { controller.close() } }
    }

    private fun fixture(id: String, episode: Episode) = Vod().apply {
        name = "Fixture"; this.id = id; site = Site.get("fixture-$id", "Fixture")
        flags = listOf(Flag("one").apply { episodes.add(episode) })
    }

    @Test
    fun manualVersionsKeepChoicesAfterAutomaticPreparation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val prepared = CountDownLatch(1)
        val loaded = CountDownLatch(1)
        val plays = AtomicInteger()
        val source = Vod().apply {
            name = "Fixture"; id = "versions"; site = Site.get("fixture-versions", "Fixture")
            flags = listOf(Flag("one").apply { episodes.add(Episode.create("第1集", "one")) },
                Flag("two").apply { episodes.add(Episode.create("第1集", "two")) })
        }
        val controller = LibraryResourcesController(object : LibraryResourcesController.Listener {
            override fun onResources(resources: List<Vod>, running: Boolean, partialError: Boolean) = Unit
            override fun onSelectionFailed(source: Vod?, playbackMessage: Int, selectionMessage: Int) { throw AssertionError("Unexpected failure") }
            override fun onSelected(source: Vod, flag: Flag, episode: Episode) { plays.incrementAndGet() }
            override fun onPrepared(source: Vod, flag: Flag, episode: Episode) { prepared.countDown() }
            override fun onVersionsLoaded(versions: LibrarySourceVersions, single: SmartSourceSelector.FlagSelection?) {
                assertTrue(Looper.myLooper() == Looper.getMainLooper())
                assertEquals(2, versions.fileCount)
                org.junit.Assert.assertNull(single)
                loaded.countDown()
            }
        })
        try {
            instrumentation.runOnMainSync {
                controller.seed(listOf(source))
                controller.metadata(source.name, emptyList(), "", false, 1, null, source, emptySet())
                controller.prepare(EpisodeTarget.coordinate(1, 1))
            }
            assertTrue(prepared.await(5, TimeUnit.SECONDS))
            instrumentation.runOnMainSync { controller.loadVersions(EpisodeTarget.coordinate(1, 1), source) }
            assertTrue(loaded.await(5, TimeUnit.SECONDS))
            assertEquals(0, plays.get())
        } finally { instrumentation.runOnMainSync { controller.close() } }
    }

    @Test
    fun aSingleUnmatchedEpisodeStillRequiresExplicitSelection() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val loaded = CountDownLatch(1)
        val source = Vod().apply {
            name = "Fixture"; id = "unmatched"; site = Site.get("fixture-unmatched", "Fixture")
            flags = listOf(Flag("one").apply { episodes.add(Episode.create("第9集", "nine")) })
        }
        val controller = LibraryResourcesController(object : LibraryResourcesController.Listener {
            override fun onResources(resources: List<Vod>, running: Boolean, partialError: Boolean) = Unit
            override fun onSelectionFailed(source: Vod?, playbackMessage: Int, selectionMessage: Int) { throw AssertionError("Unexpected failure") }
            override fun onSelected(source: Vod, flag: Flag, episode: Episode) { throw AssertionError("Must not play") }
            override fun onVersionsLoaded(versions: LibrarySourceVersions, single: SmartSourceSelector.FlagSelection?) {
                assertEquals(1, versions.fileCount)
                org.junit.Assert.assertNull(single)
                loaded.countDown()
            }
        })
        try {
            instrumentation.runOnMainSync {
                controller.seed(listOf(source))
                controller.metadata(source.name, emptyList(), "", false, 1, null, source, emptySet())
                controller.loadVersions(EpisodeTarget.coordinate(1, 2), source)
            }
            assertTrue(loaded.await(5, TimeUnit.SECONDS))
        } finally { instrumentation.runOnMainSync { controller.close() } }
    }

    @Test
    fun episodeMatchingLeavesMainThreadFreeAndDeliversSelectionOnMain() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assertEquals("com.fongmi.android.tv.preview", instrumentation.targetContext.packageName)
        val entered = CountDownLatch(1)
        val completed = CountDownLatch(1)
        val failures = AtomicInteger()
        val block = CountDownLatch(1)
        val matching = object : Episode() {
            override fun getName() = "第2集"
            override fun getUrl() = "fixture-episode-2"
            override fun getLabel(): EpisodeLabel {
                assertFalse("Episode matching runs off main", Looper.myLooper() == Looper.getMainLooper())
                entered.countDown()
                assertTrue("Matching is released", block.await(10, TimeUnit.SECONDS))
                return super.getLabel()
            }
        }
        val flag = Flag("fixture-line").apply { episodes.add(matching) }
        val source = Vod().apply {
            name = "Fixture Show"
            id = "episode-worker"
            year = "2026"
            typeName = "电视剧"
            site = Site.get("fixture-worker", "Fixture")
            flags = listOf(flag)
        }
        val controller = LibraryResourcesController(object : LibraryResourcesController.Listener {
            override fun onResources(resources: List<Vod>, running: Boolean, partialError: Boolean) = Unit
            override fun onSelected(source: Vod, selectedFlag: Flag, selectedEpisode: Episode) {
                assertTrue("Selection is delivered on main", Looper.myLooper() == Looper.getMainLooper())
                assertEquals("fixture-episode-2", selectedEpisode.url)
                completed.countDown()
            }
            override fun onSelectionFailed(source: Vod?, playbackMessage: Int, selectionMessage: Int) { failures.incrementAndGet(); completed.countDown() }
        })
        try {
            instrumentation.runOnMainSync {
                controller.seed(listOf(source))
                controller.metadata(source.name, emptyList(), source.year, false, 1, null, null, emptySet())
                controller.choose(EpisodeTarget.coordinate(1, 2), null)
            }
            assertTrue("Background matching starts", entered.await(5, TimeUnit.SECONDS))
            val heartbeat = CountDownLatch(1)
            instrumentation.runOnMainSync { heartbeat.countDown() }
            assertTrue("Main remains responsive while matching waits", heartbeat.await(1, TimeUnit.SECONDS))
            block.countDown()
            assertTrue("Selection completes", completed.await(5, TimeUnit.SECONDS))
            assertEquals(0, failures.get())
        } finally {
            block.countDown()
            instrumentation.runOnMainSync { controller.close() }
        }
    }
}
