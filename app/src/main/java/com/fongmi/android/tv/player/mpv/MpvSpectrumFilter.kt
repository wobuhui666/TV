package com.fongmi.android.tv.player.mpv

/** Six logarithmically spaced band energies; only the original channels reach the output. */
internal object MpvSpectrumFilter {
    const val LABEL = "tv-spectrum"
    const val BAND_COUNT = 6
    private val frequencies = intArrayOf(80, 200, 500, 1250, 3150, 8000)
    private val channels = listOf("FL", "FR", "FC", "LFE", "BL", "BR", "FLC", "FRC", "BC", "SL", "SR", "TC", "TFL", "TFC")
    private val sampleFormats = mapOf("u8" to "u8", "s16" to "s16", "s32" to "s32", "float" to "flt",
        "double" to "dbl", "u8p" to "u8p", "s16p" to "s16p", "s32p" to "s32p", "floatp" to "fltp", "doublep" to "dblp")
    private val layouts = mapOf("mono" to 1, "stereo" to 2, "2.1" to 3, "3.0" to 3,
        "4.0" to 4, "quad" to 4, "5.0" to 5, "5.0(side)" to 5,
        "5.1" to 6, "5.1(side)" to 6, "6.1" to 7, "7.1" to 8, "7.1(wide)" to 8)

    @JvmOverloads
    fun graph(layout: String, sampleRate: Int, sampleFormat: String = "double"): String? {
        val count = layouts[layout] ?: return null
        val outputFormat = sampleFormats[sampleFormat] ?: return null
        if (sampleRate !in 8000..192000) return null
        return buildString {
            // Double precision preserves original integer/float PCM through join and pure pan.
            append("[in]aformat=sample_fmts=dblp,asplit=2[original][analysis];")
            append("[analysis]pan=mono|c0<")
            append((0 until count).joinToString("+") { "c$it" })
            append(",asplit=6")
            repeat(BAND_COUNT) { append("[b$it]") }
            append(';')
            repeat(BAND_COUNT) { band ->
                val frequency = frequencies[band] * minOf(8000, sampleRate * 2 / 5) / 8000
                append("[b$band]bandpass=f=$frequency:t=o:w=1.5:precision=f64[bp$band];")
            }
            repeat(BAND_COUNT) { append("[bp$it]") }
            append("[original]join=inputs=7:channel_layout=0x")
            append(((1 shl (count + BAND_COUNT)) - 1).toString(16))
            append(":map=")
            append((0 until BAND_COUNT).map { "$it.0-${channels[it]}" }
                .plus((0 until count).map { "6.$it-${channels[BAND_COUNT + it]}" }).joinToString("|"))
            append(",astats=metadata=1:reset=1:measure_perchannel=RMS_level:measure_overall=none")
            append(",pan=$layout")
            repeat(count) { append("|c$it=c${BAND_COUNT + it}") }
            append(",aformat=sample_fmts=$outputFormat[out]")
        }
    }

    fun level(value: String?): Float {
        val db = value?.toFloatOrNull() ?: return 0f
        if (!db.isFinite()) return 0f
        return ((db + 60f) / 50f).coerceIn(0f, 1f)
    }

    fun supportsOutput(format: String, passthroughCodecs: String): Boolean =
        format in sampleFormats && passthroughCodecs.isBlank()
}
