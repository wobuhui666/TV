package com.fongmi.android.tv.ui.custom

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import androidx.appcompat.content.res.AppCompatResources
import androidx.compose.ui.graphics.toArgb
import com.fongmi.android.tv.R
import com.fongmi.android.tv.ui.components.TvChoiceStyle
import com.fongmi.android.tv.ui.theme.JetStreamPalette
import com.google.android.material.button.MaterialButton
import kotlin.math.roundToInt

/** Material owns drawing, icon placement, ripple, accessibility and click handling. */
open class MaterialPlaybackButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = com.google.android.material.R.attr.materialButtonStyle,
    private val role: Role = Role.TONAL,
    private val listItem: Boolean = false
) : MaterialButton(context, attrs, defStyleAttr) {
    enum class Role { TONAL, TEXT, CHOICE, SELECTION }

    private var choiceStyle: TvChoiceStyle? = null
    private var badgeEndInset = 0
    private val badgePaint by lazy { Paint(Paint.ANTI_ALIAS_FLAG) }
    private val checkDrawable by lazy {
        checkNotNull(AppCompatResources.getDrawable(context, R.drawable.ic_tv_choice_check)).mutate()
    }

    init {
        minimumHeight = jetStreamDpInt(if (listItem) 56 else 48)
        minHeight = minimumHeight
        minimumWidth = 0
        minWidth = 0
        insetTop = if (listItem) jetStreamDpInt(4) else 0
        insetBottom = insetTop
        if (listItem) {
            // ListView handles click, D-pad focus and the checked item.
            isFocusableInTouchMode = false
            isFocusable = false
            isClickable = false
            isCheckable = true
        }
        isAllCaps = false
        includeFontPadding = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        gravity = if (role == Role.CHOICE || role == Role.SELECTION) Gravity.CENTER_VERTICAL or Gravity.START else Gravity.CENTER
        val paddingAttrs = context.obtainStyledAttributes(attrs, intArrayOf(android.R.attr.paddingHorizontal))
        val horizontalPadding = try {
            paddingAttrs.getDimensionPixelSize(0, jetStreamDpInt(24))
        } finally {
            paddingAttrs.recycle()
        }
        badgeEndInset = horizontalPadding
        val badgeSpace = if (role == Role.SELECTION) jetStreamDpInt(TvChoiceStyle.BadgeSize + 12) else 0
        setPaddingRelative(horizontalPadding, jetStreamDpInt(10), horizontalPadding + badgeSpace, jetStreamDpInt(10))
        iconSize = jetStreamDpInt(20)
        iconPadding = jetStreamDpInt(8)
        iconGravity = ICON_GRAVITY_TEXT_START
        cornerRadius = jetStreamDpInt(when (role) {
            Role.CHOICE -> 12
            Role.SELECTION -> 16
            else -> 24
        })
        strokeWidth = if (role == Role.SELECTION) 0 else jetStreamDpInt(2)
        applyJetStreamTypeface()
        applyColors()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        applyColors()
    }

    private fun applyColors() {
        if (role == Role.SELECTION) {
            val choice = TvChoiceStyle(JetStreamPalette.colorScheme())
            choiceStyle = choice
            val states = arrayOf(
                intArrayOf(if (listItem) android.R.attr.state_selected else android.R.attr.state_focused),
                intArrayOf(if (listItem) android.R.attr.state_checked else android.R.attr.state_selected),
                intArrayOf()
            )
            backgroundTintList = ColorStateList(states, intArrayOf(
                choice.focusedBackground.toArgb(), choice.selectedBackground.toArgb(), choice.normalBackground.toArgb()
            ))
            setTextColor(ColorStateList(states, intArrayOf(
                choice.focusedText.toArgb(), choice.selectedText.toArgb(), choice.normalText.toArgb()
            )))
            checkDrawable.setTint(choice.focusedText.toArgb())
        } else {
            backgroundTintList = JetStreamPalette.controlContainer()
            val textColors = JetStreamPalette.controlText()
            setTextColor(textColors)
            iconTint = textColors
            strokeColor = JetStreamPalette.controlOutline()
        }
        rippleColor = jetStreamColorStateList(R.color.jetstream_scrim_medium)
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        if (role == Role.SELECTION) invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val choice = choiceStyle ?: return
        val selected = if (listItem) isChecked else isSelected
        if (!selected) return

        val focused = if (listItem) isSelected else isFocused
        val radius = jetStreamDp(TvChoiceStyle.BadgeSize) / 2
        val centerX = if (layoutDirection == LAYOUT_DIRECTION_RTL) badgeEndInset + radius
            else width - badgeEndInset - radius
        val centerY = height / 2f
        badgePaint.color = choice.badgeColor(focused).toArgb()
        canvas.drawCircle(centerX, centerY, radius, badgePaint)
        val checkRadius = jetStreamDp(TvChoiceStyle.CheckSize) / 2
        checkDrawable.setBounds(
            (centerX - checkRadius).roundToInt(),
            (centerY - checkRadius).roundToInt(),
            (centerX + checkRadius).roundToInt(),
            (centerY + checkRadius).roundToInt()
        )
        checkDrawable.draw(canvas)
    }
}

class MaterialPlaybackTextButton @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    MaterialPlaybackButton(context, attrs, role = Role.TEXT)

class MaterialPlaybackChoiceButton @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    MaterialPlaybackButton(context, attrs, role = Role.CHOICE)

class TvChoiceButton @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null, listItem: Boolean = false) :
    MaterialPlaybackButton(context, attrs, role = Role.SELECTION, listItem = listItem)

class MaterialPlaybackIconButton @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    MaterialPlaybackButton(context, attrs) {
    init {
        setPaddingRelative(jetStreamDpInt(14), jetStreamDpInt(14), jetStreamDpInt(14), jetStreamDpInt(14))
        iconPadding = 0
    }
}
