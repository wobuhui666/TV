package com.fongmi.android.tv.player.exo

import android.media.Image
import android.view.Surface
import androidx.annotation.Keep
import com.github.catvod.crawler.diagnostics.DiagnosticLog
import java.nio.ByteBuffer

/** All native operations are serialized by the playback thread that owns the adapter. */
@Keep
internal class FelNative(width: Int, height: Int, private val hdr: Boolean, combined: Boolean = false) {
    private var handle = run {
        check(available) { "FEL library unavailable" }
        nativeCreate(width, height, combined).also { check(it != 0L) { "FEL parser unavailable" } }
    }
    private var enhancement = ByteBuffer.allocateDirect(0)
    private var rendered = 0L

    fun setSurface(surface: Surface?) {
        check(nativeSurface(handle, surface, hdr)) { "FEL output surface unavailable" }
    }

    /** Submit a complete Annex B access unit. The EL view is valid until the next split. */
    fun split(input: ByteBuffer, offset: Int, size: Int, ptsUs: Long): ByteBuffer {
        check(input.isDirect && !input.isReadOnly && offset >= 0 && size in 1..MAX_INPUT &&
            offset <= input.limit() - size) { "Invalid FEL sample bounds" }
        if (size > enhancement.capacity()) {
            // Reuse storage for the independent enhancement access unit.
            enhancement = ByteBuffer.allocateDirect(Integer.highestOneBit(size - 1).coerceAtLeast(1) * 2)
        }
        val sizes = nativeSplit(handle, input, offset, size, ptsUs, enhancement)
        check(sizes != 0L) { "Missing or invalid FEL layer or RPU" }
        input.limit(offset + (sizes ushr 32).toInt()).position(offset)
        return enhancement.asReadOnlyBuffer().apply { limit(sizes.toInt()) }
    }

    class P010(
        val y: ByteBuffer, val u: ByteBuffer, val v: ByteBuffer,
        val width: Int, val height: Int, val yStride: Int, val uvStride: Int
    ) {
        companion object {
            fun from(image: Image): P010 {
                val crop = image.cropRect
                check(crop.left >= 0 && crop.top >= 0 && crop.right <= image.width && crop.bottom <= image.height &&
                    !crop.isEmpty && (crop.left or crop.top or crop.width() or crop.height()) and 1 == 0)
                val (y, u, v) = image.planes
                check(y.pixelStride == 2 && u.pixelStride == 4 && v.pixelStride == 4 && u.rowStride == v.rowStride)
                fun view(plane: Image.Plane, row: Int): ByteBuffer {
                    val data = plane.buffer.duplicate()
                    val offset = row.toLong() * plane.rowStride + crop.left * 2L
                    check(offset >= 0 && offset < data.remaining())
                    data.position(data.position() + offset.toInt())
                    return data.slice()
                }
                return P010(view(y, crop.top), view(u, crop.top / 2), view(v, crop.top / 2),
                    crop.width(), crop.height(), y.rowStride, u.rowStride)
            }
        }
    }

    fun draw(base: Image, enhancement: Image, ptsUs: Long, releaseNs: Long) =
        draw(P010.from(base), P010.from(enhancement), ptsUs, releaseNs)

    fun draw(base: P010, el: P010, ptsUs: Long, releaseNs: Long) {
        check(nativeDraw(handle, ptsUs, releaseNs,
            base.y, base.u, base.v, base.width, base.height, base.yStride, base.uvStride,
            el.y, el.u, el.v, el.width, el.height, el.yStride, el.uvStride)) { "FEL GPU composition failed" }
        if (++rendered == 1L) DiagnosticLog.record("exo-video", "FEL GPU first frame " +
            "BL=${base.width}x${base.height} EL=${el.width}x${el.height}")
    }

    fun discard(ptsUs: Long) = nativeDiscard(handle, ptsUs)
    fun flush() = nativeFlush(handle)

    fun release() {
        if (handle == 0L) return
        nativeRelease(handle)
        handle = 0L
        if (rendered > 0L) DiagnosticLog.record("exo-video", "FEL GPU rendered=$rendered")
    }

    private external fun nativeCreate(width: Int, height: Int, combined: Boolean): Long
    private external fun nativeSurface(handle: Long, surface: Surface?, hdr: Boolean): Boolean
    private external fun nativeSplit(handle: Long, input: ByteBuffer, offset: Int, size: Int,
                                    ptsUs: Long, enhancement: ByteBuffer): Long
    private external fun nativeDraw(handle: Long, ptsUs: Long, releaseNs: Long,
                                   by: ByteBuffer, bu: ByteBuffer, bv: ByteBuffer,
                                   bw: Int, bh: Int, byStride: Int, buvStride: Int,
                                   ey: ByteBuffer, eu: ByteBuffer, ev: ByteBuffer,
                                   ew: Int, eh: Int, eyStride: Int, euvStride: Int): Boolean
    private external fun nativeDiscard(handle: Long, ptsUs: Long)
    private external fun nativeFlush(handle: Long)
    private external fun nativeRelease(handle: Long)

    companion object {
        private const val MAX_INPUT = 32 * 1024 * 1024
        private val available by lazy {
            try {
                System.loadLibrary("dovi_fel")
                true
            } catch (_: UnsatisfiedLinkError) {
                false
            }
        }

        fun retainBase(data: ByteBuffer, keepRpu: Boolean) {
            if (!available || !data.isDirect || data.isReadOnly || data.position() != 0) return
            val size = nativeRetainBase(data, data.limit(), keepRpu)
            if (size > 0) data.limit(size)
        }

        @JvmStatic private external fun nativeRetainBase(data: ByteBuffer, size: Int, keepRpu: Boolean): Int
    }
}
