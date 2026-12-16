package com.fongmi.android.tv.player.exo

import android.net.TestUri
import androidx.media3.common.C
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException

class CmgSessionTest {
    private val page = "https://www.yangshipin.cn/tv/home"
    private val noCancel = CmgSession.Cancellation {}

    @Test fun shouldUseWebsiteLocationForOpaqueProxyAndTaggedHttp() {
        for (uri in listOf("proxy://do=py&pid=600002264&cmg=1&quality=high",
            "https://example.invalid/live.m3u8?pid=600002264&cmg=1",
            "https://example.invalid/live.m3u8?%70id=600002264&%63mg=1")) {
            assertEquals("$page?pid=600002264", CmgSession.locationFor(TestUri.of(uri)))
        }
    }

    @Test fun shouldRestrictImplicitDetectionToYspHls() {
        assertEquals(page, CmgSession.locationFor(TestUri.of("https://live.ysp.cctv.cn/a.M3U8")))
        assertEquals(page, CmgSession.locationFor(TestUri.of("https://ysp.cctv.cn/a.m3u8")))
        for (uri in listOf("https://ysp.cctv.cn.evil.invalid/a.m3u8", "https://notysp.cctv.cn/a.m3u8",
            "https://ysp.cctv.cn/a.ts", "file:///a.m3u8?cmg=1", "data:cmg=1", "proxy://do=py&cmg=0")) {
            assertNull(uri, CmgSession.locationFor(TestUri.of(uri)))
        }
    }

    @Test fun shouldRejectMalformedQueryAndNeverIncludeOtherSourceParameters() {
        assertNull(CmgSession.parameters("cmg=1&pid=%ZZ"))
        assertEquals(page, CmgSession.locationFor(TestUri.of("proxy://cmg=1&pid=1%26token%3Dprivate")))
        assertEquals(page, CmgSession.locationFor(TestUri.of("proxy://cmg=1&pid=")))
        assertEquals("$page?pid=12", CmgSession.locationFor(TestUri.of("proxy://cmg=1&pid=12&pid=34")))
    }

    @Test fun shouldLeaveClearTransportByteIdenticalWithoutLoadingNativeCode() {
        val runtime = FakeRuntime().apply { available = false }
        val clear = transport(sps(0) + slice(42))
        assertSame(clear, session(runtime).transform(clear, emptyMap(), noCancel))
        assertEquals(0, runtime.starts)
    }

    @Test fun shouldLeaveClearHevcTransportByteIdentical() {
        val runtime = FakeRuntime().apply { available = false }
        val hevc = byteArrayOf(0, 0, 1, 0x40, 1, 12, 13, 0, 0, 1, 0x42, 1, 2, 3,
            0, 0, 1, 0x44, 1, 5, 6, 0, 0, 1, 0x26, 1, 7, 8)
        val input = transport(hevc)
        assertSame(input, session(runtime).transform(input, emptyMap(), noCancel))
        assertEquals(0, runtime.starts)
    }

