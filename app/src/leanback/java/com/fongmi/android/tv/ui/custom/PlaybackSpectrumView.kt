package com.fongmi.android.tv.ui.custom

import android.content.Context
import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.view.Choreographer
import android.view.View
import androidx.annotation.ColorInt
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.findViewTreeLifecycleOwner
import com.fongmi.android.tv.player.audio.AudioSpectrumSource
import com.fongmi.android.tv.player.audio.AlwaveCapsules

/** Upstream capsules tinted by the control theme; redraws only this small native View. */
internal class PlaybackSpectrumView(context: Context) : View(context), Choreographer.FrameCallback {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val samples = FloatArray(6)
    private val targets = DoubleArray(6)
    private val frameRect = DoubleArray(5)
    private val capsules = AlwaveCapsules()
    private var source: AudioSpectrumSource? = null
    private var requested = false
    private var active = false
    private var framePending = false
    private var lastFrameNanos = 0L
    private var owner: LifecycleOwner? = null
    private val observer = LifecycleEventObserver { _, _ -> updateActive() }

    init {
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun bind(source: AudioSpectrumSource?, playing: Boolean, @ColorInt color: Int) {
        if (paint.color != color) {
            paint.color = color
            invalidate()
        }
        if (this.source !== source) {
            this.source?.setSpectrumEnabled(false)
            this.source = source
            active = false
            capsules.reset()
            targets.fill(0.0)
        }
        requested = playing && (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ValueAnimator.areAnimatorsEnabled())
        updateActive()
    }

    private fun updateActive() {
        val visible = isAttachedToWindow && isShown && windowVisibility == VISIBLE
            && owner?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == true
        if (!visible) stopFrames()
        val next = requested && visible
        if (active == next) return
        active = next
        source?.setSpectrumEnabled(active)
        if (visible) scheduleFrame()
    }

    override fun doFrame(frameTimeNanos: Long) {
        framePending = false
        val dt = if (lastFrameNanos == 0L) 1.0 / 60.0 else (frameTimeNanos - lastFrameNanos) / 1e9
        lastFrameNanos = frameTimeNanos
        if (active && source?.readSpectrum(samples) == true) {
            repeat(6) { targets[it] = samples[it].toDouble() }
        } else targets.fill(0.0)
        capsules.step(targets, dt, active)
        invalidate()
        if (active || !capsules.isSettled(targets, false)) scheduleFrame()
        else lastFrameNanos = 0L
    }

    private fun scheduleFrame() {
        if (framePending) return
        framePending = true
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun stopFrames() {
        if (framePending) Choreographer.getInstance().removeFrameCallback(this)
        framePending = false
        lastFrameNanos = 0L
        capsules.reset()
        targets.fill(0.0)
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        owner = findViewTreeLifecycleOwner()
        owner?.lifecycle?.addObserver(observer)
        updateActive()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        updateActive()
    }

    override fun onDetachedFromWindow() {
        source?.setSpectrumEnabled(false)
        active = false
        owner?.lifecycle?.removeObserver(observer)
        owner = null
        stopFrames()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        // Scale the whole upstream shape uniformly, including width, spacing and rounded ends.
        val scale = minOf(width / 44.0, height / 36.0)
        if (scale <= 0.0) return
        val offsetX = (width - 44.0 * scale) * 0.5
        val offsetY = (height - 36.0 * scale) * 0.5
        repeat(6) { i ->
            AlwaveCapsules.frame(44.0, 36.0, 6, i, capsules.positions[i], frameRect)
            val left = (offsetX + frameRect[0] * scale).toFloat()
            val top = (offsetY + frameRect[1] * scale).toFloat()
            val right = (offsetX + (frameRect[0] + frameRect[2]) * scale).toFloat()
            val bottom = (offsetY + (frameRect[1] + frameRect[3]) * scale).toFloat()
            val radius = (minOf(frameRect[4], frameRect[2] * 0.5, frameRect[3] * 0.5) * scale).toFloat()
            canvas.drawRoundRect(left, top, right, bottom, radius, radius, paint)
        }
    }
}
