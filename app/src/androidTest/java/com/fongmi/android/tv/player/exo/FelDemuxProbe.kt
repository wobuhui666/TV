package com.fongmi.android.tv.player.exo

import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.extractor.*
import androidx.media3.extractor.mp4.Mp4Extractor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FelDemuxProbe {
    @Test
    fun splitMp4() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val bytes = inst.context.assets.open("h3s/fel.mp4").use { it.readBytes() }
        fun input(pos: Long): DefaultExtractorInput {
            val data = ByteArrayInputStream(bytes, pos.toInt(), bytes.size - pos.toInt())
            return DefaultExtractorInput(DataReader { b, o, n -> data.read(b, o, n) }, pos, bytes.size.toLong())
        }
        val directory = inst.targetContext.filesDir
        val bl = ByteArrayOutputStream()
        val el = ByteArrayOutputStream()
        var frames = 0
        var keys = 0
        var previous = -1L
        val native = FelNative(1920, 1080, true)
        val extractor = Mp4Extractor()
        try {
            val track = object : TrackOutput {
                private val packet = ByteBuffer.allocateDirect(1 shl 20)
                private val scratch = ByteArray(65536)
                private lateinit var base: Format

                override fun format(format: Format) {
                    Log.i("FelGpu", "MP4 input=$format")
                    val route = checkNotNull(DolbyVisionRoute.from(format))
                    check(route.profile == 7 && route.canAttemptFel(false, DolbyVisionRecovery()))
                    base = route.baseLayer()
                    val csd = base.initializationData.first()
                    val layer = FelCodecs.layerFormat(base, ByteBuffer.wrap(csd), false)
                    check(layer.width == 1920 && layer.height == 1080)
                    bl.write(csd)
                }

                override fun sampleData(input: DataReader, length: Int, allowEnd: Boolean, part: Int): Int {
                    val count = input.read(scratch, 0, minOf(length, scratch.size))
                    if (count > 0) packet.put(scratch, 0, count)
                    return count
                }

                override fun sampleData(data: ParsableByteArray, length: Int, part: Int) {
                    data.readBytes(scratch, 0, length)
                    packet.put(scratch, 0, length)
                }

                override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, crypto: TrackOutput.CryptoData?) {
                    check(offset == 0 && size == packet.position() && crypto == null && timeUs > previous)
                    val key = flags and C.BUFFER_FLAG_KEY_FRAME != 0
                    if (key) {
                        native.flush()
                        keys++
                    }
                    packet.flip()
                    val extra = native.split(packet, 0, size, timeUs)
                    if (key) {
                        val layer = FelCodecs.layerFormat(base, FelCodecs.enhancementCsd(extra), true)
                        check(layer.width == 960 && layer.height == 540)
                    }
                    bl.write(ByteArray(packet.remaining()).also { packet.get(it) })
                    el.write(ByteArray(extra.remaining()).also { extra.get(it) })
                    native.discard(timeUs)
                    packet.clear()
                    previous = timeUs
                    frames++
                }
            }
            extractor.init(object : ExtractorOutput {
                override fun track(id: Int, type: Int): TrackOutput {
                    check(type == C.TRACK_TYPE_VIDEO)
                    return track
                }
                override fun endTracks() {}
                override fun seekMap(map: SeekMap) {}
            })
            val holder = PositionHolder()
            var source = input(0L)
            var loops = 0
            while (++loops < 4096) {
                when (extractor.read(source, holder)) {
                    Extractor.RESULT_SEEK -> source = input(holder.position)
                    Extractor.RESULT_END_OF_INPUT -> break
                }
            }
            check(frames == 192 && keys == 4)
            Log.i("FelGpu", "HEVC demux P7 frames=$frames keyframes=$keys BL=${bl.size()} EL=${el.size()}")
            File(directory, "base.hevc").writeBytes(bl.toByteArray())
            File(directory, "extra.hevc").writeBytes(el.toByteArray())
        } finally {
            extractor.release()
            native.release()
        }
    }
}
