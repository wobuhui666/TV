package com.fongmi.android.tv.player.exo;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.util.Base64;

import androidx.media3.common.util.ParsableBitArray;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.container.NalUnitUtil;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.fongmi.android.tv.player.mpv.DolbyRuntimeProbe;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.nio.ByteBuffer;

@UnstableApi
@RunWith(AndroidJUnit4.class)
public final class DolbyVisionNativeTest {
    // Synthetic Annex B VCL, P7 RPU and EL using generate_rpu(7, 0) and check_hdr10plus
    // from FongMi/FFmpeg@1527cdfef55a59559a4028c660e0843e4495a235/libavcodec/tests/dovi_rpu.c.
    // L1 min/avg/max PQ = 300/1700/3000. L6 MaxCLL caps the output at 400 nits.
    private static final byte[] PROFILE_7 = Base64.decode(
            "AAAAASYBm4AAAAABfAEZCAkIQGE2UK8AP/gB/8AP/AAAB6AAABAAAA0AAAMAgAAAaAAABAAAAwAA"
                    + "QAAAIAAAIAAAAwAEAAADAgAAAwIAAAMAAEAAACAAACAAADkrOAABzLErODbQiPkrOh7gAAAgAAAD"
                    + "AQAAAwABAAADAAC2qS8wGihQQX8AMMgAABU56szM0e/YByAAqOWjgQPucAqYMAiWXcNSAJBgPoAA"
                    + "ABkADIDUUOEbgAAAAAF+AYA=", Base64.DEFAULT);

    @Test
    public void convertsProfile7ToHdr10PlusAndLoadsMpv() throws Exception {
        long context = DolbyVisionBitstream.INSTANCE.open(7, new byte[0], 1920, 1080);
        assertNotEquals("Cannot open the packaged dovi_rpu filter", 0L, context);
        try {
            byte[] converted = convert(context, PROFILE_7, 100_000L);
            DolbyVisionBitstream.flush(context);
            assertArrayEquals(converted, convert(context, PROFILE_7, 0L));
            assertArrayEquals("Authored HDR10+ should survive unchanged", converted,
                    convert(context, converted, 40_000L));
            assertHdr10Plus(converted);
        } finally {
            DolbyVisionBitstream.release(context);
        }
        DolbyRuntimeProbe.verify();
    }

    private static byte[] convert(long context, byte[] sample, long ptsUs) {
        ByteBuffer buffer = ByteBuffer.allocateDirect(sample.length);
        buffer.put(sample);
        int size = DolbyVisionBitstream.convert(context, buffer, sample.length, ptsUs);
        assertTrue("Unexpected filtered packet size " + size, size > 0 && size <= buffer.capacity());
        byte[] output = new byte[size];
        buffer.rewind();
        buffer.get(output);
        return output;
    }

    private static void assertHdr10Plus(byte[] packet) {
        int length = NalUnitUtil.unescapeStream(packet, packet.length);
        ParsableBitArray bits = new ParsableBitArray(packet, length);
        assertEquals(1, bits.readBits(32));
        assertEquals("HEVC prefix SEI", 0x4e01, bits.readBits(16));
        assertEquals("ITU-T T.35 user data", 4, bits.readBits(8));
        int payloadSize = bits.readBits(8);
        int payloadEnd = bits.getPosition() + payloadSize * 8;
        assertEquals("US / Samsung", 0xb5003c, bits.readBits(24));
        assertEquals("HDR10+ application", 0x000104, bits.readBits(24));
        assertEquals("Application version", 1, bits.readBits(8));
        assertEquals("Window count", 1, bits.readBits(2));
        assertEquals("Profile A target luminance and peak flag", 0, bits.readBits(28));
        for (int i = 0; i < 3; i++) assertEquals("MaxSCL", 4000, bits.readBits(17));
        bits.skipBits(17); // Average MaxRGB
        assertEquals("Distribution count", 9, bits.readBits(4));
        bits.setPosition(payloadEnd);
        assertEquals(0x80, bits.readBits(8));
        assertEquals(1, bits.readBits(24));
        assertEquals("Original VCL", 0x26019b80, bits.readBits(32));
        assertEquals("Unexpected trailing RPU or EL", 0, bits.bitsLeft());
    }
}
