package com.fongmi.android.tv.player.mpv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fongmi.android.tv.player.audio.AlwaveCapsules
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.roundToInt

/** Captures the actual native View, with the exact targets/timing of the upstream fixture. */
@RunWith(AndroidJUnit4::class)
class AlwaveRenderingAndroidTest {
    @Test fun shouldRenderUpstreamWhiteCapsulesAndPausedDots() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        assertEquals("com.fongmi.android.tv.spectrum", context.packageName)
        val root = File(context.filesDir, "alwave-frames").apply { mkdirs() }
        val report = JSONObject()
        instrumentation.runOnMainSync {
            // Keep the production View internal; inspect its actual state/drawing without a test-only API.
            val type = Class.forName("com.fongmi.android.tv.ui.custom.PlaybackSpectrumView")
            val view = type.getConstructor(Context::class.java).newInstance(context) as View
            val model = type.getDeclaredField("capsules").apply { isAccessible = true }.get(view) as AlwaveCapsules
            val density = context.resources.displayMetrics.density
            val width = (28 * density).roundToInt()
            val height = (24 * density).roundToInt()
            view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, width, height)
            val targets = doubleArrayOf(0.9, 0.2, 1.0, 0.75, 0.45, 0.1)
            val frames = JSONArray()
            for (index in 0..120) {
                model.step(targets, 1.0 / 60.0, index < 60)
                if (index !in setOf(0, 5, 12, 59, 65, 72, 120)) continue
                val bitmap = Bitmap.createBitmap(width * 8, height * 8, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                canvas.drawColor(Color.BLACK)
                canvas.scale(8f, 8f)
                view.draw(canvas)
                var whitePixels = 0
                for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
                    val color = bitmap.getPixel(x, y)
                    assertEquals("No tint", Color.red(color), Color.green(color))
                    assertEquals("No tint", Color.red(color), Color.blue(color))
                    if (color == Color.WHITE) whitePixels++
                }
                assertTrue("White capsule interiors", whitePixels > 200)
                File(root, "frame-$index.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                bitmap.recycle()
                frames.put(JSONObject().put("frame", index).put("positions", JSONArray(model.positions.toList()))
                    .put("whitePixels", whitePixels))
            }
            assertTrue(model.isSettled(targets, false))
            report.put("density", density).put("widthPx", width).put("heightPx", height)
                .put("scale", 8).put("frames", frames).put("passed", true)
        }
        File(root, "result.json").writeText(report.toString(2))
    }
}
