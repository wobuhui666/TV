package com.fongmi.android.tv.ui

import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.fongmi.android.tv.R
import com.fongmi.android.tv.setting.PreloadSetting
import com.fongmi.android.tv.test.NativeUiEvidence
import com.fongmi.android.tv.ui.activity.SettingActivity
import com.fongmi.android.tv.ui.custom.JetStreamSettingView
import com.fongmi.android.tv.ui.dialog.PreloadDialog
import com.github.catvod.utils.Prefers
import com.google.android.material.slider.Slider
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class PreloadSettingsAndroidTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val keys = listOf("preload", "preload_size", "preload_time", "preload_next", "preload_next_size", "preload_next_time")
    private var saved: Map<String, Any?> = emptyMap()
    private var preferencesSaved = false
    private var activity: SettingActivity? = null

    @Before fun setup() {
        assertEquals("Disposable preview only", "com.fongmi.android.tv.preview", instrumentation.targetContext.packageName)
        main {
            saved = Prefers.getPrefers().all.filterKeys { it in keys }
            preferencesSaved = true
            keys.forEach(Prefers::remove)
            PreloadSetting.putPreloadSizeMb(256)
            PreloadSetting.putPreloadTimeSeconds(80)
        }
        open()
    }

    @After fun cleanup() {
        close()
        if (!preferencesSaved) return
        main {
            keys.forEach { key -> saved[key]?.let { Prefers.put(key, it) } ?: Prefers.remove(key) }
        }
    }

    @Test fun shouldPersistRemoteSliderChangesIndependentlyOfCurrentVideoPreload() {
        assertTrue(PreloadSetting.isNextEpisode())
        assertFalse(PreloadSetting.isPreload())
        assertEquals(64, PreloadSetting.getNextEpisodeSizeMb())
        assertEquals(10, PreloadSetting.getNextEpisodeTimeSeconds())
        assertVisible(R.string.preload_next_size)
        assertVisible(R.string.preload_next_time)

        openSlider(R.string.preload_next_size)
        NativeUiEvidence.capture("next-preload-capacity")
        device.pressDPadRight()
        await("Remote changes capacity in 16 MB steps") { PreloadSetting.getNextEpisodeSizeMb() == 80 }
        device.pressDPadCenter()
        await("Capacity chooser closes") { read { activity!!.hasWindowFocus() } }

        openSlider(R.string.preload_next_time)
        device.pressDPadRight()
        await("Remote changes duration in 5 second steps") { PreloadSetting.getNextEpisodeTimeSeconds() == 15 }
        device.pressDPadCenter()
        await("Duration chooser closes") { read { activity!!.hasWindowFocus() } }
        assertEquals(256, PreloadSetting.getPreloadSizeMb())
        assertEquals(80, PreloadSetting.getPreloadTimeSeconds())
        NativeUiEvidence.capture("next-preload-settings")

        click(R.string.preload_next_episode)
        await("Turning off next preload hides its controls") {
            !device.hasObject(By.text(text(R.string.preload_next_size))) && !device.hasObject(By.text(text(R.string.preload_next_time)))
        }
        main { activity!!.onSettingAction(JetStreamSettingView.KEY_PRELOAD) }
        assertTrue("Current-video preload is enabled independently", PreloadSetting.isPreload())
        assertVisible(R.string.player_preload_size)
        assertVisible(R.string.player_preload_time)
        click(R.string.preload_next_episode)
        close()
        open()
        assertVisible(R.string.preload_next_size)
        assertVisible(R.string.preload_next_time)
        assertEquals(80, PreloadSetting.getNextEpisodeSizeMb())
        assertEquals(15, PreloadSetting.getNextEpisodeTimeSeconds())
        openSlider(R.string.preload_next_size)
        assertEquals(80f, read { slider().value }, 0f)
    }

    @Test fun shouldClampImportedLimitsBeforeShowingTheSliders() {
        main {
            Prefers.put("preload_next_size", Int.MIN_VALUE)
            Prefers.put("preload_next_time", Int.MAX_VALUE)
        }
        openSlider(R.string.preload_next_size)
        assertEquals(16f, read { slider().value }, 0f)
        device.pressDPadCenter()
        await("Capacity chooser closes") { read { activity!!.hasWindowFocus() } }
        openSlider(R.string.preload_next_time)
        assertEquals(120f, read { slider().value }, 0f)
    }

    private fun open() {
        activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, SettingActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as SettingActivity
        await("Settings window") { read { activity!!.hasWindowFocus() } }
        main { activity!!.findViewById<JetStreamSettingView>(R.id.settingView).showSection(JetStreamSettingView.SECTION_PRELOAD) }
    }

    private fun close() {
        val current = activity ?: return
        main { current.finish() }
        await("Settings closes") { read { current.isDestroyed } }
        activity = null
    }

    private fun openSlider(label: Int) {
        click(label)
        await("Preload slider receives remote focus") { read {
            val dialog = activity!!.supportFragmentManager.fragments.filterIsInstance<PreloadDialog>().firstOrNull()
            dialog?.dialog?.findViewById<Slider>(R.id.slider)?.hasFocus() == true
        } }
    }

    private fun slider(): Slider = activity!!.supportFragmentManager.fragments.filterIsInstance<PreloadDialog>()
        .single().requireDialog().findViewById(R.id.slider)

    private fun text(resource: Int) = instrumentation.targetContext.getString(resource)

    private fun assertVisible(resource: Int) {
        assertNotNull(text(resource), findVisibleRow(resource))
    }

    private fun click(resource: Int) {
        val row = findVisibleRow(resource)
        assertNotNull(text(resource), row)
        row!!.click()
    }

    private fun findVisibleRow(resource: Int): UiObject2? {
        freshRow(resource)?.let { return it }
        val deadline = SystemClock.uptimeMillis() + 5000
        while (SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(50)
            freshRow(resource)?.let { return it }
        }
        // LazyColumn retains its scroll anchor when optional rows disappear.
        // Navigate the real list before requiring a newly inserted row to be visible.
        for (direction in listOf(Direction.UP, Direction.DOWN)) {
            repeat(6) {
                val list = device.findObjects(By.scrollable(true)).maxByOrNull { it.visibleBounds.centerX() }
                    ?: return@repeat
                list.scroll(direction, 0.8f)
                freshRow(resource)?.let { return it }
            }
        }
        NativeUiEvidence.capture("preload-missing-$resource")
        return null
    }

    private fun freshRow(resource: Int): UiObject2? {
        // Compose updates existing virtual-node IDs when optional settings change.
        // Refresh UiAutomation's cache before querying the new row labels.
        if (Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.clearCache()
        else instrumentation.uiAutomation.rootInActiveWindow?.refresh()
        return device.findObject(By.text(text(resource)))
    }

    private fun main(action: () -> Unit) = instrumentation.runOnMainSync(action)

    private fun <T> read(action: () -> T): T {
        val value = AtomicReference<T>()
        main { value.set(action()) }
        return value.get()
    }

    private fun await(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 5000
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return
            SystemClock.sleep(40)
        }
        fail(message)
    }
}
