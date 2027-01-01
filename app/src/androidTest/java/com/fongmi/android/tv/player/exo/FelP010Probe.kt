package com.fongmi.android.tv.player.exo

import android.graphics.ImageFormat
import android.graphics.PixelFormat
import android.media.Image
import android.media.ImageReader
import android.media.MediaCodec
import android.media.MediaCodecInfo.CodecCapabilities.COLOR_FormatYUVP010
import android.media.MediaCodecInfo.CodecProfileLevel.VP9Profile2
import android.media.MediaFormat
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteOrder

// Emulator probe for real P010 Images. VP9 supplies pixels only. The RPU is synthetic.
@RunWith(AndroidJUnit4::class)
class FelP010Probe {
    @Test
    fun dualVp9P010ImagesChangeThePresentedPixels() {
        val mode = InstrumentationRegistry.getArguments().getString("pixels", "direct")
        Log.i("FelGpu", "starting mode=$mode")
        val thread = Thread.currentThread()
        val watchdog = Thread {
            try {
                Thread.sleep(15000)
                for (frame in thread.stackTrace) Log.i("FelGpu", "STUCK at $frame")
            } catch (_: InterruptedException) { }
        }
        watchdog.isDaemon = true
        watchdog.start()
        val native = FelNative(128, 128, false)
        try {
            ImageReader.newInstance(128, 128, PixelFormat.RGBA_8888, 3).use { output ->
                native.setSurface(output.surface)
                try {
                    decoder(128, true) { bl ->
                        decoder(64, false) { el ->
                            val queue = FelFrameQueue()
                            val sums = listOf(385, 512, 639).mapIndexed { i, level ->
                                val pts = 100_000L + i * 40_000L
                                val sample = FelNativeTest.sample()
                                Log.i("FelGpu", "before native.split(")
                                native.split(sample, 0, sample.remaining(), pts)
                                queue.queued(pts, false)
                                Log.i("FelGpu", "before submit(bl,")
                                submit(bl, 128, 401, pts)
                                Log.i("FelGpu", "before submit(el,")
                                submit(el, 64, level, pts)
                                Log.i("FelGpu", "before queue.baseOutput(")
                                queue.baseOutput(picture(bl, "BL"), false)
                                Log.i("FelGpu", "before queue.enhancementOutput(")
                                queue.enhancementOutput(picture(el, "EL"), false)
                                val frame = checkNotNull(queue.acquire())
                                try {
                                    assertEquals(pts, frame.base.ptsUs)
                                    assertEquals(pts, frame.enhancement.ptsUs)
                                    image(bl, frame.base, 128, 401).use { base ->
                                        image(el, frame.enhancement, 64, level).use { extra ->
                                            Log.i("FelGpu", "before native.draw(")
                                            if (mode == "direct") native.draw(base, extra, pts, 0L)
                                            else {
                                                val pad = if (mode == "padded") 16 else 0
                                                native.draw(copy(base, pad), copy(extra, pad), pts, 0L)
                                            }
                                            Log.i("FelGpu", "after draw")
                                        }
                                    }
                                } finally {
                                    Log.i("FelGpu", "before queue.release(")
                                    queue.release(frame.base.index)
                                    Log.i("FelGpu", "before el.releaseOutputBuffer(")
                                    el.releaseOutputBuffer(frame.enhancement.index, false)
                                    Log.i("FelGpu", "before bl.releaseOutputBuffer(")
                                    bl.releaseOutputBuffer(frame.base.index, false)
                                }
                                Log.i("FelGpu", "before readCenter(output)")
                                readCenter(output)
                            }
                            val result = "VP9 P010 FEL center RGB sums: $sums"
                            Log.i("FelGpu", result)
                            assertTrue(result, sums[0] + 12 < sums[1] && sums[1] + 12 < sums[2])
                        }
                    }
                } finally {
                    Log.i("FelGpu", "before native.setSurface(null)")
                    native.setSurface(null)
                }
            }
        } catch (failure: Throwable) {
            Log.e("FelGpu", "VP9 P010 probe failed", failure)
            throw failure
        } finally {
            native.release()
            watchdog.interrupt()
        }
    }

