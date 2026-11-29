package com.fongmi.android.tv.player.exo

import android.media.AudioFormat
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.audio.AudioOutput
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.github.catvod.utils.Prefers
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

/** Exercises the actual wrapper with a controllable output clock and byte-partial writes. */
@RunWith(AndroidJUnit4::class)
class SpectrumAudioOutputAndroidTest {
    @Test fun shouldPreserveTheSinksChannelCapabilitiesForDecoders() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val enabled = Prefers.getBoolean("ai_subtitle_enabled")
        Prefers.put("ai_subtitle_enabled", false)
        try {
            instrumentation.runOnMainSync {
                ExoAudioSpectrum().use { spectrum ->
                    val original = ExoUtil.buildAudioSink(instrumentation.targetContext, true, true, true, null)
                    val observed = ExoUtil.buildAudioSink(instrumentation.targetContext, true, true, true, spectrum)
                    try {
                        assertNotNull(original.audioCapabilities)
                        assertEquals(original.audioCapabilities, observed.audioCapabilities)
                        for (encoding in listOf(C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT)) {
                            val format = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW)
                                .setSampleRate(48000).setChannelCount(6).setPcmEncoding(encoding).build()
                            assertEquals(original.getFormatSupport(format), observed.getFormatSupport(format))
                        }
                    } finally { original.reset(); observed.reset() }
                }
            }
        } finally { Prefers.put("ai_subtitle_enabled", enabled) }
    }

    @Test fun shouldPreserveCapabilitiesAndBypassEncodedOffloadTunnelOrInvalidOutputs() {
        ExoAudioSpectrum().use { spectrum ->
            val fake = Fixture()
            val provider = SpectrumAudioOutputProvider(fake.provider, spectrum)
            val format = AudioOutputProvider.FormatConfig.Builder(Format.Builder()
                .setSampleMimeType(MimeTypes.AUDIO_AC3).setSampleRate(48000).setChannelCount(6).build()).build()
            assertSame(fake.support, provider.getFormatSupport(format))
            assertSame(fake.config, provider.getOutputConfig(format))
            spectrum.setSpectrumEnabled(true)
            val configs = listOf(
                fake.config.buildUpon().setEncoding(C.ENCODING_AC3).build(),
                fake.config.buildUpon().setIsOffload(true).build(),
                fake.config.buildUpon().setIsTunneling(true).build(),
                fake.config.buildUpon().setSampleRate(0).build(),
                fake.config.buildUpon().setChannelMask(0).build(),
                fake.config.buildUpon().setBufferSize(Int.MAX_VALUE).build())
            for (config in configs) {
                assertSame(fake.output, provider.getAudioOutput(config))
                assertSame(config, fake.lastConfig)
                assertFalse(spectrum.readSpectrum(FloatArray(6)))
            }
        }
    }

    @Test fun shouldObserveOnlyAcceptedBytesAtThePlayoutClockAndClearOnFlush() {
        ExoAudioSpectrum().use { spectrum ->
            val fake = Fixture()
            val output = SpectrumAudioOutputProvider(fake.provider, spectrum).getAudioOutput(fake.config)
            output.play()
            spectrum.setSpectrumEnabled(true)
            SystemClock.sleep(150)
            val pcm = ByteBuffer.allocateDirect(4 + 48000 * 3 * 2).order(ByteOrder.LITTLE_ENDIAN).putInt(12345)
            repeat(48000 * 3) { pcm.putShort(if (it < 48000) 0 else (6000 * sin(2 * PI * 6500 * it / 48000)).toInt().toShort()) }
            pcm.flip(); pcm.position(4)
            val original = ByteArray(pcm.remaining()).also { pcm.duplicate().get(it) }
            fake.maxWrite = 48000 * 2
            assertFalse(output.write(pcm, 7, 123456))
            assertEquals(4 + 48000 * 2, pcm.position())
            assertEquals(7, fake.units)
            assertEquals(123456L, fake.timestamp)
            fake.position = 750000
            val levels = FloatArray(6)
            await { output.positionUs; spectrum.readSpectrum(levels) && levels.all { it == 0f } }
            assertFalse(output.write(pcm, 7, 123456))
            // A second of high-frequency PCM is queued ahead, but has not reached the listener.
            SystemClock.sleep(100)
            output.positionUs
            assertTrue(spectrum.readSpectrum(levels))
            assertTrue(levels.all { it == 0f })
            fake.position = 1750000
            await { output.positionUs; spectrum.readSpectrum(levels) && levels[5] > 0.3f }
            assertTrue(output.write(pcm, 7, 123456))
            val actual = ByteArray(original.size)
            pcm.duplicate().apply { position(4); get(actual) }
            assertArrayEquals(original, actual)
            output.pause()
            assertFalse(spectrum.readSpectrum(levels))
            output.play()
            await { output.positionUs; spectrum.readSpectrum(levels) }
            output.stop() // AudioOutput.stop drains its queued PCM; it is not a pause.
            await { output.positionUs; spectrum.readSpectrum(levels) }
            output.flush()
            assertFalse(spectrum.readSpectrum(levels))
            SystemClock.sleep(150)
            fake.position = 0
            // A split frame must be dropped, never decoded with swapped bytes or channels.
            val silence = ByteBuffer.allocateDirect(96000).order(ByteOrder.LITTLE_ENDIAN)
            fake.maxWrite = 3
            assertFalse(output.write(silence, 1, 0))
            fake.maxWrite = Int.MAX_VALUE
            assertTrue(output.write(silence, 1, 0))
            fake.position = 750000
            await { output.positionUs; spectrum.readSpectrum(levels) && levels.all { it == 0f } }
            output.release()
            assertFalse(spectrum.readSpectrum(levels))
            assertEquals(1, fake.releases)
        }
    }

    @Test fun shouldNotLetRetiredOutputsClearTheReplacementAndShouldReleaseHiddenHistory() {
        ExoAudioSpectrum().use { spectrum ->
            val config = Fixture().config
            val old = requireNotNull(spectrum.open(config))
            spectrum.setSpectrumEnabled(true)
            await { old.history != null }
            val current = requireNotNull(spectrum.open(config))
            spectrum.retired(old)
            current.playing = true
            await { current.history != null }
            val pcm = ByteBuffer.allocateDirect(48000 * 2)
            spectrum.accept(current, pcm, 0, pcm.remaining(), 0)
            await { spectrum.clock(current, 500000); spectrum.readSpectrum(FloatArray(6)) }
            spectrum.setSpectrumEnabled(false)
            assertNull(current.history)
            assertFalse(spectrum.readSpectrum(FloatArray(6)))
            spectrum.close()
            spectrum.setSpectrumEnabled(true)
            assertNull(spectrum.open(config))
        }
    }

    private fun await(condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 5000
        while (!condition()) {
            assertTrue("Spectrum timeout", SystemClock.elapsedRealtime() < deadline)
            SystemClock.sleep(20)
        }
    }

    private class Fixture {
        val config = AudioOutputProvider.OutputConfig.Builder().setEncoding(C.ENCODING_PCM_16BIT)
            .setSampleRate(48000).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setBufferSize(48000 * 2 * 3).build()
        val support = AudioOutputProvider.FormatSupport.Builder().setIsFormatSupportedForOffload(true).build()
        var lastConfig: Any? = null
        var maxWrite = Int.MAX_VALUE
        var position = 0L
        var units = 0
        var timestamp = 0L
        var releases = 0
        val output: AudioOutput = Proxy.newProxyInstance(AudioOutput::class.java.classLoader,
            arrayOf(AudioOutput::class.java)) { _, method, args -> when (method.name) {
                "write" -> {
                    val buffer = args[0] as ByteBuffer
                    units = args[1] as Int
                    timestamp = args[2] as Long
                    buffer.position(buffer.position() + minOf(maxWrite, buffer.remaining()))
                    !buffer.hasRemaining()
                }
                "getPositionUs" -> position
                "release" -> { releases++; null }
                else -> null
            } } as AudioOutput
        val provider: AudioOutputProvider = Proxy.newProxyInstance(AudioOutputProvider::class.java.classLoader,
            arrayOf(AudioOutputProvider::class.java)) { _, method, args -> when (method.name) {
                "getAudioOutput" -> { lastConfig = args[0]; output }
                "getFormatSupport" -> support
                "getOutputConfig" -> config
                else -> null
            } } as AudioOutputProvider
    }
}
