package com.fongmi.android.tv.ui.activity

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.fongmi.android.tv.R
import com.fongmi.android.tv.calendar.*
import com.fongmi.android.tv.ui.calendar.*
import com.fongmi.android.tv.bean.Keep
import com.fongmi.android.tv.bean.Vod
import com.fongmi.android.tv.event.RefreshEvent
import com.fongmi.android.tv.ui.rex.RexTheme
import com.fongmi.android.tv.ui.theme.JetStreamThemeController
import com.github.catvod.utils.Prefers
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

/** Production dialogs and surface, without sending writes to a real account. */
@RunWith(AndroidJUnit4::class)
class CalendarBrowserAndroidTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context get() = instrumentation.targetContext
    private lateinit var activity: CalendarThemePreviewActivity
    private var preferences: Map<String, *> = emptyMap<String, Any>()
    private var theme: Map<String, *> = emptyMap<String, Any>()
    private val prefs get() = context.getSharedPreferences("calendar_display", Context.MODE_PRIVATE)

    @Before fun setup() {
        assertEquals("com.fongmi.android.tv.preview", context.packageName)
        preferences = prefs.all.toMap()
        theme = Prefers.getPrefers().all.filterKeys { it in listOf("tv_theme_mode", "tv_light_theme") }
        activity = instrumentation.startActivitySync(Intent(context, CalendarThemePreviewActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as CalendarThemePreviewActivity
        main {
            val date = LocalDate.of(2026, 11, 29).toString()
            activity.calendar().submit(AiringCalendarState(provider = "all", selectedDate = date, todayDate = date,
                weekStart = "2026-11-23", weekLabel = "11/23 – 11/29", days = listOf(AiringCalendarDay(date, "Sun", true)),
                items = listOf(AiringCalendarItem("fixture", "Calendar fixture")),
                preview = AiringCalendarPreview(title = "Calendar fixture", key = "fixture"),
                canFollow = true, canUnfollow = true, followLabel = context.getString(R.string.calendar_complete_follow)))
        }
        assertTrue(device.wait(Until.hasObject(By.res("settings")), 10000))
    }

    @After fun cleanup() {
        main {
            if (::activity.isInitialized) activity.finish()
            prefs.edit().clear().apply {
                preferences.forEach { (key, value) -> when (value) {
                    is String -> putString(key, value)
                    is Boolean -> putBoolean(key, value)
                    is Int -> putInt(key, value)
                    is Long -> putLong(key, value)
                    is Float -> putFloat(key, value)
                    is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
                } }
            }.commit()
            for (key in listOf("tv_theme_mode", "tv_light_theme")) theme[key]?.let { Prefers.put(key, it) } ?: Prefers.remove(key)
            JetStreamThemeController.refresh()
        }
    }

    @Test fun shouldPersistAllFollowTargetsWithoutOpeningAnAccountPicker() {
        main { CalendarBrowserDialogs(activity, { fail("Account must not open") }, {}).settings() }
        assertTrue(device.wait(Until.hasObject(By.text(context.getString(R.string.calendar_save_targets))), 5000))
        device.findObject(By.text(context.getString(R.string.calendar_save_targets))).click()
        val selectAll = By.text(context.getString(R.string.calendar_select_all))
        assertTrue(device.wait(Until.hasObject(selectAll), 5000))
        device.findObject(selectAll).click()
        assertTrue("Select all closes the target dialog", device.wait(Until.gone(selectAll), 5000))
        main { assertEquals(CalendarFollowTarget.entries.toSet(), CalendarPreferences.targets) }
        main { CalendarBrowserDialogs(activity, {}, {}).settings() }
        device.wait(Until.hasObject(By.text(context.getString(R.string.calendar_save_targets))), 5000)
        device.findObject(By.text(context.getString(R.string.calendar_save_targets))).click()
        assertTrue(device.wait(Until.hasObject(By.text(context.getString(R.string.calendar_select_all))), 5000))
        saveScreenshot("calendar-follow-targets")
        device.pressBack()
    }

    @Test fun shouldKeepFiltersSeparateForEachSourceAndMode() {
        main {
            CalendarPreferences.saveQuery(CalendarSelection.ALL, "public", CalendarQuery(country = "JP", sort = CalendarSort.RATING))
            CalendarPreferences.saveQuery(CalendarSelection.BANGUMI, "public", CalendarQuery(minimumRating = 8))
            CalendarPreferences.saveQuery(CalendarSelection.ALL, "following", CalendarQuery(genre = "喜剧"))
            assertEquals("JP", CalendarPreferences.query(CalendarSelection.ALL, "public").country)
            assertEquals(8, CalendarPreferences.query(CalendarSelection.BANGUMI, "public").minimumRating)
            assertEquals("喜剧", CalendarPreferences.query(CalendarSelection.ALL, "following").genre)
            CalendarBrowserDialogs(activity, {}, {}).filters(CalendarSelection.ALL, "public", emptyList())
        }
        val reset = By.text(context.getString(R.string.calendar_reset))
        assertTrue(device.wait(Until.hasObject(reset), 5000))
        saveScreenshot("calendar-filter-sort")
        device.findObject(reset).click()
        assertTrue("Reset closes the filter dialog", device.wait(Until.gone(reset), 5000))
        main {
            assertEquals(CalendarQuery(), CalendarPreferences.query(CalendarSelection.ALL, "public"))
            assertEquals(8, CalendarPreferences.query(CalendarSelection.BANGUMI, "public").minimumRating)
            assertEquals("喜剧", CalendarPreferences.query(CalendarSelection.ALL, "following").genre)
        }
    }

    @Test fun shouldReachFilterSettingsAndPartialFollowActionsWithRemote() {
        val actions = mutableListOf<String>()
        main {
            activity.calendar().setListener(object : AiringCalendarView.Listener {
                override fun onAction(action: String, key: String) { actions.add(action) }
                override fun onFocused(key: String) = Unit
            })
        }
        for (key in listOf("filters", "settings", "unfollow", "follow")) {
            main { activity.calendar().focusKey(key) }
            val until = SystemClock.uptimeMillis() + 5000
            var matched = false
            while (!matched && SystemClock.uptimeMillis() < until) {
                main { matched = activity.calendar().focusedKey() == key }
                if (!matched) SystemClock.sleep(30)
            }
            assertTrue("Focus $key", matched)
            device.pressDPadCenter()
            instrumentation.waitForIdleSync()
            main { assertTrue("Action $key", key in actions) }
        }
        for (light in listOf(false, true)) {
            main { RexTheme.setLight(light); RefreshEvent.theme() }
            instrumentation.waitForIdleSync()
            assertTrue(device.hasObject(By.res("settings")))
            assertTrue(device.hasObject(By.res("follow")))
            saveScreenshot(if (light) "calendar-aggregate-light" else "calendar-aggregate-dark")
        }
    }

    @Test fun shouldSaveNativeBangumiLocallyWithoutAConnectedAccount() {
        val key = "bangumi:subject:999999987"
        main {
            assertNull("Fixture must not replace an existing favorite", Keep.findDiscover(key))
            val entry = AiringCalendarEntry(Vod().apply { id = key; name = "Calendar local fixture" }, LocalDate.of(2026, 11, 29),
                provider = CalendarProvider.BANGUMI, remoteId = 999999987)
            try {
                CalendarLocalFollows.setFollowing(entry, true)
                CalendarLocalFollows.setFollowing(entry, true)
                assertEquals(1, CalendarLocalFollows.matching(entry).size)
                val keep = Keep.findDiscover(key)
                assertNotNull(keep)
                assertEquals(Keep.TYPE_DISCOVER, keep.type)
                assertEquals(key, keep.mediaRef)
                CalendarLocalFollows.setFollowing(entry, false)
                assertNull(Keep.findDiscover(key))
            } finally { Keep.findDiscover(key)?.delete() }
        }
    }

    @Test fun shouldProjectLargeCalendarOffMainThreadAndReuseItForRepeatedStatusUpdates() {
        val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
        val computations = java.util.concurrent.atomic.AtomicInteger()
        val timings = mutableListOf<Long>()
        val date = LocalDate.of(2026, 11, 29)
        val rows = (1..500).flatMap { id ->
            listOf(CalendarProvider.TMDB, CalendarProvider.TRAKT, CalendarProvider.BANGUMI).map { provider ->
                AiringCalendarEntry(Vod().apply {
                    this.id = if (provider == CalendarProvider.BANGUMI) "bangumi:subject:$id" else "tmdb:tv:$id"
                    name = "作品 $id"; content = "中文简介"
                }, date, provider = provider, remoteId = id.toLong(), facts = CalendarFacts(heat = id.toDouble(), rating = 8.0))
            }
        }
        val projection = CalendarProjection({ task -> worker.execute(task) }, { task -> com.fongmi.android.tv.App.post(Runnable { task() }) }) { items, aggregate, query, day ->
            assertNotEquals(android.os.Looper.getMainLooper(), android.os.Looper.myLooper())
            computations.incrementAndGet()
            val start = SystemClock.elapsedRealtime()
            query.apply(if (aggregate) CalendarMerge.merge(items.filter { it.date == day }) else items)
                .also { timings.add(SystemClock.elapsedRealtime() - start) }
        }
        try {
            repeat(3) { index ->
                val done = java.util.concurrent.CountDownLatch(1)
                main { projection.submit(AiringCalendarResult(rows, false, false), true, CalendarQuery(ascending = index % 2 == 0), date) {
                    assertEquals(android.os.Looper.getMainLooper(), android.os.Looper.myLooper())
                    assertEquals(1000, it.items.size)
                    done.countDown()
                } }
                assertTrue("Large projection completes without blocking main", done.await(15, java.util.concurrent.TimeUnit.SECONDS))
            }
            val before = computations.get()
            val done = java.util.concurrent.CountDownLatch(1)
            main { repeat(100) {
                projection.submit(AiringCalendarResult(rows, false, false, enriching = true), true, CalendarQuery(ascending = true), date) { done.countDown() }
            } }
            assertTrue(done.await(5, java.util.concurrent.TimeUnit.SECONDS))
            assertEquals("Status changes reuse the sorted projection", before, computations.get())
            val output = File(context.getExternalFilesDir(null), "native-usability-evidence/calendar-performance.json")
            output.parentFile!!.mkdirs()
            output.writeText(org.json.JSONObject().put("inputRows", rows.size).put("uniqueRows", 1000)
                .put("projectionMillis", org.json.JSONArray(timings)).put("repeatedStatusUpdates", 100)
                .put("additionalComputations", computations.get() - before).put("offMainThread", true).toString(2))
        } finally { projection.cancel(); worker.shutdownNow() }
    }

    private fun main(action: () -> Unit) = instrumentation.runOnMainSync(action)
    private fun saveScreenshot(name: String) {
        val directory = File(context.getExternalFilesDir(null), "native-usability-evidence").apply { mkdirs() }
        assertTrue(device.takeScreenshot(File(directory, "$name.png")))
    }
}
