package com.fongmi.android.tv.ui.components

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

internal class TvChoiceStyle(colors: ColorScheme) {
    val normalBackground = colors.secondaryContainer
    val selectedBackground = colors.primaryContainer
    val focusedBackground = colors.primary
    val selectedText = if (colors.surface.luminance() < 0.5f) Color.White else colors.onSurface
    val normalText = selectedText.copy(alpha = 0.75f)
    val focusedText = colors.onPrimary

    private val focusedBadge = lerp(colors.onPrimary, colors.primary, 0.54f)

    fun badgeColor(focused: Boolean): Color = if (focused) focusedBadge else focusedBackground

    companion object {
        const val BadgeSize = 24
        const val CheckSize = 20
    }
}
