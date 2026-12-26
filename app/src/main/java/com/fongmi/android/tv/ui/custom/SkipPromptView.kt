package com.fongmi.android.tv.ui.custom

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.Button
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory
import androidx.media3.ui.PlayerView
import com.fongmi.android.tv.R
import com.fongmi.android.tv.player.skip.SkipSegment.Type
import com.fongmi.android.tv.utils.FontWarmup
import com.google.android.material.shape.MaterialShapes
import kotlin.math.roundToInt

/** A single in-video action. A completed skip is passive and never captures input. */
class SkipPromptView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : AppCompatTextView(context, attrs), PlaybackSpecsBackdrop.Target {
    private var offered: Type? = null
    private var backdrop: PlaybackSpecsBackdrop? = null
    private var heldKey = KeyEvent.KEYCODE_UNKNOWN
    private val timeout = Runnable { dismiss() }
    private val glass = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(0xBA242630.toInt(), 0xD512141C.toInt())).apply {
        cornerRadius = dp(48).toFloat()
        setStroke(maxOf(1, dp(1) / 2), 0x41FFFFFF)
    }

    init {
        gravity = Gravity.CENTER_VERTICAL
        isFocusable = false
        setSingleLine(true)
        includeFontPadding = false
        typeface = FontWarmup.cachedMedium ?: Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.playback_feedback_text))
        setTextColor(Color.WHITE)
        setPaddingRelative(dp(7), dp(6), dp(18), dp(6))
        compoundDrawablePadding = dp(8)
        minHeight = dp(48)
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }

    private fun dp(value: Int) = (resources.displayMetrics.density * value).roundToInt()

    fun showPrompt(type: Type) {
        if (offered == type && isShown) return
        render(type, false)
    }

    fun showSkipped(type: Type) {
        render(type, true)
        postDelayed(timeout, 2_000)
    }

    private fun render(type: Type, done: Boolean) {
        removeCallbacks(timeout)
        animate().withEndAction(null).cancel()
        offered = null
        isPressed = false
        offered = if (done) null else type
        isClickable = !done
        val intro = type == Type.INTRO
        setText(when {
            done -> if (intro) R.string.play_skipped_intro else R.string.play_skipped_credits
            intro -> R.string.play_skip_intro
            else -> R.string.play_skip_credits
        })
        val shape = when {
            done -> MaterialShapes.CIRCLE
            intro -> MaterialShapes.COOKIE_9
            else -> MaterialShapes.PUFFY_DIAMOND
        }
        val badge = MaterialShapes.createShapeDrawable(shape).apply {
            paint.color = if (intro) 0xFFBCEAFF.toInt() else 0xFFDDD1FF.toInt()
        }
        val symbol = if (done) R.drawable.msr_check else R.drawable.msr_skip_next
        val icon = requireNotNull(AppCompatResources.getDrawable(context, symbol)).mutate()
        icon.setTint(0xFF152034.toInt())
        val inset = dp(if (done) 8 else 5)
        val mark = LayerDrawable(arrayOf(badge, icon)).apply {
            setLayerInset(1, inset, inset, inset, inset)
            setBounds(0, 0, dp(34), dp(34))
        }
        setCompoundDrawablesRelative(mark, null, null, null)
        val replacing = isShown
        visibility = VISIBLE
        if (replacing) backdrop?.startFeedback(false)
        val motion = motionEnabled()
        alpha = if (motion && !replacing) 0f else 1f
        scaleX = if (motion) 0.90f else 1f
        scaleY = scaleX
        translationY = if (motion && !replacing) dp(8).toFloat() else 0f
        if (motion) animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
            .setDuration(280).setInterpolator(enter).start()
    }

    fun isOffering() = offered != null && isShown

    // Keep the release paired with its original down even if the overlay vanished mid-press.
    fun consumeConfirm(event: KeyEvent, enabled: Boolean): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            heldKey = KeyEvent.KEYCODE_UNKNOWN
            if (!enabled || !isOffering()) return false
            heldKey = event.keyCode
            isPressed = true
        }
        if (event.keyCode != heldKey) return false
        if (event.action == KeyEvent.ACTION_UP) {
            heldKey = KeyEvent.KEYCODE_UNKNOWN
            val accept = enabled && isPressed && !event.isCanceled
            isPressed = false
            if (accept) performClick()
        }
        return true
    }

    override fun performClick() = isOffering() && super.performClick()

    override fun getAccessibilityClassName(): CharSequence =
        if (isClickable) Button::class.java.name else super.getAccessibilityClassName()

    override fun setPressed(pressed: Boolean) {
        super.setPressed(pressed)
        if (!isOffering() || !motionEnabled()) return
        val scale = if (pressed) 0.94f else 1f
        animate().scaleX(scale).scaleY(scale).setDuration(if (pressed) 90 else 180).setInterpolator(enter).start()
    }

    fun hidePrompt() {
        if (offered != null) dismiss()
    }

    fun clear() {
        visibility = GONE
        stop()
    }

    private fun dismiss() {
        offered = null
        isClickable = false
        isPressed = false
        backdrop?.freeze()
        if (!motionEnabled() || !isShown) clear()
        else animate().alpha(0f).scaleX(0.94f).scaleY(0.94f).translationY(dp(4).toFloat())
            .setDuration(150).setInterpolator(exit).withEndAction { visibility = GONE }.start()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (!isVisible) {
            stop()
            visibility = GONE
        } else if (backdrop == null) {
            val player = rootView.findViewById<View>(R.id.player) as? PlayerView ?: return
            backdrop = PlaybackSpecsBackdrop(this, player).also { it.startFeedback(false) }
        }
    }

    override fun onDetachedFromWindow() {
        clear()
        heldKey = KeyEvent.KEYCODE_UNKNOWN
        super.onDetachedFromWindow()
    }

    private fun stop() {
        offered = null
        isClickable = false
        isPressed = false
        removeCallbacks(timeout)
        animate().withEndAction(null).cancel()
        backdrop?.stop()
        backdrop = null
    }

    override fun isActive() = backdrop != null && isShown

    override fun setBackdrop(bitmap: Bitmap?) {
        background = bitmap?.let {
            RoundedBitmapDrawableFactory.create(resources, it).apply {
                cornerRadius = dp(48).toFloat()
                setFilterBitmap(true)
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        glass.setBounds(0, 0, width, height)
        glass.cornerRadius = height * (if (isPressed) 0.33f else 0.5f)
        glass.draw(canvas)
        super.onDraw(canvas)
    }

    private fun motionEnabled() = Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled()

    private companion object {
        val enter = PathInterpolator(0.18f, 0.85f, 0.26f, 1.09f)
        val exit = PathInterpolator(0.4f, 0f, 1f, 1f)
    }
}