    private fun decoder(size: Int, pq: Boolean, block: (MediaCodec) -> Unit) {
        val codec = MediaCodec.createByCodecName("c2.android.vp9.decoder")
        try {
            val mime = MediaFormat.MIMETYPE_VIDEO_VP9
            val caps = codec.codecInfo.getCapabilitiesForType(mime)
            val fmt = MediaFormat.createVideoFormat(mime, size, size).apply {
                setInteger(MediaFormat.KEY_PROFILE, VP9Profile2)
                setInteger(MediaFormat.KEY_COLOR_FORMAT, COLOR_FormatYUVP010)
                if (pq) {
                    setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT2020)
                    setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
                    setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_ST2084)
                }
            }
            Log.i("FelGpu", "decoder=${codec.name} software=${codec.codecInfo.isSoftwareOnly} " +
                "profiles=${caps.profileLevels.map { it.profile }.distinct()} " +
                "colors=${caps.colorFormats.contentToString()} requested=$fmt")
            codec.configure(fmt, null, null, 0)
            codec.start()
            block(codec)
        } finally {
            Log.i("FelGpu", "before codec.release()")
            codec.release()
        }
    }

    private fun submit(codec: MediaCodec, size: Int, y: Int, pts: Long) {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val data = assets.open("fel-p010/$size-$y.vp9").use { it.readBytes() }
        Log.i("FelGpu", "dequeue $pts")
        val index = codec.dequeueInputBuffer(5_000_000L)
        check(index >= 0) { "VP9 input timeout size=$size pts=$pts" }
        checkNotNull(codec.getInputBuffer(index)).put(data)
        Log.i("FelGpu", "before codec.queueInputBuffer(")
        codec.queueInputBuffer(index, 0, data.size, pts, 0)
    }

    private fun picture(codec: MediaCodec, layer: String): FelFrameQueue.Buffer {
        val info = MediaCodec.BufferInfo()
        val deadline = SystemClock.elapsedRealtime() + 5_000
        while (SystemClock.elapsedRealtime() < deadline) {
            val index = codec.dequeueOutputBuffer(info, 100_000L)
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                Log.i("FelGpu", "$layer VP9 output format=${codec.outputFormat}")
            }
            if (index < 0) continue
            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                return FelFrameQueue.Buffer(index, info.presentationTimeUs, info.size, info.flags)
            }
            codec.releaseOutputBuffer(index, false)
        }
        error("$layer VP9 output timeout")
    }

    private fun image(codec: MediaCodec, buffer: FelFrameQueue.Buffer, size: Int, y: Int): Image {
        val fmt = codec.getOutputFormat(buffer.index)
        val image = checkNotNull(codec.getOutputImage(buffer.index)) { "No image for $fmt" }
        try {
            val planes = image.planes
            Log.i("FelGpu", "pts=${buffer.ptsUs} bytes=${buffer.size} image=${image.format} " +
                "crop=${image.cropRect} strides=${planes.map { it.rowStride to it.pixelStride }} fmt=$fmt")
            assertEquals(COLOR_FormatYUVP010, fmt.getInteger(MediaFormat.KEY_COLOR_FORMAT))
            assertEquals(ImageFormat.YCBCR_P010, image.format)
            assertEquals(size, image.cropRect.width())
            assertEquals(size, image.cropRect.height())
            assertEquals(3, planes.size)
            for ((i, plane) in planes.withIndex()) {
                val scale = if (i == 0) 1 else 2
                val bytes = plane.buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
                val offset = bytes.position() + image.cropRect.centerY() / scale * plane.rowStride +
                    image.cropRect.centerX() / scale * plane.pixelStride
                val word = bytes.getShort(offset).toInt() and 0xffff
                assertEquals("P010 plane $i", (if (i == 0) y else 512) shl 6, word)
            }
            Log.i("FelGpu", "before return image")
            return image
        } catch (failure: Throwable) {
            image.close()
            throw failure
        }
    }

    private fun copy(image: Image, pad: Int): FelNative.P010 {
        val src = FelNative.P010.from(image)
        val stride = src.width * 2 + pad
        val luma = java.nio.ByteBuffer.allocateDirect(stride * src.height)
        val uv = java.nio.ByteBuffer.allocateDirect(stride * src.height / 2)
        for (i in 0 until src.height) {
            for (j in 0 until src.width * 2) {
                luma.put(i * stride + j, src.y.get(i * src.yStride + j))
            }
        }
        for (i in 0 until src.height / 2) {
            for (j in 0 until src.width * 2 step 4) {
                val d = i * stride + j
                val b = i * src.uvStride + j
                uv.putShort(d, src.u.getShort(b))
                uv.putShort(d + 2, src.v.getShort(b))
            }
        }
        val u = uv.duplicate().apply { limit(capacity() - 2) }.slice()
        val v = uv.duplicate().apply { position(2) }.slice()
        return FelNative.P010(luma, u, v, src.width, src.height, stride, stride)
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
        error("Missing VP9 P010 FEL image")
    }
}
