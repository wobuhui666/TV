package com.fongmi.android.tv.ui.activity

import androidx.media3.common.PlaybackException
import com.fongmi.android.tv.R
import com.fongmi.android.tv.bean.Result
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.SocketTimeoutException
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeoutException

class LibrarySelectionFailureTest {
    @Test
    fun shouldOfferOriginalListAfterCompletedEpisodeMismatch() {
        val failure = LibrarySelectionFailure()
        failure.noMatchingFile()
        assertEquals(0, failure.firstPlaybackMessage())
        assertEquals(R.string.library_episode_missing, failure.selectionMessage(false, false, false))
        assertEquals(R.string.library_choose_version, failure.selectionMessage(false, false, true))
    }

    @Test
    fun shouldDistinguishExhaustedCandidatesFromEpisodeMismatch() {
        assertEquals(R.string.library_sources_exhausted, LibrarySelectionFailure().selectionMessage(false, false, false))
    }

    @Test
    fun shouldReportRequestFailureInsteadOfMissingEpisode() {
        val failure = LibrarySelectionFailure()
        failure.noMatchingFile()
        failure.requestFailed(IllegalArgumentException("Empty source detail"))
        assertEquals(R.string.library_resource_error, failure.selectionMessage(false, false, false))
    }

    @Test
    fun shouldReportSelectionDeadlineInsteadOfMissingEpisode() {
        val failure = LibrarySelectionFailure()
        failure.noMatchingFile()
        assertEquals(R.string.library_resource_timeout, failure.selectionMessage(true, false, false))
    }

    @Test
    fun shouldReportDirectAndWrappedRequestTimeouts() {
        for (problem in listOf(TimeoutException(), SocketTimeoutException(), ExecutionException(SocketTimeoutException()))) {
            val failure = LibrarySelectionFailure()
            failure.requestFailed(problem)
            assertEquals(R.string.library_resource_timeout, failure.selectionMessage(false, false, false))
        }
    }

    @Test
    fun shouldKeepRequestTimeoutWhenALaterCandidateFails() {
        val failure = LibrarySelectionFailure()
        failure.requestFailed(TimeoutException())
        failure.requestFailed(IllegalStateException())
        failure.noMatchingFile()
        assertEquals(R.string.library_resource_timeout, failure.selectionMessage(false, false, false))
    }

    @Test
    fun shouldKeepFirstPlaybackReasonThroughCandidateErrorsAndDeadline() {
        val failure = LibrarySelectionFailure()
        failure.playbackFailed(R.string.library_decode_failed)
        failure.requestFailed(IllegalStateException())
        assertEquals(R.string.library_decode_failed, failure.firstPlaybackMessage())
        assertEquals(R.string.library_resource_error, failure.selectionMessage(false, false, false))
        failure.requestFailed(TimeoutException())
        assertEquals(R.string.library_decode_failed, failure.firstPlaybackMessage())
        assertEquals(R.string.library_resource_timeout, failure.selectionMessage(false, false, false))
        assertEquals(R.string.library_resource_timeout, failure.selectionMessage(true, false, false))
    }

    @Test
    fun shouldKeepFirstPlaybackReasonWhenAnotherPlayerAttemptFails() {
        val failure = LibrarySelectionFailure()
        failure.playbackFailed(R.string.error_play_timeout)
        failure.playbackFailed(R.string.library_decode_failed)
        failure.noMatchingFile()
        assertEquals(R.string.error_play_timeout, failure.firstPlaybackMessage())
        assertEquals(R.string.library_episode_missing, failure.selectionMessage(false, false, false))
    }

    @Test
    fun shouldResetPlaybackRequestAndMatchStateForANewAction() {
        val failure = LibrarySelectionFailure()
        failure.playbackFailed(R.string.library_decode_failed)
        failure.requestFailed(TimeoutException())
        failure.noMatchingFile()
        failure.reset()
        assertEquals(0, failure.firstPlaybackMessage())
        assertEquals(R.string.library_sources_exhausted, failure.selectionMessage(false, false, false))
        failure.playbackFailed(R.string.error_play_url)
        assertEquals(R.string.error_play_url, failure.firstPlaybackMessage())
    }

    @Test
    fun shouldClearSelectionErrorsAfterACandidateSucceedsAndKeepFirstPlaybackFailure() {
        val failure = LibrarySelectionFailure()
        failure.playbackFailed(R.string.library_decode_failed)
        failure.requestFailed(TimeoutException())
        failure.noMatchingFile()
        failure.selectionSucceeded()
        assertEquals(R.string.library_decode_failed, failure.firstPlaybackMessage())
        assertEquals(R.string.library_sources_exhausted, failure.selectionMessage(false, false, false))
        failure.playbackFailed(R.string.error_play_timeout)
        assertEquals(R.string.library_decode_failed, failure.firstPlaybackMessage())
    }

