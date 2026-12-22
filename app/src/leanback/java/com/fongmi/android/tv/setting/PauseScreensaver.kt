package com.fongmi.android.tv.setting

import android.content.Context
import com.fongmi.android.tv.R
import com.github.catvod.utils.Prefers
import java.util.concurrent.TimeUnit

enum class PauseScreensaver(private val minutes: Int) {
    SYSTEM(0), ONE_MINUTE(1), THREE_MINUTES(3), FIVE_MINUTES(5);

    val delayMs = TimeUnit.MINUTES.toMillis(minutes.toLong())

    fun label(context: Context): String = if (this == SYSTEM) {
        context.getString(R.string.theme_mode_system)
    } else {
        context.getString(R.string.discover_runtime_minutes, minutes)
    }

    fun save() = Prefers.put(KEY, minutes)

    companion object {
        const val KEY = "pause_screensaver_minutes"

        @JvmStatic
        fun get() = fromMinutes(Prefers.getInt(KEY))

        fun fromMinutes(minutes: Int) = entries.firstOrNull { it.minutes == minutes } ?: SYSTEM
    }
}
