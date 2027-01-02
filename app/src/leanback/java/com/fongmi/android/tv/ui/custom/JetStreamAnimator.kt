package com.fongmi.android.tv.ui.custom

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Color
import android.os.Build
import android.view.View
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import com.fongmi.android.tv.ui.theme.JetStreamPalette
import java.util.WeakHashMap

object JetStreamAnimator {

    const val FOCUS_DURATION = 120L
    const val PANEL_DURATION = 220L
    const val PAGE_DURATION = 260L
    const val EXIT_DURATION = 160L

    const val FOCUS_SCALE_CARD = 1.04f
    const val FOCUS_SCALE_LIST = 1.04f
    const val FOCUS_SCALE_VIDEO = 1.02f

    private val enterInterpolator = DecelerateInterpolator(1.8f)
    private val exitInterpolator = AccelerateInterpolator(1.2f)
    private val focusInterpolator = PathInterpolator(0.25f, 0.1f, 0.25f, 1f)
    private val focusAnimations = WeakHashMap<View, ValueAnimator>()

    @JvmStatic
    @JvmOverloads
    fun bindFocus(view: View, scale: Float = FOCUS_SCALE_CARD, elevationDp: Int = 12) {
        JetStreamTouch.bindDirectTouch(view)
        view.setOnFocusChangeListener { target, focused ->
            animateFocus(target, focused, scale, elevationDp)
        }
    }

    @JvmStatic
    @JvmOverloads
    fun animateFocus(view: View, focused: Boolean, scale: Float = FOCUS_SCALE_CARD, elevationDp: Int = 12, duration: Long = FOCUS_DURATION) {
        focusAnimations.remove(view)?.cancel()
        view.isSelected = focused
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val shadowColor = if (focused) JetStreamPalette.shadowColor() else Color.TRANSPARENT
            view.outlineAmbientShadowColor = shadowColor
            view.outlineSpotShadowColor = shadowColor
        }
        val targetScale = if (focused) scale else 1f
        val targetElevation = if (focused && elevationDp != 0) dp(view, elevationDp) else 0f
        val startX = view.scaleX
        val startY = view.scaleY
        val startZ = view.translationZ
        if (startX == targetScale && startY == targetScale && startZ == targetElevation) return

        // Reverse from the visible pose and keep all three properties on the same frame.
        val animation = ValueAnimator.ofFloat(0f, 1f).apply {
            interpolator = focusInterpolator
            this.duration = duration
            addUpdateListener {
                val t = it.animatedFraction
                if (startX != targetScale) view.scaleX = startX + (targetScale - startX) * t
                if (startY != targetScale) view.scaleY = startY + (targetScale - startY) * t
                if (startZ != targetElevation) view.translationZ = startZ + (targetElevation - startZ) * t
            }
        }
        animation.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animator: Animator) {
                if (focusAnimations[view] === animation) focusAnimations.remove(view)
            }
        })
        focusAnimations[view] = animation
        animation.start()
    }

    @JvmStatic
    fun reset(view: View) {
        focusAnimations.remove(view)?.cancel()
        view.background?.jumpToCurrentState()
        view.foreground?.jumpToCurrentState()
        view.alpha = 1f
        view.scaleX = 1f
        view.scaleY = 1f
        view.translationX = 0f
        view.translationY = 0f
        view.translationZ = 0f
        view.isSelected = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            view.outlineAmbientShadowColor = Color.TRANSPARENT
            view.outlineSpotShadowColor = Color.TRANSPARENT
        }
    }

    @JvmStatic
    @JvmOverloads
    fun show(view: View, fromXDp: Int = 0, fromYDp: Int = 12, duration: Long = PANEL_DURATION) {
        // Clear the old completion before cancelling: a reversed exit must not set GONE.
        view.animate().setListener(null)
        view.animate().withEndAction(null)
        view.animate().cancel()
        val alreadyVisible = view.visibility == View.VISIBLE
        if (alreadyVisible && view.alpha >= 0.99f && view.translationX == 0f && view.translationY == 0f) return
        if (!alreadyVisible) {
            view.alpha = 0f
            view.translationX = dp(view, fromXDp)
            view.translationY = dp(view, fromYDp)
        }
        view.visibility = View.VISIBLE
        view.animate()
            .alpha(1f)
            .translationX(0f)
            .translationY(0f)
            .setInterpolator(enterInterpolator)
            .setDuration(duration)
            .withEndAction(null)
            .start()
    }

    @JvmStatic
    @JvmOverloads
    fun hide(view: View, toXDp: Int = 0, toYDp: Int = 12, finalVisibility: Int = View.GONE, duration: Long = EXIT_DURATION) {
        if (view.visibility != View.VISIBLE) {
            view.visibility = finalVisibility
            return
        }
        view.animate().setListener(null)
        view.animate().withEndAction(null)
        view.animate().cancel()
        view.animate()
            .alpha(0f)
            .translationX(dp(view, toXDp))
            .translationY(dp(view, toYDp))
            .setInterpolator(exitInterpolator)
            .setDuration(duration)
            .withEndAction {
                view.visibility = finalVisibility
                view.alpha = 1f
                view.translationX = 0f
                view.translationY = 0f
            }
            .start()
    }

    /** The page is already selected; this only softens its first frames, never its input. */
    @JvmStatic
    fun contentChanged(view: View) {
        view.animate().setListener(null)
        view.animate().withEndAction(null)
        view.animate().cancel()
        view.alpha = 0.65f
        view.animate().alpha(1f).setDuration(EXIT_DURATION).setInterpolator(enterInterpolator).start()
    }

    private fun dp(view: View, value: Int): Float {
        return value * view.resources.displayMetrics.density
    }
}
