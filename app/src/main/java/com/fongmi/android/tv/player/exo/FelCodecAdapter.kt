package com.fongmi.android.tv.player.exo

import android.annotation.SuppressLint
import android.graphics.ImageFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo.CodecCapabilities.COLOR_FormatYUVP010
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.PersistableBundle
import android.os.SystemClock
import android.view.Surface
import androidx.annotation.RequiresApi
import androidx.media3.decoder.CryptoInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import java.nio.ByteBuffer

internal class FelCodecException(cause: Throwable) : IllegalStateException(cause)

/** Exposes a single Surface decoder to Media3. Both P010 decoders run on the playback thread. */
@RequiresApi(33)
internal class FelCodecAdapter(
    private val config: MediaCodecAdapter.Configuration,
    hdr: Boolean,
    private val enhancementCsd: ByteBuffer?
) : MediaCodecAdapter {
    private class Decoder(private val open: () -> MediaCodec) {
        var codec = open()
            private set
        var hasOutput = false

        fun flush() {
            // An early flush can lose the automatically submitted CSD. Reopen with the saved
            // parameter sets, since the next key frame need not repeat them.
            if (hasOutput) {
                codec.flush()
            } else {
                codec.release()
                codec = open()
            }
        }
    }

    private data class Pending(val data: ByteBuffer?, val ptsUs: Long, val flags: Int)

    private val native = guarded { FelNative(config.format.width, config.format.height, hdr, combined = enhancementCsd != null) }
    private val base = guarded {
        try {
            native.setSurface(config.surface)
            Decoder { FelCodecs.openBase(config) }
        } catch (failure: Throwable) {
            native.release()
            throw failure
        }
    }
    private var enhancement: Decoder? = null
    private var frames = FelFrameQueue()
    private var input: ByteBuffer? = null
    private var inputIndex = -1
    private var pending: Pending? = null
    private val info = MediaCodec.BufferInfo()
    private var attached = config.surface != null
    private var released = false

    override fun dequeueInputBufferIndex(): Int = guarded {
        if (frames.inputEnded) return@guarded MediaCodec.INFO_TRY_AGAIN_LATER
        check(inputIndex < 0)
        val index = if (sendEnhancement() && frames.canFeed) base.codec.dequeueInputBuffer(0)
            else MediaCodec.INFO_TRY_AGAIN_LATER
        if (index < 0) frames.blocked(SystemClock.elapsedRealtime()) else inputIndex = index
        index
    }

    override fun getInputBuffer(index: Int): ByteBuffer = guarded {
        check(index == inputIndex)
        input ?: checkNotNull(base.codec.getInputBuffer(index)).also { input = it }
    }

    @SuppressLint("WrongConstant")
    override fun queueInputBuffer(index: Int, offset: Int, size: Int, presentationTimeUs: Long, flags: Int): Unit = guarded {
        check(index == inputIndex && pending == null)
        val eos = flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
        val decodeOnly = Build.VERSION.SDK_INT >= 34 && flags and MediaCodec.BUFFER_FLAG_DECODE_ONLY != 0
        val data = checkNotNull(input)
        val extra = if (size == 0 && eos) null else native.split(data, offset, size, presentationTimeUs)
        if (extra != null && enhancement == null) {
            val csd = enhancementCsd ?: FelCodecs.enhancementCsd(extra)
            enhancement = Decoder { FelCodecs.openEnhancement(config, csd.duplicate()) }
        }
        frames.queued(if (extra == null) null else presentationTimeUs, eos, decodeOnly)
        val baseSize = if (extra == null) 0 else data.limit() - offset
        base.codec.queueInputBuffer(index, offset, baseSize, presentationTimeUs, flags)
        inputIndex = -1
        input = null
        if (enhancement != null) {
            pending = Pending(extra, presentationTimeUs, flags)
            sendEnhancement()
        } else {
            frames.enhancementOutput(null, eos = true)
        }
        if (decodeOnly && extra != null) native.discard(presentationTimeUs)
    }

    // Native EL storage stays valid until the next split. Refuse new input while this one slot
    // is occupied, and keep draining both codecs even when the EL codec has no writable buffer.
    @SuppressLint("WrongConstant")
    private fun sendEnhancement(): Boolean {
        val packet = pending ?: return true
        val codec = checkNotNull(enhancement).codec
        val index = codec.dequeueInputBuffer(0)
        if (index < 0) return false
        val size = packet.data?.remaining() ?: 0
        if (packet.data != null) checkNotNull(codec.getInputBuffer(index)).put(packet.data)
        codec.queueInputBuffer(index, 0, size, packet.ptsUs, packet.flags)
        pending = null
        return true
    }

    override fun queueSecureInputBuffer(index: Int, offset: Int, info: CryptoInfo, presentationTimeUs: Long, flags: Int) {
        throw FelCodecException(IllegalStateException("FEL requires clear samples"))
    }

    override fun dequeueOutputBufferIndex(bufferInfo: MediaCodec.BufferInfo): Int = guarded {
        sendEnhancement()
        if (frames.needBase && poll(base)) return@guarded MediaCodec.INFO_OUTPUT_FORMAT_CHANGED
        if (frames.needEnhancement) enhancement?.let { poll(it) }
        val frame = frames.acquire()
        when {
            frame != null -> {
                val output = frame.base
                bufferInfo.set(0, output.size, output.ptsUs, output.flags)
                output.index
            }
            frames.inputEnded && frames.finished(native::discard) -> {
                // Media3 consumes an empty EOS immediately, without calling releaseOutputBuffer.
                bufferInfo.set(0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                0
            }
            else -> {
                if (frames.inputEnded) frames.blocked(SystemClock.elapsedRealtime())
                MediaCodec.INFO_TRY_AGAIN_LATER
            }
        }
    }

    private fun poll(decoder: Decoder): Boolean {
        val codec = decoder.codec
        val index = codec.dequeueOutputBuffer(info, 0)
        if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
            check(codec.outputFormat.getInteger(MediaFormat.KEY_COLOR_FORMAT) == COLOR_FormatYUVP010)
            decoder.hasOutput = true
            return true
        }
        if (index < 0) return false
        decoder.hasOutput = true
        val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
        val output = if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
            FelFrameQueue.Buffer(index, info.presentationTimeUs, info.size,
                info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv())
        } else {
            codec.releaseOutputBuffer(index, false)
            null
        }
        if (decoder === base) frames.baseOutput(output, eos) else frames.enhancementOutput(output, eos)
        return false
    }

    override fun getOutputFormat(): MediaFormat = guarded { base.codec.outputFormat }

    // getOutputBuffer would invalidate the Image for the same index.
    override fun getOutputBuffer(index: Int): ByteBuffer? = null

    override fun releaseOutputBuffer(index: Int, render: Boolean) = finish(index, render, 0L)

    override fun releaseOutputBuffer(index: Int, renderTimeStampNs: Long) = finish(index, true, renderTimeStampNs)

    private fun finish(index: Int, render: Boolean, releaseNs: Long) = guarded {
        val frame = frames.release(index)
        val second = checkNotNull(enhancement).codec
        val extra = frame.enhancement.index
        try {
            if (render && attached) {
                checkNotNull(base.codec.getOutputImage(index)).use { bl ->
                    checkNotNull(second.getOutputImage(extra)).use { el ->
                        check(bl.format == ImageFormat.YCBCR_P010 && el.format == ImageFormat.YCBCR_P010)
                        native.draw(bl, el, frame.base.ptsUs, releaseNs)
                    }
                }
            } else {
                native.discard(frame.base.ptsUs)
            }
        } finally {
            try {
                second.releaseOutputBuffer(extra, false)
            } finally {
                base.codec.releaseOutputBuffer(index, false)
            }
        }
    }

    override fun flush(): Unit = guarded {
        clearBuffers()
        native.flush()
        base.flush()
        enhancement?.flush()
    }

    private fun clearBuffers() {
        input = null
        inputIndex = -1
        pending = null
        frames = FelFrameQueue()
    }

    override fun release(): Unit = guarded {
        if (released) return@guarded
        released = true
        clearBuffers()
        try {
            enhancement?.codec?.release()
        } finally {
            try {
                base.codec.release()
            } finally {
                native.release()
            }
        }
    }

    override fun setOutputSurface(surface: Surface) = guarded {
        native.setSurface(surface)
        attached = true
    }

    override fun detachOutputSurface() = guarded {
        native.setSurface(null)
        attached = false
    }

    override fun setParameters(params: Bundle): Unit = guarded {
        base.codec.setParameters(params)
        enhancement?.codec?.setParameters(params)
        // EL opens on first input. Both codecs can also be reopened on an early flush.
        if (params.containsKey(MediaFormat.KEY_OPERATING_RATE)) {
            config.mediaFormat.setFloat(MediaFormat.KEY_OPERATING_RATE, params.getFloat(MediaFormat.KEY_OPERATING_RATE))
        }
        if (Build.VERSION.SDK_INT >= 35 && params.containsKey(MediaFormat.KEY_IMPORTANCE)) {
            config.mediaFormat.setInteger(MediaFormat.KEY_IMPORTANCE, params.getInt(MediaFormat.KEY_IMPORTANCE))
        }
    }

    // No MediaCodec output surface or tunneling is used here.
    override fun setVideoScalingMode(scalingMode: Int) = Unit
    override fun setOnFrameRenderedListener(listener: MediaCodecAdapter.OnFrameRenderedListener, handler: Handler) = Unit
    override fun needsReconfiguration() = false
    override fun getMetrics(): PersistableBundle = guarded { base.codec.metrics }
    override fun subscribeToVendorParameters(names: List<String>) = guarded { base.codec.subscribeToVendorParameters(names) }
    override fun unsubscribeFromVendorParameters(names: List<String>) = guarded { base.codec.unsubscribeFromVendorParameters(names) }

    private inline fun <T> guarded(block: () -> T): T = try {
        block()
    } catch (failure: Exception) {
        throw FelCodecException(failure)
    } catch (failure: LinkageError) {
        throw FelCodecException(failure)
    }
}
