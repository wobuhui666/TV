package com.fongmi.android.tv.player

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import androidx.media3.common.DolbyVisionOutputPolicy

/** Query at codec selection time. An HDMI mode change can alter the advertised formats. */
object HdrDisplayCapabilities {
    @JvmStatic fun supportsDolbyVision(context: Context): Boolean = try {
        DolbyVisionOutputPolicy.isNativeOutputAllowed(context, DolbyVisionOutputPolicy.AUTO)
    } catch (_: RuntimeException) {
        false
    }

    @Suppress("DEPRECATION")
    @JvmStatic fun supportsHdr10Plus(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        return try {
            val display = context.getSystemService(DisplayManager::class.java)
                ?.getDisplay(Display.DEFAULT_DISPLAY) ?: return false
            val formats = if (Build.VERSION.SDK_INT >= 34) display.mode.supportedHdrTypes
                else display.hdrCapabilities?.supportedHdrTypes
            formats?.contains(Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS) == true
        } catch (_: RuntimeException) {
            false
        }
    }
}
