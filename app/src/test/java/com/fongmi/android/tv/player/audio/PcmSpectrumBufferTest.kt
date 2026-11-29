package com.fongmi.android.tv.player.audio

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PcmSpectrumBufferTest {
    @Test fun shouldDecodeAllOutputPcmFormatsWithoutTouchingTheBuffer() {
        val representations = mapOf(
            PcmSpectrumBuffer.Encoding.U8 to byteArrayOf(0, 128.toByte(), 192.toByte()),
            PcmSpectrumBuffer.Encoding.S16 to byteArrayOf(0, 128.toByte(), 0, 0, 0, 64),
            PcmSpectrumBuffer.Encoding.S24 to byteArrayOf(0, 0, 128.toByte(), 0, 0, 0, 0, 0, 64),
            PcmSpectrumBuffer.Encoding.S32 to byteArrayOf(0, 0, 0, 128.toByte(), 0, 0, 0, 0, 0, 0, 0, 64),
            PcmSpectrumBuffer.Encoding.FLOAT to ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
                .putFloat(-1f).putFloat(0f).putFloat(0.5f).array())
        for ((encoding, bytes) in representations) {
            val buffer = ByteBuffer.allocateDirect(bytes.size + 6).putInt(37).put(bytes)
            buffer.flip()
            buffer.position(4)
            buffer.mark()
            val history = PcmSpectrumBuffer(1, encoding, 2048)
            val observed = buffer.asReadOnlyBuffer()
            observed.mark()
            history.offer(observed, 4, bytes.size, 0)
            assertEquals(4, observed.position())
            assertEquals(bytes.size + 4, observed.limit())
            assertEquals(ByteOrder.BIG_ENDIAN, observed.order())
            observed.reset()
            buffer.reset()
            val actualBytes = ByteArray(bytes.size)
            buffer.get(actualBytes)
            assertArrayEquals(bytes, actualBytes)
            val window = FloatArray(3)
            assertTrue(history.copyWindow(3, window))
            assertArrayEquals("$encoding", floatArrayOf(-1f, 0f, 0.5f), window, 0f)
        }
    }

    @Test fun shouldMixChannelsAndIgnoreNonFiniteFloatSamples() {
        val buffer = ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN)
        floatArrayOf(1f, -1f, 0.2f, 0.6f, Float.NaN, 1f, Float.POSITIVE_INFINITY, -1f).forEach { buffer.putFloat(it) }
        buffer.flip()
        val history = PcmSpectrumBuffer(2, PcmSpectrumBuffer.Encoding.FLOAT, 2048)
        history.offer(buffer, 0, 32, 0)
        val values = FloatArray(4)
        assertTrue(history.copyWindow(4, values))
        assertArrayEquals(floatArrayOf(0f, 0.4f, 0.5f, -0.5f), values, 1e-6f)
    }

    @Test fun shouldUseThePlaybackHeadInsteadOfFutureBufferedAudio() {
        val history = PcmSpectrumBuffer(1, PcmSpectrumBuffer.Encoding.FLOAT, 12000)
        val buffer = ByteBuffer.allocate(8000 * 4).order(ByteOrder.LITTLE_ENDIAN)
        repeat(8000) { buffer.putFloat(if (it < 4000) 0.25f else 0.75f) }
        buffer.flip()
        history.offer(buffer, 0, buffer.remaining(), 0)
        val window = FloatArray(2048)
        assertTrue(history.copyWindow(3500, window))
        assertTrue(window.all { it == 0.25f })
        assertTrue(history.copyWindow(7500, window))
        assertTrue(window.all { it == 0.75f })
        assertFalse(history.copyWindow(8001, window))
    }

    @Test fun shouldBoundHistoryAndResetAcrossDroppedWrites() {
        val history = PcmSpectrumBuffer(1, PcmSpectrumBuffer.Encoding.S16, 2048)
        val buffer = ByteBuffer.allocate(8192).order(ByteOrder.LITTLE_ENDIAN)
        repeat(4096) { buffer.putShort(it.toShort()) }
        buffer.flip()
        history.offer(buffer, 0, buffer.remaining(), 0)
        val window = FloatArray(2048)
        assertFalse(history.copyWindow(2048, window))
        assertTrue(history.copyWindow(4096, window))
        assertEquals(2048 / 32768f, window.first(), 0f)
        assertEquals(4095 / 32768f, window.last(), 0f)
        history.offer(buffer, 0, 4, 5000)
        assertFalse(history.copyWindow(4096, window))
        assertTrue(history.copyWindow(5002, window))
        assertTrue(window.dropLast(1).all { it == 0f })
        assertEquals(1 / 32768f, window.last(), 0f)
    }

    @Test fun shouldIgnoreInvalidSlicesWithoutDisturbingAvailableSamples() {
        val history = PcmSpectrumBuffer(2, PcmSpectrumBuffer.Encoding.S16, 2048)
        val buffer = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(0)
        buffer.flip()
        history.offer(buffer, 0, 8, 0)
        history.offer(buffer, 1, 8, 2)
        history.offer(buffer, 0, 3, 2)
        history.offer(buffer, -1, 4, 2)
        history.offer(buffer, 0, 4, -1)
        assertTrue(history.copyWindow(2, FloatArray(2048)))
        assertFalse(history.copyWindow(3, FloatArray(2048)))
    }
}
