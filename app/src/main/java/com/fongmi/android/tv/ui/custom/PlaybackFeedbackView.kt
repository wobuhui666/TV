package com.fongmi.android.tv.ui.custom

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.AttributeSet
import android.view.View
import android.view.animation.PathInterpolator
import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.withTranslation
import androidx.core.view.isVisible
import androidx.media3.ui.PlayerView
import com.fongmi.android.tv.R
import com.fongmi.android.tv.utils.FontWarmup
import com.fongmi.android.tv.utils.Util
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

/** Non-interactive video feedback. A change in the time format can resize it, a seek cannot. */
class PlaybackFeedbackView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs), PlaybackSpecsBackdrop.Target {
    private enum class Mode { SEEK, LEVEL, SPEED, PAUSE }

    private val unit = resources.getDimension(R.dimen.playback_feedback_text)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = FontWarmup.cachedMedium
        fontFeatureSettings = "tnum"
        textSize = unit
        textAlign = Paint.Align.CENTER
        color = Color.WHITE
    }
    private val secondary = Paint(text).apply { color = 0xBCFFFFFF.toInt() }
    private val offset = Paint(text).apply {
        textAlign = Paint.Align.RIGHT
        textSize = unit * 0.88f
        color = 0xFFD4EAFF.toInt()
    }
    private val baseline = -(text.ascent() + text.descent()) / 2
    private val offsetBaseline = -(offset.ascent() + offset.descent()) / 2
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val glass = Paint(Paint.ANTI_ALIAS_FLAG)
    private val video = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = maxOf(1f, 0.5f * resources.displayMetrics.density)
    }
    private var backdrop: PlaybackSpecsBackdrop? = null
    private var active = false
    private var exiting = false
    private var hasBriefSeek = false
    private val dismissSkip = Runnable { if (mode == Mode.SEEK) dismiss() }
    private var mode = Mode.SEEK
    private var label = ""
    private var durationLabel = ""
    private var jump = ""
    private var fraction = 0f
    private var iconId = 0
    private var icon: Drawable? = null
    private var positionSeconds = -1L
    private var durationSeconds = -1L
    private var deltaSeconds = Long.MIN_VALUE
    private var clockWidth = 0f
    private var bodyWidth = 0f
    private var bodyHeight = 0f

    override fun isActive(): Boolean = active

    override fun setBackdrop(bitmap: Bitmap?) {
        video.shader = bitmap?.let {
            BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply { setScale(width.toFloat() / it.width, height.toFloat() / it.height) })
            }
        }
        if (active) invalidate()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (!isVisible) {
            if (exiting || mode == Mode.SEEK && hasBriefSeek) visibility = GONE
            stop()
        } else if (!active) {
            active = true
            val player = rootView.findViewById<View>(R.id.player) as? PlayerView
            if (player != null) {
                backdrop = PlaybackSpecsBackdrop(this, player).also { it.startFeedback(mode == Mode.PAUSE) }
            }
            if (motionEnabled()) {
                alpha = 0f
                scaleX = 0.88f
                scaleY = 0.92f
                translationY = -unit * 0.26f
                enter()
            }
        }
    }

    private fun motionEnabled() = Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled()

    private fun enter() {
        animate().withEndAction(null).cancel()
        exiting = false
        animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
            .setInterpolator(enterEase).setDuration(210).start()
    }

    fun dismiss() {
        removeCallbacks(dismissSkip)
        if (!active || !motionEnabled()) {
            visibility = GONE
        } else if (!exiting) {
            exiting = true
            animate().cancel()
            animate().alpha(0f).scaleX(0.94f).scaleY(0.94f).translationY(-unit * 0.15f)
                .setInterpolator(exitEase).setDuration(130).withEndAction { visibility = GONE }.start()
        }
    }

    private fun stop() {
        active = false
        backdrop?.stop()
        backdrop = null
        removeCallbacks(dismissSkip)
        hasBriefSeek = false
        animate().withEndAction(null).cancel()
        scaleX = 1f
        scaleY = 1f
        alpha = 1f
        translationY = 0f
        exiting = false
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    // Dedicated media buttons commit immediately and have no gesture-end callback.
    fun showBriefSeek(preview: SeekPreview) {
        if (isVisible && !exiting && mode != Mode.SEEK) return
        showSeek(preview)
        removeCallbacks(dismissSkip)
        hasBriefSeek = true
        postDelayed(dismissSkip, 700)
    }

    fun dismissBriefSeek() {
        removeCallbacks(dismissSkip)
        if (mode == Mode.SEEK) visibility = GONE
    }

    fun showSeek(preview: SeekPreview) {
        val position = preview.positionMs / 1000
        val duration = preview.durationMs / 1000
        val delta = preview.deltaSeconds
        val known = preview.durationMs > 0
        val changed = mode != Mode.SEEK
        val durationChanged = changed || durationSeconds != duration || known != durationLabel.isNotEmpty()
        val timeChanged = positionSeconds != position || durationChanged
        if (timeChanged) {
            val previousLength = label.length
            mode = Mode.SEEK
            if (durationChanged) durationLabel = if (known) Util.formatForHours(preview.durationMs) else ""
            positionSeconds = position
            durationSeconds = duration
            label = Util.formatForHours(preview.positionMs)
            if (durationChanged || (!known && previousLength != label.length)) {
                // Reserve the widest clock and jump up front, including the hour boundary.
                val clock = if (known) durationLabel else label
                clockWidth = text.measureText(clock.replace('1', '0'))
                val clocks = if (known) 2 * clockWidth + unit else clockWidth
                val digits = if (known) maxOf(3, duration.toString().length) else 5
                val jumpWidth = offset.measureText("−" + "0".repeat(digits) + " s")
                resize(clocks + jumpWidth + 3.4f * unit, (if (known) 2.94f else 2.4f) * unit)
            }
        }
        if (timeChanged || deltaSeconds != delta) {
            deltaSeconds = delta
            jump = when {
                delta > 0 -> "+$delta s"
                delta < 0 -> "−${-delta} s"
                else -> "0 s"
            }
            contentDescription = if (known) "$label / $durationLabel  $jump" else "$label  $jump"
        }
        fraction = preview.fraction
        present()
    }

    fun showSpeed(speed: Float) {
        removeCallbacks(dismissSkip)
        mode = Mode.SPEED
        setIcon(R.drawable.ic_widget_forward)
        label = speed.toString().removeSuffix(".0") + "×"
        resize(text.measureText(label) + 3.75f * unit, 2.36f * unit)
        contentDescription = label
        present()
    }

    fun showPaused(@DrawableRes glyph: Int, position: String, duration: String) {
        mode = Mode.PAUSE
        setIcon(glyph)
        label = position
        durationLabel = duration
        clockWidth = text.measureText(position)
        resize(clockWidth + text.measureText(duration) + 4.75f * unit, 2.52f * unit)
        contentDescription = "$position / $duration"
        present()
    }

    fun showBrightness(percent: Int) = showLevel(percent, R.drawable.ic_feedback_sun)

    fun showVolume(percent: Int) = showLevel(percent, when {
        percent <= 0 -> R.drawable.ic_widget_volume_low
        percent < 60 -> R.drawable.ic_widget_volume_medium
        else -> R.drawable.ic_widget_volume_high
    })

    private fun showLevel(percent: Int, @DrawableRes glyph: Int) {
        val value = percent.coerceIn(0, 100)
        if (active && !exiting && mode == Mode.LEVEL && glyph == iconId && fraction == value / 100f) return
        mode = Mode.LEVEL
        setIcon(glyph)
        fraction = value / 100f
        label = "$value%"
        resize(9.4f * unit, 2.94f * unit)
        contentDescription = label
        present()
    }

    private fun setIcon(@DrawableRes glyph: Int) {
        if (iconId == glyph) return
        iconId = glyph
        icon = AppCompatResources.getDrawable(context, glyph)?.mutate()?.apply {
            setTint(Color.WHITE)
            val side = (1.2f * unit).roundToInt()
            setBounds(0, 0, side, side)
        }
    }

    private fun resize(w: Float, h: Float) {
        if (bodyWidth == w && bodyHeight == h) return
        bodyWidth = w
        bodyHeight = h
        requestLayout()
    }

    private fun present() {
        if (exiting) enter()
        if (!isVisible) visibility = VISIBLE
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            resolveSize(ceil(bodyWidth).toInt(), widthMeasureSpec),
            resolveSize(ceil(bodyHeight).toInt(), heightMeasureSpec)
        )
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w <= 0 || h <= 0) return
        glass.shader = LinearGradient(0f, 0f, 0f, h.toFloat(),
            intArrayOf(0xC21B1D22.toInt(), 0xCD0E1116.toInt(), 0xB52C2E34.toInt()), null, Shader.TileMode.CLAMP)
        rim.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(),
            intArrayOf(0x5CFFFFFF, 0x16FFFFFF, 0x0EFFFFFF, 0x40FFFFFF), null, Shader.TileMode.CLAMP)
        if (oldw > 0 && oldh > 0) backdrop?.startFeedback(mode == Mode.PAUSE)
    }

    override fun onDraw(canvas: Canvas) {
        if (bodyWidth <= 0f) return
        val w = width.toFloat()
        val h = height.toFloat()
        val r = h / 2
        val inset = rim.strokeWidth / 2
        if (video.shader != null) canvas.drawRoundRect(0f, 0f, w, h, r, r, video)
        glass.alpha = if (video.shader == null) 255 else 210
        canvas.drawRoundRect(0f, 0f, w, h, r, r, glass)
        canvas.drawRoundRect(inset, inset, w - inset, h - inset, r, r, rim)
        val scale = min(1f, min(w / bodyWidth, h / bodyHeight))
        canvas.translate(w / 2, r)
        canvas.scale(scale, scale)
        val left = -bodyWidth / 2 + unit * 1.2f
        val y = if (mode == Mode.LEVEL || mode == Mode.SEEK && durationLabel.isNotEmpty()) -0.34f * unit else 0f
        when (mode) {
            Mode.SEEK -> {
                drawTime(canvas, left, y)
                canvas.drawText(jump, -left, y + offsetBaseline, offset)
                if (durationLabel.isNotEmpty()) drawProgress(canvas, left)
            }
            Mode.PAUSE -> {
                drawIcon(canvas, left - 0.15f * unit, y)
                drawTime(canvas, left + 1.35f * unit, y)
            }
            Mode.LEVEL, Mode.SPEED -> {
                drawIcon(canvas, -0.75f * unit - text.measureText(label) / 2, y)
                canvas.drawText(label, 0.75f * unit, y + baseline, text)
                if (mode == Mode.LEVEL) drawDial(canvas)
            }
        }
    }

    private fun drawIcon(canvas: Canvas, x: Float, y: Float) {
        canvas.withTranslation(x, y - 0.6f * unit) { icon?.draw(this) }
    }

    private fun drawTime(canvas: Canvas, left: Float, y: Float) {
        canvas.drawText(label, left + clockWidth / 2, y + baseline, text)
        if (durationLabel.isEmpty()) return
        val x = left + clockWidth + 0.5f * unit
        bar.color = 0x80FFFFFF.toInt()
        bar.strokeWidth = 0.07f * unit
        canvas.drawLine(x - 0.11f * unit, y + 0.33f * unit, x + 0.11f * unit, y - 0.33f * unit, bar)
        canvas.drawText(durationLabel, x + 0.5f * unit + secondary.measureText(durationLabel) / 2, y + baseline, secondary)
    }

    private fun drawProgress(canvas: Canvas, left: Float) {
        val radius = unit * 0.078f
        val y = unit * 0.61f
        bar.color = 0x40FFFFFF
        canvas.drawRoundRect(left, y - radius, -left, y + radius, radius, radius, bar)
        if (fraction <= 0f) return
        bar.color = Color.WHITE
        val filled = maxOf(2 * radius, -2 * left * fraction)
        canvas.drawRoundRect(left, y - radius, left + filled, y + radius, radius, radius, bar)
    }

    // The scale moves under the fixed index only as the finger moves.
    private fun drawDial(canvas: Canvas) {
        val y = 0.6f * unit
        bar.strokeWidth = 0.09f * unit
        for (tick in 0..20) {
            val x = (tick - fraction * 20f) * 0.55f
            if (abs(x) > 3.5f || abs(x) < 0.1f) continue
            val half = (if (tick % 5 == 0) 0.19f else 0.11f) * unit
            bar.color = Color.WHITE
            bar.alpha = (200 - 46 * abs(x)).roundToInt()
            canvas.drawLine(x * unit, y - half, x * unit, y + half, bar)
        }
        bar.color = offset.color
        bar.strokeWidth = 0.15f * unit
        canvas.drawLine(0f, y - 0.28f * unit, 0f, y + 0.28f * unit, bar)
    }

    private companion object {
        val enterEase = PathInterpolator(0.18f, 0.85f, 0.26f, 1.06f)
        val exitEase = PathInterpolator(0.4f, 0f, 1f, 1f)
    }
}
