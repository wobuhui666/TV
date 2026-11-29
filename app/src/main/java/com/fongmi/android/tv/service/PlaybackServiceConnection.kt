package com.fongmi.android.tv.service

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import androidx.lifecycle.AndroidViewModel

/** The application owns the binding; the current activity only owns its UI callbacks. */
class PlaybackServiceConnection(application: Application) : AndroidViewModel(application), ServiceConnection {
    private var listener: ServiceConnection? = null
    private var connection: Pair<ComponentName, IBinder>? = null
    private var bound = false
    private var retainedKey: String? = null
    private var retainedRequest = -1L

    fun attach(listener: ServiceConnection) {
        this.listener = listener
        val current = connection
        if (current != null) {
            listener.onServiceConnected(current.first, current.second)
        } else if (!bound) {
            val app = getApplication<Application>()
            app.startService(Intent(app, PlaybackService::class.java))
            bound = app.bindService(Intent(app, PlaybackService::class.java)
                .setAction(PlaybackService.LOCAL_BIND_ACTION), this, Context.BIND_AUTO_CREATE)
        }
    }

    fun retainPlayback(key: String?, request: Long) {
        retainedKey = key
        retainedRequest = request
    }

    fun takePlaybackRequest(key: String?): Long {
        // Live/cast pages recover their key from the player; the service also
        // validates the request generation before permitting restoration.
        val request = if (key == null || key == retainedKey) retainedRequest else -1L
        retainedKey = null
        retainedRequest = -1L
        return request
    }

    fun detach(listener: ServiceConnection) {
        if (this.listener === listener) this.listener = null
    }

    override fun onServiceConnected(name: ComponentName, binder: IBinder) {
        connection = name to binder
        listener?.onServiceConnected(name, binder)
    }

    override fun onServiceDisconnected(name: ComponentName) {
        connection = null
        retainedKey = null
        retainedRequest = -1L
        listener?.onServiceDisconnected(name)
    }

    override fun onCleared() {
        listener = null
        connection = null
        if (bound) {
            getApplication<Application>().unbindService(this)
            bound = false
        }
    }
}
