package com.fongmi.android.tv.ui

import android.animation.ValueAnimator
import android.os.SystemClock
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fongmi.android.tv.ui.custom.JetStreamAnimator
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.FutureTask

@RunWith(AndroidJUnit4::class)
class PosterFocusAnimationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test fun shouldKeepSelectionWithoutAnimatingUnchangedProperties() {
        val card = main {
            val view = CountingView()
            JetStreamAnimator.animateFocus(view, true, 1f, 0)
            assertTrue(view.isSelected)
            JetStreamAnimator.animateFocus(view, false, 1f, 0)
            assertFalse(view.isSelected)
            view
        }
        SystemClock.sleep(250)
        assertEquals(0, main { card.writes })
    }

    @Test fun shouldReverseFromCurrentScaleAndElevationAndSettleWithoutOvershoot() {
        val card = main {
            assertTrue("Enable animator_duration_scale for this test", ValueAnimator.areAnimatorsEnabled())
            val view = View(context)
            view.scaleX = 1.02f
            view.scaleY = 1.02f
            view.translationZ = 3f
            JetStreamAnimator.animateFocus(view, true, 1.04f, 12)
            JetStreamAnimator.animateFocus(view, false, 1.04f, 12)
            assertEquals(1.02f, view.scaleX, 0.0001f)
            assertEquals(3f, view.translationZ, 0.0001f)
            view
        }
        val deadline = SystemClock.uptimeMillis() + 3000
        while (SystemClock.uptimeMillis() < deadline) {
            val settled = main {
                assertEquals(card.scaleX, card.scaleY, 0.0001f)
                assertTrue(card.scaleX in 1f..1.02f)
                assertTrue(card.translationZ in 0f..3f)
                !card.isSelected && card.scaleX == 1f && card.translationZ == 0f
            }
            if (settled) return
            SystemClock.sleep(16)
        }
        fail("The last focus change did not settle")
    }

    @Test fun shouldCancelPendingFramesWhenRecyclingACard() {
        val card = main {
            val view = View(context)
            JetStreamAnimator.animateFocus(view, true)
            JetStreamAnimator.reset(view)
            view
        }
        SystemClock.sleep(250)
        main {
            assertFalse(card.isSelected)
            assertEquals(1f, card.scaleX, 0f)
            assertEquals(1f, card.scaleY, 0f)
            assertEquals(0f, card.translationZ, 0f)
        }
    }

    private inner class CountingView : View(this@PosterFocusAnimationTest.context) {
        var writes = 0
        override fun setScaleX(value: Float) { writes++; super.setScaleX(value) }
        override fun setScaleY(value: Float) { writes++; super.setScaleY(value) }
        override fun setTranslationZ(value: Float) { writes++; super.setTranslationZ(value) }
    }

    private fun <T> main(block: () -> T): T {
        val task = FutureTask { block() }
        instrumentation.runOnMainSync(task)
        return task.get()
    }
}
