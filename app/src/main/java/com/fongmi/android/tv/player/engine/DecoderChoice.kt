package com.fongmi.android.tv.player.engine

import androidx.media3.common.C
import com.fongmi.android.tv.setting.PlayerSetting
import com.github.catvod.utils.Prefers

enum class DecoderMode {
    AUTO, HARDWARE, SOFTWARE, FFMPEG
}

/** A name is a preference within automatic mode. Never reuse it across engines or track types. */
data class DecoderChoice @JvmOverloads constructor(val mode: DecoderMode, val name: String = "") {
    val automatic: Boolean get() = mode == DecoderMode.AUTO && name.isEmpty()

    companion object {
        @JvmField val AUTO = DecoderChoice(DecoderMode.AUTO)

        internal fun key(engine: Int, type: Int): String? {
            val engineKey = when (engine) {
                PlayerSetting.ENGINE_EXO -> "exo"
                PlayerSetting.ENGINE_MPV -> "mpv"
                else -> return null
            }
            val track = when (type) {
                C.TRACK_TYPE_AUDIO -> "audio"
                C.TRACK_TYPE_VIDEO -> "video"
                else -> return null
            }
            return "decode_${engineKey}_${track}_mode"
        }

        internal fun decode(mode: String, name: String): DecoderChoice {
            val parsed = DecoderMode.entries.firstOrNull { it.name == mode } ?: return AUTO
            return DecoderChoice(parsed, if (parsed == DecoderMode.AUTO) name else "")
        }

        @JvmStatic fun get(engine: Int, type: Int): DecoderChoice {
            val key = key(engine, type) ?: return AUTO
            val mode = Prefers.getString(key)
            if (engine == PlayerSetting.ENGINE_EXO && mode.isEmpty() && Prefers.getBoolean(legacyKey(type))) {
                return DecoderChoice(DecoderMode.FFMPEG)
            }
            return decode(mode, Prefers.getString(key + "_name"))
        }

        @JvmStatic fun save(engine: Int, type: Int, choice: DecoderChoice) {
            val key = key(engine, type) ?: return
            @Suppress("UseKtx")
            val editor = Prefers.getPrefers().edit().putString(key, choice.mode.name)
            if (choice.mode == DecoderMode.AUTO && choice.name.isNotEmpty()) {
                editor.putString(key + "_name", choice.name)
            } else {
                editor.remove(key + "_name")
            }
            if (engine == PlayerSetting.ENGINE_EXO) {
                editor.putBoolean(legacyKey(type), choice.mode == DecoderMode.FFMPEG)
            }
            editor.apply()
        }

        private fun legacyKey(type: Int) = if (type == C.TRACK_TYPE_AUDIO) "audio_prefer" else "video_prefer"
    }
}
