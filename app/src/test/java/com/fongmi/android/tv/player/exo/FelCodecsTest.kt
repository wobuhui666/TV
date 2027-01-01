package com.fongmi.android.tv.player.exo

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class FelCodecsTest {
    private val base = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H265)
        .setWidth(3840).setHeight(2160).setFrameRate(23.976f).build()
    private val prefix = byteArrayOf(0, 0, 0, 1)
    private val shortPrefix = byteArrayOf(0, 0, 1)
    private val vps = "40010c01ffff0220000003009000000300000300782c09".hexToByteArray()
    // Synthetic Main 10 SPS, 1920x1088 with four 4:2:0 chroma rows cropped at the bottom.
    private val profile = "420101022000000300900000030000030078".hexToByteArray()
    private val sps = profile + "a003c0801107cad9457924dac8".hexToByteArray()
    private val pps = "4401c073c189".hexToByteArray()
    private val slice = "2601ac".hexToByteArray()
    private val csd = prefix + vps + prefix + sps + prefix + pps

    private fun transportStream(bytes: ByteArray) = base.buildUpon().setContainerMimeType(MimeTypes.VIDEO_MP2T)
        .setInitializationData(listOf(bytes)).build()

    @Test fun splitBdmvBaseThenEnhancementWithEitherAnnexBPrefix() {
        val baseSps = profile + "a001e020021c4d9457924dac80".hexToByteArray()
        for (first in listOf(shortPrefix, prefix)) {
            for (second in listOf(shortPrefix, prefix)) {
                val bl = first + vps + first + baseSps + first + pps
                val el = second + vps + second + sps + second + pps
                val format = transportStream(bl + el)
                val (baseCsd, enhancementCsd) = requireNotNull(FelCodecs.splitCombinedCsd(format))
                assertEquals(ByteBuffer.wrap(bl), baseCsd)
                assertEquals(ByteBuffer.wrap(el), enhancementCsd)
                assertTrue(baseCsd.isReadOnly && enhancementCsd.isReadOnly)
                assertEquals(3840, FelCodecs.layerFormat(format, baseCsd, false).width)
                assertEquals(1920, FelCodecs.layerFormat(format, enhancementCsd, true).width)
                assertEquals(0, baseCsd.position())
                assertEquals(0, enhancementCsd.position())
                assertArrayEquals(bl + el, format.initializationData.single())
            }
        }
    }

    @Test fun onlySplitExactlyTwoCompleteOrderedTransportStreamParameterSets() {
        val pair = csd + csd
        assertNull(FelCodecs.splitCombinedCsd(base))
        assertNull(FelCodecs.splitCombinedCsd(transportStream(pair).buildUpon()
            .setContainerMimeType(MimeTypes.VIDEO_MP4).build()))
        assertNull(FelCodecs.splitCombinedCsd(transportStream(csd).buildUpon()
            .setInitializationData(listOf(csd, csd)).build()))
        for (bytes in listOf(
            byteArrayOf(), byteArrayOf(0), prefix, csd, pair + csd,
            byteArrayOf(5) + pair, pair + shortPrefix, csd + prefix + slice + csd,
            csd + prefix + sps + prefix + vps + prefix + pps,
            csd + prefix + vps + prefix + sps + prefix + pps.copyOf(2),
            csd + prefix + vps + prefix + sps + prefix + byteArrayOf(0x44, 0, 1),
            pair + ByteArray(64 * 1024) { 1 },
        )) assertNull(FelCodecs.splitCombinedCsd(transportStream(bytes)))
    }

    @Test fun requireClearInputWithKnownSizeAndInitializationData() {
        val track = base.buildUpon().setInitializationData(listOf(csd)).build()
        assertTrue(FelCodecs.acceptsInput(track))
        assertTrue(FelCodecs.acceptsInput(track.buildUpon().setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
            .setFrameRate(Format.NO_VALUE.toFloat()).build()))
        for (format in listOf(
            base,
            track.copyWithCryptoType(C.CRYPTO_TYPE_FRAMEWORK),
            track.buildUpon().setSampleMimeType(MimeTypes.VIDEO_AV1).build(),
            track.buildUpon().setWidth(Format.NO_VALUE).build(),
            track.buildUpon().setHeight(1079).build(),
            track.buildUpon().setFrameRate(Float.POSITIVE_INFINITY).build(),
        )) assertFalse(FelCodecs.acceptsInput(format))
    }

    @Test fun preserveReadOnlyAccessUnitAndCacheOnlyParameterSets() {
        val packet = shortPrefix + byteArrayOf(0x46, 1, 0x10) + prefix + vps + shortPrefix + sps +
            prefix + pps + shortPrefix + byteArrayOf(0x4e, 1, 2) + prefix + slice
        val buffer = ByteBuffer.allocateDirect(packet.size + 2)
        buffer.put(0x55).put(packet).put(0x55)
        val first = buffer.asReadOnlyBuffer()
        first.position(1)
        first.limit(1 + packet.size)
        val cached = FelCodecs.enhancementCsd(first)
        assertEquals(1, first.position())
        assertEquals(packet.size + 1, first.limit())
        assertTrue(cached.isReadOnly)
        assertEquals(0, cached.position())
        buffer.clear()
        buffer.put(ByteArray(buffer.capacity()))
        assertEquals(ByteBuffer.wrap(csd), cached)
        val format = FelCodecs.layerFormat(base, cached, true)
        assertArrayEquals(csd, format.initializationData.single())
        assertEquals(0, cached.position())
        assertEquals(1920, format.width)
        assertEquals(1080, format.height)
        assertEquals(1088, format.requiredDecodeHeight)
        assertEquals(base.frameRate, format.frameRate, 0f)
    }

    @Test fun acceptMatchingOrHalfSizeEnhancementAndRequireMatchingBase() {
        val full = base.buildUpon().setWidth(1920).setHeight(1080).build()
        for (enhancement in listOf(true, false)) {
            assertEquals(1920, FelCodecs.layerFormat(full, ByteBuffer.wrap(csd), enhancement).width)
        }
        assertThrows(IllegalArgumentException::class.java) {
            FelCodecs.layerFormat(base, ByteBuffer.wrap(csd), false)
        }
        val mismatch = base.buildUpon().setHeight(1080).build()
        assertThrows(IllegalArgumentException::class.java) {
            FelCodecs.layerFormat(mismatch, ByteBuffer.wrap(csd), true)
        }
    }

    @Test fun rejectEightBitLumaOrChromaEvenWhenProfileIsMain10() {
        for (fields in listOf("a003c0801107cb6515e4936b20", "a003c0801107cae515e4936b20")) {
            val malformed = prefix + vps + prefix + profile + fields.hexToByteArray() + prefix + pps
            assertThrows(IllegalArgumentException::class.java) {
                FelCodecs.layerFormat(base, ByteBuffer.wrap(malformed), true)
            }
        }
    }

    @Test fun rejectIncompleteConflictingAndLateParameterSets() {
        for (bytes in listOf(
            prefix + sps + prefix + pps,
            prefix + vps + prefix + pps,
            prefix + vps + prefix + sps,
            prefix + vps + prefix + sps + prefix + pps.copyOf(2),
            prefix + slice + csd,
            csd + prefix + pps + byteArrayOf(1),
            csd + ByteArray(64 * 1024),
        )) {
            assertThrows(IllegalArgumentException::class.java) {
                FelCodecs.enhancementCsd(ByteBuffer.wrap(bytes))
            }
        }
    }
}