    @Test
    fun shouldIgnoreCanceledAndInterruptedRequests() {
        val failure = LibrarySelectionFailure()
        failure.requestFailed(CancellationException())
        failure.requestFailed(InterruptedException())
        failure.noMatchingFile()
        assertEquals(R.string.library_episode_missing, failure.selectionMessage(false, false, false))
    }

    @Test
    fun shouldReportIncompleteSearchInsteadOfMissingEpisode() {
        val failure = LibrarySelectionFailure()
        failure.noMatchingFile()
        assertEquals(R.string.library_resource_error, failure.selectionMessage(false, true, false))
        assertEquals(R.string.library_resource_timeout, failure.selectionMessage(true, true, false))
    }

    @Test
    fun shouldStopInspectingCyclicExceptionCauses() {
        val first = IllegalStateException()
        val second = IllegalStateException()
        first.initCause(second)
        second.initCause(first)
        val failure = LibrarySelectionFailure()
        failure.requestFailed(first)
        assertEquals(R.string.library_resource_error, failure.selectionMessage(false, false, false))
    }

    @Test
    fun shouldKeepFixedPlaybackMessagesWithoutAPlayerErrorCode() {
        for (id in listOf(R.string.error_play_timeout, R.string.error_play_url, R.string.error_episode_not_found,
            R.string.error_play_parse, R.string.error_play_flag, R.string.error_play_drm)) {
            assertEquals(id, LibrarySelectionFailure.playbackMessage("message-$id", 0) { "message-$it" })
        }
    }

    @Test
    fun shouldKeepQuarkCookieExpiryThroughPlayerResultAndAutomaticFallback() {
        val result = Gson().fromJson(
            """{"list":[],"msg":"[quark](saveDir) 夸克 Cookie 已失效，请重新登录","parse":0,"jx":0}""",
            Result::class.java
        )
        val reason = LibrarySelectionFailure.playbackMessage(result.msg, PlaybackException.ERROR_CODE_TIMEOUT) { "message-$it" }
        assertEquals(R.string.error_play_quark_cookie_expired, reason)
        val failure = LibrarySelectionFailure()
        failure.playbackFailed(LibrarySelectionFailure.knownPlaybackMessage(reason))
        failure.selectionSucceeded()
        failure.playbackFailed(R.string.error_play_url)
        assertEquals(R.string.error_play_quark_cookie_expired, failure.firstPlaybackMessage())
    }

    @Test
    fun shouldOnlyAttributeQuarkCookieErrorsToQuark() {
        fun reason(text: String) = LibrarySelectionFailure.playbackMessage(text, 0) { "message-$it" }
        assertEquals(R.string.error_play_quark_cookie_expired, reason("夸克CK失效"))
        assertEquals(R.string.error_play_quark_cookie_expired, reason("[Quark] cOoKiE 已过期 https://example.invalid/?token=private"))
        assertEquals(R.string.library_playback_failed, reason("其他网盘 Cookie 已失效，请重新登录"))
        assertEquals(R.string.library_playback_failed, reason("夸克分享链接已失效"))
    }

    @Test
    fun shouldMapPlaybackErrorCodesToFixedLocalMessages() {
        fun reason(error: Int) = LibrarySelectionFailure.playbackMessage(null, error) { "message-$it" }
        assertEquals(R.string.library_decode_failed, reason(PlaybackException.ERROR_CODE_DECODING_FAILED))
        assertEquals(R.string.library_decode_failed, reason(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED))
        assertEquals(R.string.error_play_url, reason(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS))
        assertEquals(R.string.error_play_url, reason(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
        assertEquals(R.string.error_play_timeout, reason(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT))
        assertEquals(R.string.error_play_timeout, reason(PlaybackException.ERROR_CODE_TIMEOUT))
    }

    @Test
    fun shouldNotForwardArbitraryPlaybackMessages() {
        val privateMessage = "https://example.invalid/fixture?token=private"
        assertEquals(R.string.library_playback_failed, LibrarySelectionFailure.playbackMessage(privateMessage, 0) { "message-$it" })
    }

    @Test
    fun shouldRejectUnknownPlaybackResultResources() {
        for (id in listOf(0, -1, Int.MAX_VALUE, R.string.library_resource_timeout)) {
            assertEquals(R.string.library_playback_failed, LibrarySelectionFailure.knownPlaybackMessage(id))
        }
        for (id in listOf(R.string.library_decode_failed, R.string.error_play_url, R.string.library_playback_failed)) {
            assertEquals(id, LibrarySelectionFailure.knownPlaybackMessage(id))
        }
    }
}
