package com.fongmi.android.tv.player.mpv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fongmi.android.tv.player.audio.AlwaveCapsules
import com.fongmi.android.tv.player.audio.AudioSpectrumSource
import kotlin.math.abs
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.roundToInt

/** Captures upstream geometry/timing in the actual native View at the app's softer opacity. */
@RunWith(AndroidJUnit4::class)
class AlwaveRenderingAndroidTest {
    @Test fun shouldRenderUpstreamCapsulesWithThemeColorsAndPausedDots() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        assertEquals("com.fongmi.android.tv.spectrum", context.packageName)
        val root = File(context.filesDir, "alwave-frames").apply { mkdirs() }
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
            val bind = type.getMethod("bind", AudioSpectrumSource::class.java, Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            val themes = listOf(Triple("dark", Color.rgb(242, 242, 242), Color.rgb(23, 24, 28)),
                Triple("light", Color.rgb(26, 32, 48), Color.rgb(249, 250, 255)))
            // Rebind the same View so theme changes are checked without recreating the component.
            for ((name, foreground, background) in themes) {
                model.reset()
                bind.invoke(view, null, false, Color.argb(217, Color.red(foreground), Color.green(foreground), Color.blue(foreground)))
                val directory = if (name == "dark") root else File(root, name).apply { mkdirs() }
                val channels = listOf<(Int) -> Int>(Color::red, Color::green, Color::blue)
                val expected = channels.map { (it(foreground) * 217 + it(background) * 38 + 127) / 255 }
                val targets = doubleArrayOf(0.9, 0.2, 1.0, 0.75, 0.45, 0.1)
                val frames = JSONArray()
                for (index in 0..120) {
                    model.step(targets, 1.0 / 60.0, index < 60)
                    if (index !in setOf(0, 5, 12, 59, 65, 72, 120)) continue
                    val bitmap = Bitmap.createBitmap(width * 8, height * 8, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bitmap)
                    canvas.drawColor(background)
                    canvas.scale(8f, 8f)
                    view.draw(canvas)
                    var interiorPixels = 0
                    for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
                        val color = bitmap.getPixel(x, y)
                        for ((i, channel) in channels.withIndex()) {
                            assertTrue("$name foreground blends with surface", channel(color) in
                                minOf(channel(background), expected[i]) - 1..maxOf(channel(background), expected[i]) + 1)
                        }
                        if (channels.indices.all { abs(channels[it](color) - expected[it]) <= 1 }) interiorPixels++
                    }
                    assertTrue("$name capsule interiors remain visible", interiorPixels > 200)
                    File(directory, "frame-$index.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    bitmap.recycle()
                    frames.put(JSONObject().put("frame", index).put("positions", JSONArray(model.positions.toList()))
                        .put("interiorPixels", interiorPixels))
                }
                assertTrue(model.isSettled(targets, false))
                val transparent = Bitmap.createBitmap(width * 8, height * 8, Bitmap.Config.ARGB_8888)
                val transparentCanvas = Canvas(transparent).apply { scale(8f, 8f) }
                view.draw(transparentCanvas)
                var maxAlpha = 0
                for (y in 0 until transparent.height) for (x in 0 until transparent.width) {
                    maxAlpha = maxOf(maxAlpha, Color.alpha(transparent.getPixel(x, y)))
                }
                assertEquals("$name paint preserves 85% opacity", 217, maxAlpha)
                transparent.recycle()
                val report = JSONObject().put("density", density).put("widthPx", width).put("heightPx", height)
                    .put("scale", 8).put("paintAlpha", 217).put("foregroundColor", "#%06x".format(foreground and 0xffffff))
                    .put("backgroundColor", "#%06x".format(background and 0xffffff)).put("frames", frames).put("passed", true)
                File(directory, "result.json").writeText(report.toString(2))
            }
        }
    }
}
