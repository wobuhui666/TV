package com.fongmi.android.tv.ui.activity

import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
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
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class LibraryResourcesControllerAndroidTest {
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
            override fun onSelectionFailed(source: Vod?) { throw AssertionError("Unexpected failure") }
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
            override fun onSelectionFailed(source: Vod?) { throw AssertionError("Unexpected failure") }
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
            override fun onSelectionFailed(source: Vod?) { failures.incrementAndGet(); completed.countDown() }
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
