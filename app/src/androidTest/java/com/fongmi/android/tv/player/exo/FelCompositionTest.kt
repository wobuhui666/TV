package com.fongmi.android.tv.player.exo

import android.graphics.PixelFormat
import android.media.ImageReader
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(AndroidJUnit4::class)
class FelCompositionTest {
    // Two P010 planes with row padding and overlapping Android U and V views.
    private fun picture(size: Int, luma: Int): FelNative.P010 {
        val stride = 2 * size + 16
        fun plane(rows: Int, value: Int): ByteBuffer =
            ByteBuffer.allocateDirect(rows * stride).order(ByteOrder.nativeOrder()).apply {
                repeat(capacity() / 2) { putShort((value shl 6).toShort()) }
                flip()
            }
        val y = plane(size, luma)
        val chroma = plane(size / 2, 512)
        val u = chroma.duplicate().apply { limit(capacity() - 2) }.slice()
        val v = chroma.duplicate().apply { position(2) }.slice()
        return FelNative.P010(y, u, v, size, size, stride, stride)
    }

    @Test
    fun enhancementResidualChangesThePresentedPixels() {
        val native = FelNative(128, 128, false)
        val output = ImageReader.newInstance(128, 128, PixelFormat.RGBA_8888, 3)
        try {
            native.setSurface(output.surface)
            val base = picture(128, 400)
            fun render(ptsUs: Long, level: Int): Int {
                val packet = FelNativeTest.sample()
                native.split(packet, 0, packet.remaining(), ptsUs)
                native.draw(base, picture(64, level), ptsUs, 0L)
                return readCenter(output)
            }
            val dark = render(0, 384)
            val neutral = render(40_000, 512)
            val bright = render(80_000, 640)
            val result = "FEL center RGB sums: $dark $neutral $bright"
            android.util.Log.i("FelGpu", result)
            assertTrue(result, dark + 12 < neutral && neutral + 12 < bright)

            // A second presentation cannot borrow the metadata of a retired frame.
            assertThrows(IllegalStateException::class.java) {
                native.draw(base, picture(64, 512), 80_000, 0L)
            }
            native.setSurface(null)
            native.flush()
            native.setSurface(output.surface)
            val again = render(0, 512)
            assertTrue(kotlin.math.abs(neutral - again) < 8)
        } finally {
            native.release()
            output.close()
        }
    }

    private fun readCenter(output: ImageReader): Int {
        val deadline = SystemClock.elapsedRealtime() + 5_000
        while (SystemClock.elapsedRealtime() < deadline) {
            output.acquireNextImage()?.use { image ->
                val plane = image.planes[0]
                val offset = plane.rowStride * (image.height / 2) + plane.pixelStride * (image.width / 2)
                return (0..2).sumOf { plane.buffer.get(offset + it).toInt() and 255 }
            }
            SystemClock.sleep(10)
        }
        throw AssertionError("No rendered FEL image")
    }
}
