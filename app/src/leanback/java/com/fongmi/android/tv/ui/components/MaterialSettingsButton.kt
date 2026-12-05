package com.fongmi.android.tv.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import com.fongmi.android.tv.R
import com.fongmi.android.tv.ui.theme.JetStreamAnimations

enum class MaterialSettingsButtonStyle { Filled, Tonal, Outlined, Text }

/** TV Button owns remote input and long press; Material color roles define action hierarchy. */
@Composable
fun MaterialSettingsButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    selected: Boolean = false,
    style: MaterialSettingsButtonStyle = MaterialSettingsButtonStyle.Tonal,
    shape: Shape = RoundedCornerShape(24.dp),
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    interactionSource: MutableInteractionSource? = null,
    focusedScale: Float = JetStreamAnimations.FocusScaleSmall,
    selectionRow: Boolean = false,
    content: @Composable RowScope.() -> Unit
) {
    val active = enabled && LocalTvContentActive.current
    val colors = MaterialTheme.colorScheme
    val choice = if (selectionRow) remember(colors) { TvChoiceStyle(colors) } else null
    val container = when {
        choice != null -> if (selected) choice.selectedBackground else choice.normalBackground
        selected -> colors.primaryContainer
        style == MaterialSettingsButtonStyle.Filled -> colors.primary
        style == MaterialSettingsButtonStyle.Tonal -> colors.secondaryContainer
        else -> Color.Transparent
    }
    val foreground = when {
        choice != null -> if (selected) choice.selectedText else choice.normalText
        selected -> colors.onPrimaryContainer
        style == MaterialSettingsButtonStyle.Filled -> colors.onPrimary
        style == MaterialSettingsButtonStyle.Tonal -> colors.onSecondaryContainer
        else -> colors.primary
    }
    val interactions = interactionSource ?: remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val pressed by interactions.collectIsPressedAsState()
    val hasFocus = active && focused
    val background by animateColorAsState(
        when {
            hasFocus && choice != null -> choice.focusedBackground
            active && pressed -> colors.primaryContainer
            hasFocus -> colors.primary
            else -> container
        },
        tween(JetStreamAnimations.DurationFocus), label = "settingsActionContainer"
    )
    val contentColor by animateColorAsState(
        when {
            hasFocus && choice != null -> choice.focusedText
            active && pressed -> colors.onPrimaryContainer
            hasFocus -> colors.onPrimary
            else -> foreground
        },
        tween(JetStreamAnimations.DurationFocus), label = "settingsActionContent"
    )
    val outline by animateColorAsState(
        if (active && focused) colors.onSurface else if (style == MaterialSettingsButtonStyle.Outlined && !selected) colors.outline else Color.Transparent,
        tween(JetStreamAnimations.DurationFocus), label = "settingsActionOutline"
    )
    Button(
        onClick = onClick,
        onLongClick = onLongClick,
        enabled = active,
        modifier = modifier.heightIn(min = 48.dp).focusProperties { canFocus = active }
            .tvTouchInput(active, onClick, onLongClick, interactions).semantics { this.selected = selected },
        shape = ButtonDefaults.shape(shape = shape),
        scale = ButtonDefaults.scale(focusedScale = focusedScale),
        colors = ButtonDefaults.colors(
            containerColor = background,
            contentColor = contentColor,
            focusedContainerColor = background,
            focusedContentColor = contentColor,
            pressedContainerColor = background,
            pressedContentColor = contentColor
        ),
        border = ButtonDefaults.border(
            border = Border(BorderStroke(1.dp, outline), shape = shape),
            focusedBorder = Border(BorderStroke(2.dp, outline), shape = shape)
        ),
        contentPadding = contentPadding,
        interactionSource = interactions
    ) {
        CompositionLocalProvider(LocalContentColor provides androidx.tv.material3.LocalContentColor.current) {
            ProvideTextStyle(MaterialTheme.typography.labelLarge.copy(
                platformStyle = PlatformTextStyle(includeFontPadding = false)
            )) { content() }
            if (choice != null) Box(
                modifier = Modifier.size(TvChoiceStyle.BadgeSize.dp)
                    .background(if (selected) choice.badgeColor(hasFocus) else Color.Transparent, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (selected) Icon(
                    painter = painterResource(R.drawable.ic_tv_choice_check),
                    contentDescription = null,
                    modifier = Modifier.size(TvChoiceStyle.CheckSize.dp),
                    tint = choice.focusedText
                )
            }
        }
    }
}
