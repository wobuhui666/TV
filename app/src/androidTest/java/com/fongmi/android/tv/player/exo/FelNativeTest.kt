package com.fongmi.android.tv.player.exo

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer

@RunWith(AndroidJUnit4::class)
class FelNativeTest {
    private val native = FelNative(1920, 1080, true)

    @After
    fun release() {
        native.release()
    }

    @Test
    fun splitsOnlyTheSelectedRangeAndUnwrapsEachEnhancementNal() {
        val prefix = byteArrayOf(11, 22, 33)
        val input = direct(prefix + frame + byteArrayOf(44))
        val enhancement = native.split(input, prefix.size, frame.size, 100_000L)

        assertEquals(prefix.size, input.position())
        assertEquals(prefix.size + base.size, input.limit())
        assertArrayEquals(base, input.bytes())
        assertTrue(enhancement.isDirect)
        assertTrue(enhancement.isReadOnly)
        assertEquals(0, enhancement.position())
        assertArrayEquals(unwrapped, enhancement.bytes())
        input.clear()
        assertArrayEquals(prefix, ByteArray(prefix.size).also { input.get(it) })
        assertEquals(44, input.get(input.capacity() - 1).toInt())
    }

    @Test
    fun splitBdmvConcatenatedPicturesOnlyWithCombinedConfiguration() {
        val extra = "000000012601a180".hexToByteArray()
        val additionalSlice = "0000000126011180".hexToByteArray()
        val combined = FelNative(1920, 1080, true, combined = true)
        try {
            for (el in listOf(extra, unwrapped)) {
                val bl = base + additionalSlice
                val packet = bl + el + fel
                assertRejected("Second raw picture in a single-track sample", packet)
                val data = direct(packet)
                val layer = combined.split(data, 0, packet.size, 1L)
                assertArrayEquals(bl, data.bytes())
                assertArrayEquals(el, layer.bytes())
                combined.flush()

                val plain = direct(packet)
                FelNative.retainBase(plain, keepRpu = false)
                assertArrayEquals(bl, plain.bytes())
                val convertible = direct(packet)
                FelNative.retainBase(convertible, keepRpu = true)
                assertArrayEquals(bl + fel, convertible.bytes())
            }
            val bad = direct(base + extra + extra + fel)
            assertThrows(IllegalStateException::class.java) {
                combined.split(bad, 0, bad.remaining(), 2L)
            }
        } finally {
            combined.release()
        }
    }

    @Test
    fun rejectsReadOnlyInputAndRangesOutsideTheLimit() {
        val input = sample()
        assertThrows(IllegalStateException::class.java) {
            native.split(input.asReadOnlyBuffer(), 0, frame.size, 0L)
        }
        input.limit(frame.size - 1)
        assertThrows(IllegalStateException::class.java) {
            native.split(input, 0, frame.size, 0L)
        }
        input.clear()
        assertArrayEquals(frame, input.bytes())
    }

    @Test
    fun rejectsIncompleteLayersMelAndCorruptRpuWithoutOverwritingInput() {
        assertRejected("Missing BL", wrapped + fel)
        assertRejected("Missing EL", base + fel)
        assertRejected("Missing EL parameter sets", base + wrappedIdr + fel)
        assertRejected("Two EL pictures", base + wrapped + wrappedIdr + fel)
        assertRejected("Missing RPU", base + wrapped)
        assertRejected("Duplicate RPU", frame + fel)
        assertRejected("MEL", base + wrapped + mel)
        assertRejected("Truncated RPU", frame.copyOf(frame.size - 1))
        val badCrc = frame.copyOf()
        val index = badCrc.lastIndex - 1
        badCrc[index] = (badCrc[index].toInt() xor 1).toByte()
        assertRejected("RPU CRC mismatch", badCrc)
    }

    @Test
    fun discardFreesTheTimestampAndFlushClearsInheritedMapping() {
        val inherited = base + wrapped + previousMapping
        split(frame)
        assertRejected("Duplicate timestamp", frame)
        native.discard(0L)
        split(inherited)
        native.discard(0L)
        split(frame + "00000300000300".hexToByteArray())
        native.flush()
        assertRejected("Stale RPU mapping after seek", inherited)
        assertRejected("Non-random access EL after seek", base + "0000017e01020180".hexToByteArray() + fel)
        // Flush keeps the codec parameter sets, so a fresh IDR and full RPU suffice.
        split(base + wrappedIdr + fel, "000000012601a180".hexToByteArray())
    }

    private fun split(packet: ByteArray, expected: ByteArray = unwrapped) {
        val input = direct(packet)
        assertArrayEquals(expected, native.split(input, 0, packet.size, 0L).bytes())
        assertArrayEquals(base, input.bytes())
    }

    private fun assertRejected(reason: String, packet: ByteArray) {
        val input = direct(packet)
        assertThrows(reason, IllegalStateException::class.java) {
            native.split(input, 0, packet.size, 0L)
        }
        assertArrayEquals(reason, packet, input.bytes())
    }

    private fun ByteBuffer.bytes() = ByteArray(remaining()).also { duplicate().get(it) }

    companion object {
        // Synthetic Annex B access unit. VPS/SPS/PPS and IDR payloads are placeholders for splitting.
        private val base = "0000000126019b80".hexToByteArray()
        private val wrappedIdr = "0000017e012601a180".hexToByteArray()
        private val wrapped = "0000017e014001800000017e014201800000017e01440180".hexToByteArray() + wrappedIdr
        private val unwrapped = "000000014001800000000142018000000001440180000000012601a180".hexToByteArray()

        // Based on FongMi/FFmpeg@1527cdfe libavcodec/tests/dovi_rpu.c generate_rpu(7, 0).
        // 10-bit BL/EL, 12-bit VDR, identity curves, linear NLQ [0, 1023], CRC-32/MPEG-2.
        private const val RPU_START = "0000017c011908090840613650af003ff801ffc00ffc001fffa000001000000d000003008000006800"

        // BT.2020 matrices and offsets from libavutil/dovi_meta.c, no DM extension blocks.
        private const val COLOR = "00392b300001af512b37cfe758e12b32265000000800000300400000030040000003" +
            "00e1b112180c3052f1847028a000000d31f2d4ccd1efd8072000a8e5a38103ee700aa0"

        // All components use max=1. FEL offset=512, slope=1/1024, threshold=1/2048. MEL uses zeros.
        private val fel = (RPU_START +
            "00040000030200400000200800200400200400000302008002004002004000002008002004" +
            COLOR + "de853be780").hexToByteArray()
        private val mel = (RPU_START +
            "00040000030000400000200000200000030004000003020000030200000300004000002000002000" +
            COLOR + "7cae34c280").hexToByteArray()
        private val previousMapping = "0000017c01190809084061365098c9b5c3e680".hexToByteArray()
        private val frame = base + wrapped + fel

        @JvmStatic
        fun sample(): ByteBuffer = direct(frame)

        private fun direct(packet: ByteArray) = ByteBuffer.allocateDirect(packet.size).apply {
            put(packet)
            flip()
        }
    }
}
