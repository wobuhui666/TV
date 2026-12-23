package com.fongmi.android.tv.ui.custom

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.View
import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.withTranslation
import androidx.core.view.isVisible
import com.fongmi.android.tv.R
import com.fongmi.android.tv.utils.Util
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

/** Non-interactive playback feedback. Only a change of format needs a new measurement. */
class PlaybackFeedbackView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private enum class Mode { SEEK, LEVEL, BADGE }

    private val dismissSkip = Runnable { dismissBriefSeek() }
    private var mode = Mode.SEEK
    private val unit = resources.getDimension(R.dimen.playback_feedback_text)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        fontFeatureSettings = "tnum"
        textSize = unit
        textAlign = Paint.Align.CENTER
        color = Color.WHITE
    }
    private val baseline = -(text.ascent() + text.descent()) / 2
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)
    private val levelWidth = text.measureText("100%")
    private var label = ""
    private var jump = ""
    private var fraction = 0f
    private var iconId = 0
    private var icon: Drawable? = null
    private var positionSeconds = -1L
    private var durationSeconds = -1L
    private var deltaSeconds = Long.MIN_VALUE
    private var durationLabel = ""
    private var bodyWidth = 0f
    private var bodyHeight = 0f

    init {
        setBackgroundResource(R.drawable.shape_playback_feedback)
        isFocusable = false
        isClickable = false
    }

    // Dedicated media buttons commit immediately and have no gesture-end callback.
    fun showBriefSeek(preview: SeekPreview) {
        if (isVisible && mode != Mode.SEEK) return
        showSeek(preview)
        removeCallbacks(dismissSkip)
        postDelayed(dismissSkip, 700)
    }

    fun dismissBriefSeek() {
        removeCallbacks(dismissSkip)
        if (mode == Mode.SEEK) visibility = GONE
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(dismissSkip)
        super.onDetachedFromWindow()
    }

    fun showSeek(preview: SeekPreview) {
        val position = preview.positionMs / 1000
        val duration = preview.durationMs / 1000
        val delta = preview.deltaSeconds
        val known = preview.durationMs > 0
        val durationChanged = durationSeconds != duration || known != durationLabel.isNotEmpty()
        val textChanged = mode != Mode.SEEK || positionSeconds != position || durationChanged
        if (!textChanged && deltaSeconds == delta && fraction == preview.fraction) {
            visibility = VISIBLE
            return
        }
        if (textChanged) {
            mode = Mode.SEEK
            if (durationChanged) durationLabel = if (known) Util.formatForHours(preview.durationMs) else ""
            positionSeconds = position
            durationSeconds = duration
            label = Util.formatForHours(preview.positionMs)
            if (known) label += "  /  $durationLabel"
            // Reserve both clock fields up front so crossing an hour never shifts the capsule.
            val clock = if (known) durationLabel else label
            val clocks = if (known) 2 * text.measureText(clock) + text.measureText("  /  ") else text.measureText(clock)
            resize(maxOf(7.6f * unit, clocks) + 2.6f * unit, if (known) 3.95f * unit else 3.25f * unit)
        }
        val jumpChanged = deltaSeconds != delta
        if (jumpChanged) {
            deltaSeconds = delta
            jump = when {
                delta > 0 -> "+ $delta s"
                delta < 0 -> "− ${-delta} s"
                else -> "0 s"
            }
        }
        fraction = preview.fraction
        if (textChanged || jumpChanged) contentDescription = "$label  $jump"
        visibility = VISIBLE
        invalidate()
    }

    fun showSpeed(speed: Float) {
        removeCallbacks(dismissSkip)
        showBadge(R.drawable.ic_widget_forward, speed.toString().removeSuffix(".0") + "×")
    }

    fun showBadge(@DrawableRes glyph: Int, value: String) {
        mode = Mode.BADGE
        setIcon(glyph)
        label = value
        resize(text.measureText(value) + 4.1f * unit, 2.6f * unit)
        display(label)
    }

    fun showBrightness(percent: Int) {
        showLevel(percent, when {
            percent < 35 -> R.drawable.ic_widget_bright_low
            percent < 70 -> R.drawable.ic_widget_bright_medium
            else -> R.drawable.ic_widget_bright_high
        })
    }

    fun showVolume(percent: Int) {
        showLevel(percent, when {
            percent < 35 -> R.drawable.ic_widget_volume_low
            percent < 70 -> R.drawable.ic_widget_volume_medium
            else -> R.drawable.ic_widget_volume_high
        })
    }

    private fun showLevel(percent: Int, @DrawableRes glyph: Int) {
        val value = percent.coerceIn(0, 100)
        if (isVisible && mode == Mode.LEVEL && glyph == iconId && fraction == value / 100f) return
        mode = Mode.LEVEL
        setIcon(glyph)
        fraction = value / 100f
        label = "$value%"
        resize(12.5f * unit, 2.8f * unit)
        display(label)
    }

    private fun setIcon(@DrawableRes glyph: Int) {
        if (iconId == glyph) return
        iconId = glyph
        icon = AppCompatResources.getDrawable(context, glyph)?.mutate()?.apply {
            setTint(Color.WHITE)
            val side = (1.35f * unit).roundToInt()
            setBounds(0, 0, side, side)
        }
    }

    private fun resize(w: Float, h: Float) {
        if (bodyWidth == w && bodyHeight == h) return
        bodyWidth = w
        bodyHeight = h
        requestLayout()
    }

    private fun display(description: String) {
        if (contentDescription != description) contentDescription = description
        visibility = VISIBLE
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            resolveSize(ceil(bodyWidth).toInt(), widthMeasureSpec),
            resolveSize(ceil(bodyHeight).toInt(), heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        if (bodyWidth <= 0f) return
        val scale = min(1f, min(width / bodyWidth, height / bodyHeight))
        canvas.translate(width / 2f, height / 2f)
        canvas.scale(scale, scale)
        if (mode == Mode.SEEK) {
            val gap = (if (durationLabel.isEmpty()) 0.62f else 0.85f) * unit
            canvas.drawText(label, 0f, baseline - gap, text)
            if (durationLabel.isNotEmpty()) drawBar(canvas, -bodyWidth / 2 + 1.3f * unit, bodyWidth / 2 - 1.3f * unit)
            canvas.drawText(jump, 0f, baseline + gap, text)
        } else {
            val left = -bodyWidth / 2 + unit
            canvas.withTranslation(left, -0.675f * unit) { icon?.draw(this) }
            if (mode == Mode.BADGE) {
                canvas.drawText(label, 0.95f * unit, baseline, text)
            } else {
                val right = bodyWidth / 2 - unit
                drawBar(canvas, left + 2f * unit, right - levelWidth - 0.6f * unit)
                canvas.drawText(label, right - levelWidth / 2, baseline, text)
            }
        }
    }

    private fun drawBar(canvas: Canvas, left: Float, right: Float) {
        val radius = unit * 0.105f
        bar.color = 0x4DFFFFFF
        canvas.drawRoundRect(left, -radius, right, radius, radius, radius, bar)
        if (fraction <= 0f) return
        bar.color = Color.WHITE
        val filled = maxOf(2 * radius, (right - left) * fraction)
        canvas.drawRoundRect(left, -radius, left + filled, radius, radius, radius, bar)
    }
}
