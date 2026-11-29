package com.fongmi.android.tv.ui.activity

import android.os.Bundle
import androidx.media3.common.MediaMetadata
import androidx.media3.ui.PlayerSeekView
import androidx.media3.ui.PlayerView
import androidx.viewbinding.ViewBinding
import com.fongmi.android.tv.databinding.ActivityCastBinding
import com.fongmi.android.tv.player.PlayerManager
import com.fongmi.android.tv.player.media.PlaySpec
import com.fongmi.android.tv.service.PlaybackService

/** Runs the production binding and surface lifecycle with an instrumentation-owned local file. */
class PlaybackRetentionPreviewActivity : PlaybackActivity() {
    private lateinit var views: ActivityCastBinding
    private val navigation = object : PlaybackService.NavigationCallback {}
    var restored = false
        private set
    var ready = false
        private set

    override fun getBinding(): ViewBinding {
        views = ActivityCastBinding.inflate(layoutInflater)
        return views
    }

    override fun getPlaybackKey(): String = intent.getStringExtra("key") ?: "retention-fixture"
    override fun getNavigationCallback() = navigation
    override fun getPlayerView(): PlayerView = views.player
    override fun getSeekView(): PlayerSeekView = views.control.seek
    override fun customWall() = false

    override fun initView(savedInstanceState: Bundle?) {
        current = this
        super.initView(savedInstanceState)
    }

    override fun onServiceConnected() {
        restored = isRestoringPlayback
        if (!restored) {
            starts++
            claimLocalPlayback()
            player().start(PlaySpec.from(getPlaybackKey(), intent.getStringExtra("uri"), null,
                MediaMetadata.Builder().setTitle("Playback retention fixture").build()), 10_000, 0)
        }
        ready = true
    }

    fun manager(): PlayerManager = player()
    fun playbackService(): PlaybackService = service()
    fun surfacePlayer() = views.player.player

    override fun onDestroy() {
        if (current === this) current = null
        super.onDestroy()
    }

    companion object {
        @JvmField var current: PlaybackRetentionPreviewActivity? = null
        @JvmField var starts = 0
    }
}
