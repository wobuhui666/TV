package com.fongmi.android.tv.player.audio

/** Optional player capability. Reading copies a cached snapshot and never calls the decoder. */
interface AudioSpectrumSource {
    fun setSpectrumEnabled(enabled: Boolean)
    fun readSpectrum(bands: FloatArray): Boolean
}
