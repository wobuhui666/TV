package com.fongmi.android.tv.player.mpv

import android.media.MediaCodecList
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import com.fongmi.android.tv.player.engine.DecoderChoice
import com.fongmi.android.tv.player.engine.DecoderMode
import com.fongmi.android.tv.player.engine.DecoderOptions
import com.fongmi.android.tv.player.engine.PlayerEngine
import com.fongmi.android.tv.setting.PlayerSetting
import `is`.xyz.mpv.MPVLib

object MpvDecoderOptions {
    // Only the codecs for which the bundled FFmpeg exposes a MediaCodec decoder.
    private val codecs = mapOf(
        MimeTypes.VIDEO_H264 to "h264", MimeTypes.VIDEO_H265 to "hevc",
        MimeTypes.VIDEO_AV1 to "av1", MimeTypes.VIDEO_VP8 to "vp8", MimeTypes.VIDEO_VP9 to "vp9",
        MimeTypes.VIDEO_MPEG2 to "mpeg2video", MimeTypes.VIDEO_MP4V to "mpeg4",
        MimeTypes.AUDIO_AAC to "aac", MimeTypes.AUDIO_MPEG to "mp3",
        MimeTypes.AUDIO_AMR_NB to "amr_nb", MimeTypes.AUDIO_AMR_WB to "amr_wb"
    )
    private val systemDecoders by lazy {
        try {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                .filter { !it.isEncoder && it.name.matches(Regex("[a-zA-Z0-9_.-]+")) }
                .associate { it.name to it.supportedTypes.toSet() }
        } catch (_: RuntimeException) {
            emptyMap()
        }
    }

    private fun matchesType(type: Int, mime: String) =
        mime.startsWith(if (type == C.TRACK_TYPE_VIDEO) "video/" else "audio/")

    // The bundled modern runtime can apply these preferences on reopen even if the
    // current compatibility runtime only supports switching video to hwdec=no.
    internal fun forTrack(type: Int, mime: String?, decoders: Map<String, Set<String>> = systemDecoders): DecoderOptions {
        val names = if (mime != null && mime in codecs && matchesType(type, mime)) {
            decoders.filterValues { mime in it }.keys.sorted()
        } else emptyList()
        val modes = mutableListOf(DecoderMode.AUTO)
        if (names.isNotEmpty()) {
            modes.add(DecoderMode.HARDWARE)
            if (type == C.TRACK_TYPE_AUDIO) modes.add(DecoderMode.SOFTWARE)
        }
        if (type == C.TRACK_TYPE_VIDEO || mime != null) modes.add(DecoderMode.FFMPEG)
        return DecoderOptions(modes, names)
    }

    @JvmStatic fun requiresModernEngine(): Boolean =
        requiresModernEngine(choice(C.TRACK_TYPE_AUDIO), choice(C.TRACK_TYPE_VIDEO))

    internal fun requiresModernEngine(audio: DecoderChoice, video: DecoderChoice) =
        !audio.automatic || (!video.automatic && video.mode != DecoderMode.FFMPEG)

    @JvmStatic fun choice(type: Int): DecoderChoice {
        val saved = DecoderChoice.get(PlayerSetting.ENGINE_MPV, type)
        if (saved.name.isEmpty()) return saved
        return if (mappings(type, saved.name, systemDecodersFor(saved.name)).isEmpty()) DecoderChoice.AUTO else saved
    }

    @JvmStatic fun hasNativeModes(type: Int): Boolean {
        val option = if (type == C.TRACK_TYPE_AUDIO) "audio-decoder-mode" else "vd-mediacodec"
        return !MPVLib.getPropertyString("option-info/$option/name").isNullOrEmpty()
    }

    /** The native key/value lists are keyed by FFmpeg codec, never by Android MIME. */
    internal fun mappings(type: Int, name: String, supportedTypes: Set<String>): String =
        codecs.filterKeys { it in supportedTypes && matchesType(type, it) }
            .values.joinToString(",") { "$it=$name" }

    private fun applyTrack(type: Int, choice: DecoderChoice) {
        if (!hasNativeModes(type)) return
        val audio = type == C.TRACK_TYPE_AUDIO
        val mode = if (!audio && choice.mode == DecoderMode.FFMPEG) "auto" else choice.mode.name.lowercase()
        val names = mappings(type, choice.name, systemDecodersFor(choice.name))
        MPVLib.setPropertyString(if (audio) "ad-mediacodec" else "vd-mediacodec", names)
        MPVLib.setPropertyString(if (audio) "audio-decoder-mode" else "vd-mediacodec-mode", mode)
        if (!audio) MPVLib.setPropertyString("video-software-only", if (choice.mode == DecoderMode.FFMPEG) "yes" else "no")
    }

    private fun systemDecodersFor(name: String) =
        if (name.isEmpty()) emptySet() else systemDecoders[name].orEmpty()

    @JvmStatic fun softwareVideoRequested(decode: Int): Boolean =
        decode == PlayerEngine.SOFT || when (choice(C.TRACK_TYPE_VIDEO).mode) {
            DecoderMode.SOFTWARE, DecoderMode.FFMPEG -> true
            else -> false
        }

    @JvmStatic fun useSoftwareVideo() {
        // Clear any named video component without touching audio or the saved preference.
        applyTrack(C.TRACK_TYPE_VIDEO, DecoderChoice(DecoderMode.FFMPEG))
        MPVLib.setPropertyString("hwdec", "no")
    }

    @JvmStatic fun apply(decode: Int) {
        // A retry is scoped to the current item. Do not force a rejected component again.
        val recovery = decode == PlayerEngine.SOFT
        val video = if (recovery) DecoderChoice(DecoderMode.FFMPEG) else choice(C.TRACK_TYPE_VIDEO)
        applyTrack(C.TRACK_TYPE_VIDEO, video)
        applyTrack(C.TRACK_TYPE_AUDIO, if (recovery) DecoderChoice.AUTO else choice(C.TRACK_TYPE_AUDIO))
        if (video.mode == DecoderMode.FFMPEG) MPVLib.setPropertyString("hwdec", "no")
    }
}
