package com.fongmi.android.tv.player.exo

import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import com.fongmi.android.tv.player.engine.DecoderChoice
import com.fongmi.android.tv.player.engine.DecoderMode

/** Keep Media3's ranked alternatives for unsupported tracks and codec initialization failures. */
class PreferredCodecSelector(
    private val delegate: MediaCodecSelector,
    private val audio: DecoderChoice,
    private val video: DecoderChoice
) : MediaCodecSelector {
    override fun getDecoderInfos(mimeType: String, secure: Boolean, tunneling: Boolean): List<MediaCodecInfo> {
        val candidates = delegate.getDecoderInfos(mimeType, secure, tunneling)
        if (secure) return candidates
        val choice = when {
            MimeTypes.isAudio(mimeType) -> audio
            MimeTypes.isVideo(mimeType) -> video
            else -> return candidates
        }
        if (choice.automatic || candidates.size < 2) return candidates
        return candidates.sortedByDescending { matches(choice, it.name, it.hardwareAccelerated, it.softwareOnly) }
    }

    companion object {
        internal fun matches(choice: DecoderChoice, name: String, hardware: Boolean, software: Boolean) =
            when (choice.mode) {
                DecoderMode.AUTO -> name == choice.name
                DecoderMode.HARDWARE -> hardware
                DecoderMode.SOFTWARE -> software
                DecoderMode.FFMPEG -> false
            }
    }
}
