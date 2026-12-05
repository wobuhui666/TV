package com.fongmi.android.tv.test

import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.activity.OnBackPressedCallback
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.fongmi.android.tv.R
import com.fongmi.android.tv.setting.PlayerSetting
import com.fongmi.android.tv.ui.activity.TvPreviewActivity
import com.fongmi.android.tv.ui.custom.JetStreamVodControlView
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlayerEngineDrawerTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)

    @Test
    fun shouldKeepEngineSelectionSeparateFromFocusAndReturnToThePlayerRow() {
        val host = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, TvPreviewActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as TvPreviewActivity
        val exo = host.getString(R.string.play_exo)
        val mpv = host.getString(R.string.play_mpv)
        val player = host.getString(R.string.playback_command_player)
        val scale = host.getString(R.string.playback_command_scale)
        val external = host.getString(R.string.playback_external_player)
        val debug = host.getString(R.string.player_debug)
        val engineChanges = AtomicInteger()
        val externalClicks = AtomicInteger()
        val debugClicks = AtomicInteger()
        try {
            instrumentation.runOnMainSync {
                host.showPage("playback")
                val controls = host.controls
                var engine = PlayerSetting.ENGINE_EXO
                controls.setCommand("scale", "16:9", true, false)
                controls.setCommand("player", exo, true, false)
                host.onBackPressedDispatcher.addCallback(host, object : OnBackPressedCallback(true) {
                    override fun handleOnBackPressed() {
                        if (!controls.dismissPlayerEngineMenu()) host.finish()
                    }
                })
                controls.setListener(object : JetStreamVodControlView.Listener {
                    override fun onCommand(key: String) {
                        if (key != "player") return
                        controls.showPlayerEngineMenu(engine, false, {
                            engine = it
                            engineChanges.incrementAndGet()
                            controls.setCommand("player", if (it == PlayerSetting.ENGINE_MPV) mpv else exo, true, false)
                        }, { externalClicks.incrementAndGet() }, { debugClicks.incrementAndGet() })
                    }

                    override fun onPlayPause() {}
                    override fun onPrevious() {}
                    override fun onNext() {}
                    override fun onRepeat() {}
                    override fun onCommandLongClick(key: String) {}
                    override fun onSeekTo(positionMs: Long) {}
                    override fun onShowControls() {}
                })
            }

            val settings = host.getString(R.string.vod_control_group_settings)
            checkNotNull(device.wait(Until.findObject(By.text(settings)), 8000)) { "Missing settings toolbar button" }.click()
            awaitRow(scale, focused = true)
            device.pressDPadDown()
            awaitRow(player, focused = true)
            capture(host, "settings")
            device.pressDPadCenter()
            awaitRow(exo, focused = true, selected = true)
            capture(host, "selected-and-focused")
            device.pressDPadDown()
            awaitRow(mpv, focused = true, selected = false)
            awaitRow(exo, focused = false, selected = true)
            capture(host, "selected-without-focus")
            device.pressBack()
            awaitRow(player, focused = true)
            assertEquals(0, engineChanges.get())

            device.pressDPadCenter()
            awaitRow(exo, focused = true, selected = true)
            device.pressDPadUp()
            assertNotNull(device.wait(Until.findObject(By.desc(debug).focused(true)), 8000))
            device.pressDPadCenter()
            awaitRow(player, focused = true)
            assertEquals(1, debugClicks.get())

            device.pressDPadCenter()
            awaitRow(exo, focused = true, selected = true)
            device.pressDPadDown()
            awaitRow(mpv, focused = true, selected = false)
            device.pressDPadCenter()
            awaitRow(player, focused = true)
            assertEquals(1, engineChanges.get())

            device.pressDPadCenter()
            awaitRow(mpv, focused = true, selected = true)
            awaitRow(exo, focused = false, selected = false)
            device.pressDPadLeft()
            awaitRow(player, focused = true)

            device.pressDPadCenter()
            awaitRow(mpv, focused = true, selected = true)
            device.pressDPadDown()
            awaitRow(external, focused = true, selected = false)
            device.pressDPadCenter()
            awaitRow(player, focused = true)
            assertEquals(1, externalClicks.get())
            assertEquals(1, engineChanges.get())
        } finally {
            instrumentation.runOnMainSync { host.finish() }
        }
    }

    private fun awaitRow(text: String, focused: Boolean, selected: Boolean? = null) {
        val deadline = SystemClock.uptimeMillis() + 8000
        while (SystemClock.uptimeMillis() < deadline) {
            if (Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.clearCache()
            val label = device.findObject(By.text(text))
            val row = if (label?.isFocusable == true) label else label?.parent
            if (row != null && row.isFocused == focused && (selected == null || row.isSelected == selected)) return
            SystemClock.sleep(100)
        }
        throw AssertionError("Missing row $text with focused=$focused and selected=$selected")
    }

    private fun capture(host: TvPreviewActivity, name: String) {
        if (InstrumentationRegistry.getArguments().getString("native_ui_evidence") != "true") return
        val output = File(host.getExternalFilesDir(null), "upstream-verification")
        assertTrue(output.isDirectory || output.mkdirs())
        device.waitForIdle()
        assertTrue(device.takeScreenshot(File(output, "playback-engine-$name.png")))
    }
}
