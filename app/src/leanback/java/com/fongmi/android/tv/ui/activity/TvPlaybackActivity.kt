package com.fongmi.android.tv.ui.activity

import android.graphics.Color
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.Lifecycle
import androidx.media3.common.Player
import com.fongmi.android.tv.R
import com.fongmi.android.tv.setting.PauseScreensaver
import com.fongmi.android.tv.utils.PlaybackKeyEvents

abstract class TvPlaybackActivity : PlaybackActivity() {
    private var screen = PlaybackScreen.IDLE
    private var delayMs = 0L
    private var resumed = false
    private var cover: View? = null
    private var wakeKey: Int? = null
    private var wakeTouch = false
    private val playbackKeys = PlaybackKeyEvents()

    private val back = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() = resetPauseScreensaver()
    }

    private val showScreensaver = Runnable {
        if (!canShowScreensaver() || !isNativePlaybackCurrent || cover != null) return@Runnable
        val view = View(this).apply {
            id = R.id.pause_screensaver
            setBackgroundColor(Color.BLACK)
        }
        addContentView(view, ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        cover = view
        onBackPressedDispatcher.addCallback(this, back)
    }

    override fun updatePlaybackScreen(current: Player?) {
        val state = if (current == null || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            PlaybackScreen.IDLE
        } else {
            PlaybackScreen.from(current.playbackState, current.playWhenReady, current.playbackSuppressionReason)
        }
        if (screen == state) return
        screen = state
        if (state == PlaybackScreen.PLAYING) window.addFlags(FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(FLAG_KEEP_SCREEN_ON)
        resetPauseScreensaver()
    }

    // Use one controller snapshot for the key event and subsequent overlay updates.
    protected fun isPausedForInfo(): Boolean {
        val current = controller() ?: return false
        return current.playbackState == Player.STATE_READY && !current.playWhenReady && isNativePlaybackCurrent
    }

    protected open fun supportsPauseScreensaver() = true

    private fun canShowScreensaver() = screen == PlaybackScreen.PAUSED && delayMs > 0 &&
        resumed && hasWindowFocus() && supportsPauseScreensaver()

    protected fun resetPauseScreensaver() {
        window.decorView.removeCallbacks(showScreensaver)
        cover?.let {
            back.remove()
            (it.parent as ViewGroup).removeView(it)
            cover = null
        }
        if (canShowScreensaver()) window.decorView.postDelayed(showScreensaver, delayMs)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        delayMs = PauseScreensaver.get().delayMs
        resetPauseScreensaver()
    }

    override fun onPause() {
        resumed = false
        resetPauseScreensaver()
        super.onPause()
    }

    override fun onStop() {
        updatePlaybackScreen(null)
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) playbackKeys.reset()
        resetPauseScreensaver()
    }

    // Consume the entire waking press, including repeats and the release handled by TV controls.
    final override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (wakeKey == event.keyCode) {
            val freshDown = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
            if (freshDown || event.action == KeyEvent.ACTION_UP) wakeKey = null
            if (!freshDown) return true
        }
        val waking = cover != null
        if (waking || canShowScreensaver()) resetPauseScreensaver()
        if (!waking) return dispatchPlaybackKeyEvent(playbackKeys.pairRelease(event))
        if (event.action == KeyEvent.ACTION_DOWN) wakeKey = event.keyCode
        return true
    }

    protected open fun dispatchPlaybackKeyEvent(event: KeyEvent) = super.dispatchKeyEvent(event)

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) wakeTouch = cover != null
        if (wakeTouch || canShowScreensaver()) resetPauseScreensaver()
        if (!wakeTouch) return super.dispatchTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) wakeTouch = false
        return true
    }
}

internal enum class PlaybackScreen {
    IDLE, PLAYING, PAUSED;

    companion object {
        fun from(state: Int, playWhenReady: Boolean, suppression: Int): PlaybackScreen = when {
            state != Player.STATE_READY && state != Player.STATE_BUFFERING -> IDLE
            !playWhenReady -> PAUSED
            suppression != Player.PLAYBACK_SUPPRESSION_REASON_NONE -> IDLE
            else -> PLAYING
        }
    }
}
