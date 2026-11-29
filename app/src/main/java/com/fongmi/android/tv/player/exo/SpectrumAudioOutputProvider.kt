package com.fongmi.android.tv.player.exo

import androidx.media3.exoplayer.audio.AudioOutput
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.audio.ForwardingAudioOutput
import androidx.media3.exoplayer.audio.ForwardingAudioOutputProvider
import java.nio.ByteBuffer

/** Observes only consumed output bytes; delegates capabilities, encoding and playback unchanged. */
class SpectrumAudioOutputProvider(delegate: AudioOutputProvider, private val spectrum: ExoAudioSpectrum) :
    ForwardingAudioOutputProvider(delegate) {
    override fun getAudioOutput(config: AudioOutputProvider.OutputConfig): AudioOutput {
        val output = super.getAudioOutput(config)
        val capture = spectrum.open(config) ?: return output
        return object : ForwardingAudioOutput(output) {
            private var writtenBytes = 0L

            override fun write(buffer: ByteBuffer, encodedAccessUnitCount: Int, presentationTimeUs: Long): Boolean {
                val start = buffer.position()
                val handled = super.write(buffer, encodedAccessUnitCount, presentationTimeUs)
                val consumed = buffer.position() - start
                if (consumed > 0) {
                    spectrum.accept(capture, buffer, start, consumed, writtenBytes)
                    writtenBytes += consumed
                }
                return handled
            }

            override fun getPositionUs(): Long = super.getPositionUs().also { spectrum.clock(capture, it) }

            override fun play() {
                super.play()
                capture.playing = true
            }

            override fun pause() {
                capture.playing = false
                super.pause()
            }

            override fun flush() {
                super.flush()
                writtenBytes = 0
                spectrum.flush(capture)
            }

            override fun release() {
                spectrum.retired(capture)
                super.release()
            }
        }
    }
}
