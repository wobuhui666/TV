package com.fongmi.android.tv.player.audio

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AlwaveAnalyzerTest {
    @Test fun shouldMatchPinnedUpstreamPcmAnalyzerAcrossRatesResetsAndTransients() {
        val reference = JSONObject(requireNotNull(javaClass.getResourceAsStream("/alwave/analysis-vectors.json"))
            .bufferedReader().use { it.readText() }).getJSONArray("cases")
        val window = FloatArray(AlwaveAnalyzer.SIZE)
        val output = FloatArray(6)
        for (c in 0 until reference.length()) {
            val case = reference.getJSONObject(c)
            val analyzer = AlwaveAnalyzer(case.getInt("sampleRate"))
            window.fill(0f)
            val frames = case.getJSONArray("frames")
            for (f in 0 until frames.length()) {
                val frame = frames.getJSONObject(f)
                if (frame.getBoolean("reset")) { analyzer.reset(); window.fill(0f) }
                val pcm = frame.getJSONArray("pcm")
                window.copyInto(window, 0, pcm.length())
                repeat(pcm.length()) { window[window.size - pcm.length() + it] = pcm.getDouble(it).toFloat() }
                analyzer.analyze(window, frame.getDouble("dt"), output)
                repeat(6) { band -> assertEquals("rate=${case.getInt("sampleRate")} frame=$f band=$band",
                    frame.getJSONArray("output").getDouble(band), output[band].toDouble(), 2e-6) }
            }
        }
    }

    @Test fun shouldReturnFiniteSilenceAfterReset() {
        val analyzer = AlwaveAnalyzer(48000)
        val values = FloatArray(6)
        analyzer.analyze(FloatArray(2048) { 1f }, 0.05, values)
        analyzer.reset()
        analyzer.analyze(FloatArray(2048), 0.05, values)
        assertArrayEquals(FloatArray(6), values, 0f)
    }
}
