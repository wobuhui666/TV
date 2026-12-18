package com.fongmi.android.tv.ui

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fongmi.android.tv.test.CorePlaybackActivity
import com.fongmi.android.tv.ui.custom.JetStreamHomeNavView
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class HomeNavOverflowAndroidTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun shouldKeepEveryTabVisibleAndActionableInANarrowToolbar() {
        val context = instrumentation.targetContext
        val activity = instrumentation.startActivitySync(
            Intent(context, CorePlaybackActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as CorePlaybackActivity
        try {
            val labels = listOf("Home", "Library", "Discover", "Live", "Calendar", "Search", "My TV")
            val clicked = AtomicReference<String>()
            lateinit var nav: JetStreamHomeNavView
            instrumentation.runOnMainSync {
                nav = JetStreamHomeNavView(activity)
                nav.setItems(labels.map { JetStreamHomeNavView.NavItem(it, it, 0) })
                nav.setSelectedKey(labels.first())
                nav.listener = object : JetStreamHomeNavView.Listener {
                    override fun onNavClick(key: String) { clicked.set(key) }
                    override fun onNavLongClick(key: String) { clicked.set("long press") }
                }
                val density = nav.resources.displayMetrics.density
                val row = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
                row.addView(nav, LinearLayout.LayoutParams(0, (48 * density).roundToInt(), 1f))
                val params = ViewGroup.LayoutParams((220 * density).roundToInt(), (48 * density).roundToInt())
                activity.setContentView(row, params)
            }
            instrumentation.waitForIdleSync()
            // A previous Activity may have left Android in touch mode.
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
            instrumentation.runOnMainSync { nav.requestFocus() }
            fun confirm(label: String) {
                awaitVisibleFocus(nav, label)
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                instrumentation.waitForIdleSync()
                assertEquals(label, clicked.getAndSet(null))
            }
            confirm(labels.first())
            for (label in labels.drop(1)) {
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
                confirm(label)
            }
            for (label in labels.asReversed().drop(1)) {
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT)
                confirm(label)
            }
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    private fun awaitVisibleFocus(nav: JetStreamHomeNavView, label: String) {
        val bounds = Rect()
        val deadline = SystemClock.uptimeMillis() + 4_000
        while (SystemClock.uptimeMillis() < deadline) {
            var visible = false
            instrumentation.runOnMainSync {
                val target = nav.findFocus() ?: return@runOnMainSync
                if (target === nav) return@runOnMainSync
                // AndroidComposeView exposes its focused child's rectangle in local coordinates.
                target.getFocusedRect(bounds)
                val density = nav.resources.displayMetrics.density
                visible = bounds.width() >= 60 * density && bounds.left >= density &&
                    bounds.right <= target.width - density
            }
            if (visible) return
            SystemClock.sleep(40)
        }
        fail("Focused tab $label must fit within the toolbar with room for its outline. Bounds $bounds")
    }
}
