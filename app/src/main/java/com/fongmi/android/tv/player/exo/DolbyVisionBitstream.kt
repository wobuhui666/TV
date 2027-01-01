package com.fongmi.android.tv.player.exo

import androidx.annotation.Keep
import java.nio.ByteBuffer

/** The renderer owns the native bitstream filter and calls it only on its playback thread. */
@Keep
internal object DolbyVisionBitstream {
    private val available by lazy {
        try {
            System.loadLibrary("dovi_hdr10plus")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    fun open(profile: Int, initializationData: ByteArray, width: Int, height: Int): Long =
        if (available) create(profile, initializationData, width, height) else 0L

    @JvmStatic private external fun create(profile: Int, initializationData: ByteArray, width: Int, height: Int): Long
    @JvmStatic external fun convert(context: Long, data: ByteBuffer, size: Int, presentationTimeUs: Long): Int
    @JvmStatic external fun flush(context: Long)
    @JvmStatic external fun release(context: Long)
}
