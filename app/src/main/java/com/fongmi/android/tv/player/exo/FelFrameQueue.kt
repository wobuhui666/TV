package com.fongmi.android.tv.player.exo

/** Match decoder outputs by PTS, in BL display order. All indices refer to codec-owned buffers. */
internal class FelFrameQueue {
    data class Buffer(val index: Int, val ptsUs: Long, val size: Int, val flags: Int)
    data class Frame(val base: Buffer, val enhancement: Buffer)

    private val pending = mutableSetOf<Long>()
    private var firstPtsUs: Long? = null
    private var base: Buffer? = null
    private val enhancements = mutableMapOf<Long, Buffer>()
    private var baseEnded = false
    private var enhancementEnded = false
    private var current: Frame? = null
    private var blockedSinceMs: Long? = null

    var inputEnded = false
        private set

    val canFeed get() = !inputEnded && pending.size < MAX_PENDING
    val needBase get() = !baseEnded && base == null
    val needEnhancement get() = !enhancementEnded && enhancements.size < MAX_ENHANCEMENTS &&
        base?.let { it.ptsUs in enhancements } != true

    fun queued(ptsUs: Long?, eos: Boolean, decodeOnly: Boolean = false) {
        check(canFeed)
        if (firstPtsUs == null) firstPtsUs = ptsUs
        if (ptsUs != null && !decodeOnly) check(pending.add(ptsUs)) { "Duplicate FEL input timestamp" }
        inputEnded = eos
        blockedSinceMs = null
    }

    fun baseOutput(output: Buffer?, eos: Boolean) {
        check(needBase && (!eos || inputEnded))
        if (output != null) check(output.ptsUs in pending) { "Unexpected FEL base timestamp" }
        base = output
        baseEnded = eos
    }

    fun enhancementOutput(output: Buffer?, eos: Boolean) {
        check(needEnhancement && (!eos || inputEnded))
        if (output != null) {
            check(output.ptsUs in pending && output.ptsUs !in enhancements) { "Unexpected FEL enhancement timestamp" }
            enhancements[output.ptsUs] = output
        }
        enhancementEnded = eos
    }

    fun acquire(): Frame? {
        check(current == null)
        val first = base ?: run {
            check(!baseEnded || enhancements.isEmpty()) { "Missing FEL base output" }
            return null
        }
        val second = enhancements.remove(first.ptsUs) ?: run {
            check(needEnhancement) { "Missing FEL enhancement output" }
            return null
        }
        base = null
        return Frame(first, second).also { current = it }
    }

    fun release(index: Int): Frame {
        val frame = checkNotNull(current)
        check(frame.base.index == index)
        pending.remove(frame.base.ptsUs)
        current = null
        blockedSinceMs = null
        return frame
    }

    fun finished(discard: (Long) -> Unit): Boolean {
        if (!baseEnded || !enhancementEnded || current != null || base != null) return false
        // When starting at a CRA picture, both decoders may suppress the leading RASL pictures.
        // Only tolerate those earlier PTS if neither decoder returned a picture for them.
        check(enhancements.isEmpty() && pending.all { it < checkNotNull(firstPtsUs) }) {
            "Incomplete FEL output at EOS"
        }
        pending.forEach(discard)
        pending.clear()
        return true
    }

    // Only time blocked codec operations. The renderer may hold a frame indefinitely while paused,
    // just as the source may keep a writable input index while waiting for the network.
    fun blocked(nowMs: Long) {
        if (current != null) return
        val start = blockedSinceMs ?: nowMs.also { blockedSinceMs = it }
        check(nowMs - start < MAX_WAIT_MS) { "FEL decoder stalled" }
    }

    private companion object {
        const val MAX_PENDING = 40
        const val MAX_ENHANCEMENTS = 6
        const val MAX_WAIT_MS = 2_000L
    }
}
