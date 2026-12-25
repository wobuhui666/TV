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
import android.graphics.Rect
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
    private val seekInset = 1.15f * unit
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = FontWarmup.cachedMedium
        fontFeatureSettings = "tnum"
        textSize = unit
        textAlign = Paint.Align.CENTER
        color = Color.WHITE
    }
    private val seekText = Paint(text).apply {
        color = 0xDEFFFFFF.toInt()
        letterSpacing = 0.035f
    }
    private val baseline = -(text.ascent() + text.descent()) / 2
    private val seekBaseline = -Rect().also { seekText.getTextBounds("0", 0, 1, it) }.exactCenterY()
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
    private val dismissHeldSeek = Runnable { if (mode == Mode.SEEK) dismiss() }
    private var mode = Mode.SEEK
    private var label = ""
    private var timeRow = ""
    private var durationLabel = ""
    private var jump = ""
    private var showTrack = false
    private var fraction = 0f
    private var iconId = 0
    private var icon: Drawable? = null
    private var positionSeconds = -1L
    private var durationSeconds = -1L
    private var deltaSeconds = Long.MIN_VALUE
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
            backdrop?.freeze()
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
        removeCallbacks(dismissHeldSeek)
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
        postDelayed(dismissSkip, SEEK_FEEDBACK_HOLD_MS)
    }

    fun hideSeek() {
        removeCallbacks(dismissSkip)
        removeCallbacks(dismissHeldSeek)
        if (mode == Mode.SEEK) visibility = GONE
    }

    fun dismissSeek() {
        removeCallbacks(dismissHeldSeek)
        if (mode == Mode.SEEK) dismiss()
    }

    /** Keeps the last committed seek readable before starting the exit animation. */
    fun dismissSeekAfter(delayMs: Long = SEEK_FEEDBACK_HOLD_MS) {
        removeCallbacks(dismissSkip)
        removeCallbacks(dismissHeldSeek)
        if (mode != Mode.SEEK) return
        postDelayed(dismissHeldSeek, delayMs.coerceAtLeast(0L))
    }

    fun dismissSpeed() {
        if (mode == Mode.SPEED) dismiss()
    }

    fun showSeek(preview: SeekPreview) = showSeek(preview, withTrack = true)

    // The time bar under the finger already shows progress.
    fun showScrub(preview: SeekPreview) = showSeek(preview, withTrack = false)

    private fun showSeek(preview: SeekPreview, withTrack: Boolean) {
        removeCallbacks(dismissHeldSeek)
        if (hasBriefSeek) {
            removeCallbacks(dismissSkip)
            hasBriefSeek = false
        }
        val position = preview.positionMs / 1000
        val duration = preview.durationMs / 1000
        val delta = preview.deltaSeconds
        val known = preview.durationMs > 0
        val track = known && withTrack
        val durationChanged = mode != Mode.SEEK || durationSeconds != duration ||
            known != durationLabel.isNotEmpty() || showTrack != track
        val timeChanged = positionSeconds != position || durationChanged
        if (timeChanged) {
            val previousLength = label.length
            mode = Mode.SEEK
            showTrack = track
            if (durationChanged) durationLabel = if (known) Util.formatForHours(preview.durationMs) else ""
            positionSeconds = position
            durationSeconds = duration
            label = Util.formatForHours(preview.positionMs)
            timeRow = if (known) "$label  /  $durationLabel" else label
            if (durationChanged || (!known && previousLength != label.length)) {
                // Reserve both clocks at the longest format so crossing an hour never moves the pill.
                val clock = (if (known) durationLabel else label).replace('1', '0')
                val clocks = if (known) "$clock  /  $clock" else clock
                val digits = if (known) maxOf(3, duration.toString().length) else 5
                val jumpWidth = seekText.measureText("− " + "0".repeat(digits) + " s")
                val rowWidth = maxOf(7.55f * unit, seekText.measureText(clocks), jumpWidth)
                resize(rowWidth + 2 * seekInset, (if (showTrack) 3.68f else 3.1f) * unit)
            }
        }
        val progress = if (showTrack) preview.fraction else 0f
        if (!timeChanged && deltaSeconds == delta && fraction == progress && active && !exiting) return
        fraction = progress
        if (timeChanged || deltaSeconds != delta) {
            deltaSeconds = delta
            val compact = preview.jumpLabel
            jump = if (delta == 0L) compact else "${compact.first()} ${compact.drop(1)}"
            contentDescription = if (known) "$label / $durationLabel  $compact" else "$label  $compact"
        }
        present()
    }

    fun showSpeed(speed: Float) {
        removeCallbacks(dismissSkip)
        mode = Mode.SPEED
        setIcon(R.drawable.msr_fast_forward)
        label = speed.toString().removeSuffix(".0") + "×"
        resize(text.measureText(label) + 3.75f * unit, 2.36f * unit)
        contentDescription = label
        present()
    }

    fun showPauseIcon(@DrawableRes glyph: Int) {
        mode = Mode.PAUSE
        setIcon(glyph)
        val diameter = 40f * resources.displayMetrics.density
        resize(diameter, diameter)
        present()
    }

    fun showBrightness(percent: Int) = showLevel(percent, R.drawable.msr_light_mode)

    fun showVolume(percent: Int) = showLevel(percent, when {
        percent <= 0 -> R.drawable.msr_volume_off
        percent < 60 -> R.drawable.msr_volume_down
        else -> R.drawable.msr_volume_up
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
            val side = if (mode == Mode.PAUSE) (24f * resources.displayMetrics.density).roundToInt() else (1.2f * unit).roundToInt()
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
        if (exiting) {
            backdrop?.startFeedback(mode == Mode.PAUSE)
            enter()
        }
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
        glass.alpha = when {
            video.shader == null -> 255
            mode == Mode.PAUSE -> 175
            else -> 210
        }
        canvas.drawRoundRect(0f, 0f, w, h, r, r, glass)
        canvas.drawRoundRect(inset, inset, w - inset, h - inset, r, r, rim)
        val scale = min(1f, min(w / bodyWidth, h / bodyHeight))
        canvas.translate(w / 2, r)
        canvas.scale(scale, scale)
        val y = if (mode == Mode.LEVEL) -0.34f * unit else 0f
        when (mode) {
            Mode.SEEK -> drawSeek(canvas)
            Mode.PAUSE -> icon?.let { glyph ->
                canvas.withTranslation(-glyph.bounds.width() / 2f, -glyph.bounds.height() / 2f) { glyph.draw(this) }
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

    private fun drawSeek(canvas: Canvas) {
        val row = (if (showTrack) 0.89f else 0.64f) * unit
        canvas.drawText(timeRow, 0f, seekBaseline - row, seekText)
        canvas.drawText(jump, 0f, seekBaseline + row, seekText)
        if (!showTrack) return

        val half = bodyWidth / 2 - seekInset
        val y = 0.18f * unit
        val radius = 0.105f * unit
        bar.color = 0x45FFFFFF
        canvas.drawRoundRect(-half, y - radius, half, y + radius, radius, radius, bar)
        if (fraction > 0f) {
            bar.color = seekText.color
            canvas.drawRoundRect(-half, y - radius, half * (2 * fraction - 1), y + radius, radius, radius, bar)
        }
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
        bar.color = 0xFFD4EAFF.toInt()
        bar.strokeWidth = 0.15f * unit
        canvas.drawLine(0f, y - 0.28f * unit, 0f, y + 0.28f * unit, bar)
    }

    private companion object {
        const val SEEK_FEEDBACK_HOLD_MS = 1_200L
        val enterEase = PathInterpolator(0.18f, 0.85f, 0.26f, 1.06f)
        val exitEase = PathInterpolator(0.4f, 0f, 1f, 1f)
    }
}
