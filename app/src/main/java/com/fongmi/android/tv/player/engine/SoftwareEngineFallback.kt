package com.fongmi.android.tv.player.engine

/** One automatic MPV attempt per logical playback, shared by timeout and audio recovery. */
class SoftwareEngineFallback {
    private enum class State { AVAILABLE, SOFTWARE, FAILED, BLOCKED }

    private var state = State.AVAILABLE

    fun isActive(): Boolean = state == State.SOFTWARE

    fun requiresPlatformEngine(): Boolean = state == State.FAILED

    fun canAttempt(): Boolean = state == State.AVAILABLE

    fun tryFallback(): Boolean {
        if (!canAttempt()) return false
        state = State.SOFTWARE
        return true
    }

    fun onEngineCreated(isSoftwareEngine: Boolean) {
        if (isActive() && !isSoftwareEngine) state = State.FAILED
    }

    /** A manual choice or platform handoff owns the rest of this playback. */
    fun stopAutomaticFallback() {
        state = State.BLOCKED
    }

    /** Re-preparing, seeking, READY, and rebuilding the same item must retain its budget. */
    fun resetForNewPlayback() {
        state = State.AVAILABLE
    }
}