    @Test fun shouldAllowCmgSegmentsBeyondLegacyH5eLimit() {
        val input = ByteArray(H5eDataSource.MAX_SEGMENT_BYTES + 188)
        val source = H5eDataSource(ByteArrayDataSource(input), session(FakeRuntime()))
        try {
            assertEquals(input.size.toLong(), source.open(DataSpec(TestUri.of("https://example.invalid/uhd.ts"))))
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val count = source.read(buffer, 0, buffer.size)
                if (count == C.RESULT_END_OF_INPUT) break
                total += count
            }
            assertEquals(input.size, total)
        } finally { source.close() }
    }

    @Test fun shouldRejectDeclaredCmgSegmentsBeyondCmgLimit() {
        val bytes = ByteArrayDataSource(byteArrayOf(1))
        val upstream = object : DataSource by bytes {
            override fun open(dataSpec: DataSpec): Long {
                bytes.open(dataSpec)
                return CmgSession.MAX_SEGMENT_BYTES.toLong() + 1
            }
        }
        val source = H5eDataSource(upstream, session(FakeRuntime()))
        try {
            expectIo { source.open(DataSpec(TestUri.of("https://example.invalid/oversized.ts"))) }
        } finally { source.close() }
    }

    @Test fun shouldDecodeMarkedVideoPreservingInputAudioAndTransportHeaders() {
        val runtime = FakeRuntime()
        val input = transport(sps(1) + slice(42)) + transport(slice(77), 257, 0xc0)
        val snapshot = input.clone()
        val output = session(runtime).transform(input, emptyMap(), noCancel)
        assertArrayEquals(transport(sps(0) + slice(99)) + transport(slice(77), 257, 0xc0), output)
        assertArrayEquals(snapshot, input)
        assertEquals(1, runtime.videos)
        assertEquals(1, runtime.starts)
        assertEquals(page, runtime.location)
    }

    @Test fun shouldKeepEncryptionStateSeparateForEveryVideoPid() {
        val runtime = FakeRuntime()
        val input = transport(sps(1) + slice(42)) + transport(sps(0) + slice(77), 258)
        assertArrayEquals(transport(sps(0) + slice(99)) + transport(sps(0) + slice(77), 258),
            session(runtime).transform(input, emptyMap(), noCancel))
        assertEquals(1, runtime.videos)
    }

    @Test fun shouldRepackShorterNativeVideoOutput() {
        val runtime = FakeRuntime().apply { videoLength = 2 }
        val input = transport(sps(1) + slice(42))
        val output = session(runtime).transform(input, emptyMap(), noCancel)
        assertArrayEquals(transport(sps(0) + byteArrayOf(0, 0, 1, 0x65, 99)), output)
        assertEquals(input.size, output.size)
    }

    @Test fun shouldRestoreSpsAfterAnotherItemsPreloadTakesNativeOwnership() {
        val runtime = FakeRuntime()
        val first = session(runtime)
        val second = CmgSession("$page?pid=2", runtime) { 1_000_000L }
        first.transform(transport(sps(1) + slice(42)), emptyMap(), noCancel)
        second.transform(transport(sps(2) + slice(42)), emptyMap(), noCancel)
        assertArrayEquals(transport(slice(99)), first.transform(transport(slice(42)), emptyMap(), noCancel))
        assertEquals(3, runtime.starts)
        assertEquals(3, runtime.states)
        assertEquals(3, runtime.videos)
        assertEquals(page, runtime.location)
    }

    @Test fun shouldStopDecryptingAfterClearSps() {
        val runtime = FakeRuntime()
        val session = session(runtime)
        session.transform(transport(sps(1) + slice(42)), emptyMap(), noCancel)
        val clear = transport(sps(0) + slice(77))
        assertSame(clear, session.transform(clear, emptyMap(), noCancel))
        assertEquals(1, runtime.videos)
    }

    @Test fun shouldRejectNativeFailuresAndInvalidOutputLengths() {
        for (runtime in listOf(FakeRuntime().apply { available = false },
            FakeRuntime().apply { startOk = false }, FakeRuntime().apply { updateOk = false },
            FakeRuntime().apply { stateOk = false }, FakeRuntime().apply { videoLength = -1 },
            FakeRuntime().apply { videoLength = 0 }, FakeRuntime().apply { videoLength = 1000 })) {
            expectIo { session(runtime).transform(transport(sps(1) + slice(42)), emptyMap(), noCancel) }
        }
    }

    @Test fun shouldRestoreRuntimeBeforeRetryingRejectedVideo() {
        val runtime = FakeRuntime().apply { videoLength = -1 }
        val session = session(runtime)
        expectIo { session.transform(transport(sps(1) + slice(42)), emptyMap(), noCancel) }
        runtime.videoLength = null
        assertArrayEquals(transport(sps(0) + slice(99)),
            session.transform(transport(sps(1) + slice(42)), emptyMap(), noCancel))
        assertEquals(2, runtime.starts)
    }

    @Test fun shouldApplyTransformedRangesAndKeepManifestStreaming() {
        val runtime = FakeRuntime()
        val session = session(runtime)
        assertFalse(session.handles(TestUri.of("https://example.invalid/live.m3u8")))
        assertTrue(session.handles(TestUri.of("https://example.invalid/segment.TS?token=x")))
        val input = transport(sps(1) + slice(42))
        val clear = transport(sps(0) + slice(99))
        val source = H5eDataSource(ByteArrayDataSource(input), session)
        try {
            assertEquals(100L, source.open(DataSpec.Builder().setUri(TestUri.of("https://example.invalid/a.ts"))
                .setPosition(17).setLength(100).build()))
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(23)
            while (true) {
                val count = source.read(buffer, 0, buffer.size)
                if (count == C.RESULT_END_OF_INPUT) break
                output.write(buffer, 0, count)
            }
            assertArrayEquals(clear.copyOfRange(17, 117), output.toByteArray())
        } finally { source.close() }
    }

    @Test fun shouldCancelBetweenNalsWithoutChangingOriginalBytes() {
        val input = transport(sps(1) + slice(42))
        val snapshot = input.clone()
        var calls = 0
        expectIo { session(FakeRuntime()).transform(input, emptyMap()) {
            if (++calls == 3) throw InterruptedIOException("Canceled")
        } }
        assertEquals(3, calls)
        assertArrayEquals(snapshot, input)
    }

    @Test fun shouldBoundHttpClockCorrection() {
        val runtime = FakeRuntime()
        val session = CmgSession(page, runtime) { 0L }
        session.transform(transport(sps(1)), mapOf("date" to listOf("Thu, 01 Jan 1970 00:00:02 GMT")), noCancel)
        assertEquals(2000L, runtime.clock)
        session.transform(transport(slice(42)), mapOf("Date" to listOf("Fri, 02 Jan 1970 00:00:03 GMT")), noCancel)
        assertEquals(2000L, runtime.clock)
    }

    @Test fun shouldStreamPureHevcPatPmtCmgSegmentWithoutFullBuffering() {
        val runtime = FakeRuntime().apply { available = false }
        val payload = ByteArray(350 * 188) { index -> if (index % 188 == 0) 0x47 else (index and 0xff).toByte() }
        val input = patPacket(0x1000) + pmtPacket(0x1000, listOf(0x24 to 0x0100, 0x0f to 0x0101, 0x06 to 0x0102)) + payload
        assertTrue(H5eTransform.isPureHevcPrefix(input, 2 * 188))
        assertSame(input, session(runtime).transform(input, emptyMap(), noCancel))
        var readsDuringOpen = 0
        var totalRead = 0
        val delegate = ByteArrayDataSource(input)
        val upstream = object : DataSource by delegate {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                val count = delegate.read(buffer, offset, length)
                if (count > 0) totalRead += count
                return count
            }
        }
        val source = H5eDataSource(upstream, session(runtime))
        try {
            assertEquals(input.size.toLong(), source.open(DataSpec(TestUri.of("https://example.invalid/cctv4k-hevc.ts"))))
            readsDuringOpen = totalRead
            assertTrue("Expected prefix-only probe during open, read=$readsDuringOpen", readsDuringOpen <= 16 * 188)
            val output = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            while (true) {
                val n = source.read(buf, 0, buf.size)
                if (n == C.RESULT_END_OF_INPUT) break
                output.write(buf, 0, n)
            }
            assertArrayEquals(input, output.toByteArray())
            assertEquals(0, runtime.starts)
        } finally { source.close() }
    }

    @Test fun shouldNotBypassCmgWhenPmtContainsAvcStream() {
        val runtime = FakeRuntime()
        val input = patPacket(0x1000) + pmtPacket(0x1000, listOf(0x1b to 256, 0x0f to 257)) + transport(sps(1) + slice(42))
        assertFalse(H5eTransform.isPureHevcPrefix(input, 2 * 188))
        val output = session(runtime).transform(input, emptyMap(), noCancel)
        assertArrayEquals(patPacket(0x1000) + pmtPacket(0x1000, listOf(0x1b to 256, 0x0f to 257)) + transport(sps(0) + slice(99)), output)
        assertEquals(1, runtime.videos)
    }

    private fun patPacket(pmtPid: Int): ByteArray {
        val packet = ByteArray(188) { 0xff.toByte() }
        packet[0] = 0x47; packet[1] = 0x40; packet[2] = 0x00; packet[3] = 0x10
        packet[4] = 0x00 // pointer
        packet[5] = 0x00 // table_id PAT
        packet[6] = 0xb0.toByte(); packet[7] = 13 // section_length = 5 + 4 + 4
        packet[8] = 0x00; packet[9] = 0x01; packet[10] = 0xc1.toByte(); packet[11] = 0; packet[12] = 0
        packet[13] = 0x00; packet[14] = 0x01 // program 1
        packet[15] = (0xe0 or ((pmtPid shr 8) and 0x1f)).toByte(); packet[16] = (pmtPid and 0xff).toByte()
        return packet
    }

    private fun pmtPacket(pmtPid: Int, streams: List<Pair<Int, Int>>): ByteArray {
        val packet = ByteArray(188) { 0xff.toByte() }
        packet[0] = 0x47; packet[1] = (0x40 or ((pmtPid shr 8) and 0x1f)).toByte(); packet[2] = (pmtPid and 0xff).toByte(); packet[3] = 0x10
        packet[4] = 0x00 // pointer
        packet[5] = 0x02 // table_id PMT
        val sectionLen = 9 + streams.size * 5 + 4
        packet[6] = (0xb0 or ((sectionLen shr 8) and 0x0f)).toByte(); packet[7] = (sectionLen and 0xff).toByte()
        packet[8] = 0x00; packet[9] = 0x01; packet[10] = 0xc1.toByte(); packet[11] = 0; packet[12] = 0
        packet[13] = 0xe1.toByte(); packet[14] = 0x00 // PCR PID
        packet[15] = 0xf0.toByte(); packet[16] = 0x00 // program_info_length = 0
        var offset = 17
        for ((type, pid) in streams) {
            packet[offset++] = type.toByte()
            packet[offset++] = (0xe0 or ((pid shr 8) and 0x1f)).toByte()
            packet[offset++] = (pid and 0xff).toByte()
            packet[offset++] = 0xf0.toByte()
            packet[offset++] = 0x00
        }
        return packet
    }

    private fun session(runtime: FakeRuntime) = CmgSession(page, runtime) { 1_000_000L }
    private fun expectIo(block: () -> Unit) {
        try { block(); fail("Expected IOException") } catch (_: IOException) { }
    }
    private fun sps(marker: Int) = byteArrayOf(0, 0, 0, 1, 0x67, 0x64, marker.toByte(), 0x28, 0x55)
    private fun slice(value: Int) = byteArrayOf(0, 0, 1, 0x65, value.toByte(), 0x55)

    private fun transport(payload: ByteArray, pid: Int = 256, streamId: Int = 0xe0): ByteArray {
        val pes = ByteArray(14) + payload
        pes[2] = 1; pes[3] = streamId.toByte()
        pes[4] = ((pes.size - 6) shr 8).toByte(); pes[5] = (pes.size - 6).toByte()
        pes[6] = 0x80.toByte(); pes[7] = 0x80.toByte(); pes[8] = 5
        pes[9] = 0x21; pes[11] = 1; pes[13] = 1
        val packet = ByteArray(188) { 0xff.toByte() }
        packet[0] = 0x47; packet[1] = (0x40 or (pid shr 8)).toByte(); packet[2] = pid.toByte()
        packet[3] = 0x30; packet[4] = (183 - pes.size).toByte(); packet[5] = 0
        pes.copyInto(packet, 188 - pes.size)
        return packet
    }

    private class FakeRuntime : CmgSession.Runtime {
        var available = true; var startOk = true; var updateOk = true; var stateOk = true
        var videoLength: Int? = null
        var starts = 0; var states = 0; var videos = 0; var location = ""; var clock = 0L
        private var hasState = false
        override fun available() = available
        override fun start(location: String, tag: String, clock: Long): Boolean {
            starts++; this.location = location; this.clock = clock; hasState = false
            return startOk
        }
        override fun update(tag: String, clock: Long): Boolean { this.clock = clock; return updateOk }
        override fun state(nal: ByteArray): Boolean { states++; hasState = stateOk; return stateOk }
        override fun video(nal: ByteArray): Int {
            assertTrue("Native SPS state was lost", hasState)
            videos++; nal[1] = 99
            return videoLength ?: nal.size
        }
    }
}
