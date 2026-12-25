package com.fongmi.android.tv.setting

enum class PlaybackClockMode(val preferenceValue: String) {
    OFF("off"),
    ALWAYS("always"),
    WITH_CONTROLS("with_controls");

    fun shouldShow(controlsVisible: Boolean): Boolean = when (this) {
        OFF -> false
        ALWAYS -> true
        WITH_CONTROLS -> controlsVisible
    }

    companion object {
        @JvmStatic
        fun fromPreference(value: String, legacyEnabled: Boolean): PlaybackClockMode =
            entries.firstOrNull { it.preferenceValue == value } ?: if (legacyEnabled) ALWAYS else OFF
    }
}
