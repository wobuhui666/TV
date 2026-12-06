package com.fongmi.android.tv.test

import android.graphics.Bitmap
import androidx.core.app.LocaleManagerCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.fongmi.android.tv.R
import com.fongmi.android.tv.ui.activity.SettingActivity
import com.fongmi.android.tv.ui.custom.JetStreamSettingView
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppLanguageSettingsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)

    @Test
    fun shouldLocalizeSettingsAndRestoreSystemLanguage() {
        ActivityScenario.launch(SettingActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertEquals("en", LocaleManagerCompat.getSystemLocales(activity)[0]?.language)
                activity.findViewById<JetStreamSettingView>(R.id.settingView)
                    .showSection(JetStreamSettingView.SECTION_APP)
            }
            find("App language")
            capture("app-language-entry")
            find("App language").click()
            find("简体中文")
            capture("app-language-picker")
            find("简体中文").click()
            find("应用语言")
            capture("app-language-simplified")

            scenario.recreate()
            find("应用语言").click()
            find("跟随系统").click()
            find("App language")
        }
    }

    private fun find(text: String): UiObject2 =
        requireNotNull(device.wait(Until.findObject(By.text(text)), 20_000)) { "Missing setting text: $text" }

    private fun capture(name: String) {
        device.waitForIdle()
        val directory = requireNotNull(instrumentation.targetContext.getExternalFilesDir("native-usability-evidence"))
        val screenshot = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        File(directory, name + ".png").outputStream().use {
            assertTrue(screenshot.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }
}
