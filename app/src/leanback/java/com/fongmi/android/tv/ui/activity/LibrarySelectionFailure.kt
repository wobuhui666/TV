package com.fongmi.android.tv.ui.activity

import androidx.annotation.StringRes
import androidx.media3.common.PlaybackException
import com.fongmi.android.tv.R
import com.fongmi.android.tv.utils.CookieExpiry
import java.net.SocketTimeoutException
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeoutException
import java.util.function.IntFunction

/** One explicit play action, including any automatic attempts on other sources. */
internal class LibrarySelectionFailure {
    private var playback = 0
    private var request = 0
    private var unmatched = false

    fun reset() {
        playback = 0
        request = 0
        unmatched = false
    }

    fun playbackFailed(@StringRes message: Int) {
        if (playback == 0) playback = knownPlaybackMessage(message)
    }

    fun requestFailed(problem: Throwable) {
        if (problem is CancellationException || problem is InterruptedException) return
        if (isTimeout(problem)) request = R.string.library_resource_timeout
        else if (request == 0) request = R.string.library_resource_error
    }

    fun noMatchingFile() { unmatched = true }

    /** A selected source starts a new lookup phase if playback later fails. */
    fun selectionSucceeded() {
        request = 0
        unmatched = false
    }

    @StringRes
    fun firstPlaybackMessage(): Int = playback

    /** Request failures are distinct from a successfully loaded, unmatched episode list. */
    @StringRes
    fun selectionMessage(expired: Boolean, searchError: Boolean, movie: Boolean): Int = when {
        expired || request == R.string.library_resource_timeout -> R.string.library_resource_timeout
        searchError || request != 0 -> R.string.library_resource_error
        unmatched -> if (movie) R.string.library_choose_version else R.string.library_episode_missing
        else -> R.string.library_sources_exhausted
    }

    private fun isTimeout(problem: Throwable): Boolean {
        val visited = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
        var cause: Throwable? = problem
        while (cause != null && visited.add(cause)) {
            if (cause is TimeoutException || cause is SocketTimeoutException) return true
            cause = cause.cause
        }
        return false
    }

    companion object {
        @JvmStatic
        @StringRes
        fun knownPlaybackMessage(@StringRes message: Int): Int = when (message) {
            R.string.error_play_timeout, R.string.error_play_url, R.string.error_play_parse,
            R.string.error_play_flag, R.string.error_play_drm, R.string.error_episode_not_found,
            R.string.error_play_quark_cookie_expired, R.string.library_decode_failed, R.string.library_playback_failed -> message
            else -> R.string.library_playback_failed
        }

        // Player and site exceptions may contain signed URLs. Return only local, fixed messages.
        @JvmStatic
        @StringRes
        fun playbackMessage(message: String?, code: Int, text: IntFunction<String>): Int {
            if (!message.isNullOrEmpty()) {
                if (CookieExpiry.isQuark(message)) return R.string.error_play_quark_cookie_expired
                for (id in intArrayOf(R.string.error_play_timeout, R.string.error_play_url, R.string.error_play_parse,
                    R.string.error_play_flag, R.string.error_play_drm, R.string.error_episode_not_found)) {
                    if (message == text.apply(id)) return id
                }
            }
            return when (code) {
                PlaybackException.ERROR_CODE_TIMEOUT, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> R.string.error_play_timeout
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> R.string.error_play_url
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, PlaybackException.ERROR_CODE_DECODING_FAILED,
                PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
                PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> R.string.library_decode_failed
                else -> R.string.library_playback_failed
            }
        }
    }
}
