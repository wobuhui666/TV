package com.fongmi.android.tv.player.exo

import android.graphics.ImageFormat
import android.graphics.PixelFormat
import android.media.ImageReader
import android.media.MediaCodec
import android.media.MediaCodecInfo.CodecCapabilities.COLOR_FormatYUVP010
import android.media.MediaCodecInfo.CodecProfileLevel.VP9Profile2
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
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

    // Use the AOSP VP9 decoder only to produce real MediaCodec P010 images. Its
    // HEVC counterpart on the API 34 emulator does not expose 10-bit output.
    @Test
    @SdkSuppress(minSdkVersion = 33)
    fun acceptsCodecOwnedP010Images() {
        val name = "c2.android.vp9.decoder"
        val info = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull { it.name == name }
        val caps = info?.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_VP9)
        assumeTrue(caps != null && caps.maxSupportedInstances >= 2 && COLOR_FormatYUVP010 in caps.colorFormats &&
            caps.profileLevels.any { it.profile == VP9Profile2 })

        // Lossless libvpx-vp9 Profile 2 keyframes. Uniform Y=401 (128x128),
        // Y=385/512/639 (64x64), with neutral U and V at 512 on all four.
        val base = "924983420003f803fb001c120e0c00000010000078b9fffffeaa25800562733ee67400".hexToByteArray()
        val extra = listOf(
            "924983420001f801fb001c120e0c00000010000078b9fffffeba914001589ccf60",
            "924983420001f801fb001c120e0c0000001000004100",
            "924983420001f801fb001c120e0c00000010000078b9fffffeba830001589ccf60"
        )
        val native = FelNative(128, 128, false)
        val output = ImageReader.newInstance(128, 128, PixelFormat.RGBA_8888, 3)
        try {
            native.setSurface(output.surface)
            withDecoder(name, 128) { bl ->
                withDecoder(name, 64) { el ->
                    val queue = FelFrameQueue()
                    val sums = extra.mapIndexed { i, frame ->
                        val pts = 100_000L + i * 40_000L
                        val packet = FelNativeTest.sample()
                        native.split(packet, 0, packet.remaining(), pts)
                        queue.queued(pts, false)
                        queue.baseOutput(decode(bl, base, pts), false)
                        queue.enhancementOutput(decode(el, frame.hexToByteArray(), pts), false)
                        val pair = checkNotNull(queue.acquire())
                        try {
                            checkNotNull(bl.getOutputImage(pair.base.index)).use { first ->
                                checkNotNull(el.getOutputImage(pair.enhancement.index)).use { second ->
                                    assertEquals(ImageFormat.YCBCR_P010, first.format)
                                    assertEquals(ImageFormat.YCBCR_P010, second.format)
                                    native.draw(first, second, pair.base.ptsUs, 0L)
                                }
                            }
                        } finally {
                            queue.release(pair.base.index)
                            el.releaseOutputBuffer(pair.enhancement.index, false)
                            bl.releaseOutputBuffer(pair.base.index, false)
                        }
                        readCenter(output)
                    }
                    val result = "MediaCodec P010 FEL center RGB sums: $sums"
                    android.util.Log.i("FelGpu", result)
                    assertTrue(result, sums[0] + 12 < sums[1] && sums[1] + 12 < sums[2])
                }
            }
        } finally {
            native.release()
            output.close()
        }
    }

    private fun withDecoder(name: String, size: Int, block: (MediaCodec) -> Unit) {
        val codec = MediaCodec.createByCodecName(name)
        try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_VP9, size, size).apply {
                setInteger(MediaFormat.KEY_PROFILE, VP9Profile2)
                setInteger(MediaFormat.KEY_COLOR_FORMAT, COLOR_FormatYUVP010)
            }
            codec.configure(format, null, null, 0)
            codec.start()
            block(codec)
        } finally {
            codec.release()
        }
    }

    private fun decode(codec: MediaCodec, data: ByteArray, pts: Long): FelFrameQueue.Buffer {
        val input = codec.dequeueInputBuffer(5_000_000L)
        check(input >= 0) { "Timed out waiting for VP9 input" }
        checkNotNull(codec.getInputBuffer(input)).put(data)
        codec.queueInputBuffer(input, 0, data.size, pts, 0)
        val info = MediaCodec.BufferInfo()
        val deadline = SystemClock.elapsedRealtime() + 5_000
        while (SystemClock.elapsedRealtime() < deadline) {
            val index = codec.dequeueOutputBuffer(info, 100_000L)
            if (index < 0) continue
            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                return FelFrameQueue.Buffer(index, info.presentationTimeUs, info.size, info.flags)
            }
            codec.releaseOutputBuffer(index, false)
        }
        error("Timed out waiting for VP9 P010 output")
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
