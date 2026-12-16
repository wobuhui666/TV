package com.fongmi.android.tv.player.exo

import android.net.Uri
import androidx.media3.exoplayer.hls.CmgNativeRuntime
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** One media item's CMG state. Native calls are serialized because the runtime is global. */
internal class CmgSession @JvmOverloads constructor(
    val location: String,
    private val runtime: Runtime = NativeRuntime,
    private val now: () -> Long = System::currentTimeMillis
) {
    interface Runtime {
        fun available(): Boolean
        fun start(location: String, tag: String, clock: Long): Boolean
        fun update(tag: String, clock: Long): Boolean
        fun state(nal: ByteArray): Boolean
        fun video(nal: ByteArray): Int
    }

    fun interface Cancellation {
        @Throws(IOException::class) fun check()
    }

    private val states = mutableMapOf<Int, ByteArray>()
    private var activePid: Int? = null
    private var tag: String? = null
    private var clockOffset = 0L

    fun handles(uri: Uri): Boolean = uri.path?.lowercase(Locale.ROOT)?.endsWith(".ts") == true

    @Throws(IOException::class)
    fun transform(segment: ByteArray, headers: Map<String, List<String>>, canceled: Cancellation): ByteArray {
        synchronized(nativeLock) {
            canceled.check()
            updateClock(headers)
            try {
                return H5eTransform.transformVideoPayloads(segment, MAX_SEGMENT_BYTES) { pid, payload ->
                    convert(pid, payload, canceled)
                }
            } catch (failure: IOException) {
                if (owner === this) owner = null
                activePid = null
                throw failure
            } catch (failure: LinkageError) {
                if (owner === this) owner = null
                activePid = null
                throw IOException("CMG native runtime failed", failure)
            }
        }
    }

    private fun updateClock(headers: Map<String, List<String>>) {
        val date = headers.entries.firstOrNull { it.key.equals("Date", true) }?.value?.firstOrNull() ?: return
        val parser = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US)
        parser.timeZone = TimeZone.getTimeZone("GMT")
        parser.isLenient = false
        val time = try { parser.parse(date)?.time } catch (_: java.text.ParseException) { null } ?: return
        val offset = time - now()
        if (offset in -86_400_000L..86_400_000L) clockOffset = offset
    }

    private fun ensureRuntime(pid: Int) {
        if (!runtime.available()) throw IOException("CMG native runtime is unavailable")
        val clock = now() + clockOffset
        val playerTag = tag ?: clock.toString().also { tag = it }
        if (owner !== this || activePid != pid) {
            owner = null
            if (!runtime.start(location, playerTag, clock)) throw IOException("Unable to initialize CMG session")
            owner = this
            activePid = pid
            // Another item's preload (or another video PID) may have replaced native SPS state.
            states[pid]?.let {
                if (!runtime.update(playerTag, clock) || !runtime.state(it.clone())) {
                    throw IOException("Unable to restore CMG video state")
                }
            }
        }
        if (!runtime.update(playerTag, clock)) throw IOException("Unable to update CMG session")
    }

    private fun convert(pid: Int, payload: ByteArray, canceled: Cancellation): ByteArray {
        var output: ByteArrayOutputStream? = null
        var cursor = 0
        var nal = H5eTransform.nextNal(payload, 0)
        while (nal != null) {
            canceled.check()
            val type = payload[nal.start].toInt() and 31
            var converted: ByteArray? = null
            if (type == 7 && nal.length() >= 3) {
                val marker = payload[nal.start + 2].toInt() and 3
                if (marker == 1 || marker == 2) {
                    ensureRuntime(pid)
                    val original = payload.copyOfRange(nal.start, nal.end)
                    val sps = original.clone()
                    if (!runtime.state(sps)) throw IOException("CMG rejected H.264 state NAL")
                    sps[2] = (sps[2].toInt() and 252).toByte()
                    states[pid] = original
                    converted = sps
                } else if (marker == 0) {
                    states.remove(pid)
                    if (activePid == pid) activePid = null
                } else {
                    throw IOException("Unsupported CMG H.264 state marker")
                }
            } else if ((type == 1 || type == 5) && states.containsKey(pid)) {
                ensureRuntime(pid)
                val slice = payload.copyOfRange(nal.start, nal.end)
                val length = runtime.video(slice)
                if (length <= 0 || length > slice.size) throw IOException("CMG rejected H.264 video NAL")
                converted = if (length == slice.size) slice else slice.copyOf(length)
            }
            if (converted != null) {
                val buffer = output ?: ByteArrayOutputStream(payload.size).also {
                    output = it
                    if (cursor > 0) it.write(payload, 0, cursor)
                }
                buffer.write(payload, cursor, nal.start - cursor)
                buffer.write(converted)
                cursor = nal.end
            } else if (output != null) {
                output!!.write(payload, cursor, nal.end - cursor)
                cursor = nal.end
            }
            nal = H5eTransform.nextNal(payload, nal.end)
        }
        val buffer = output ?: return payload
        if (cursor < payload.size) buffer.write(payload, cursor, payload.size - cursor)
        return buffer.toByteArray()
    }

    private object NativeRuntime : Runtime {
        override fun available() = CmgNativeRuntime.isAvailable()
        override fun start(location: String, tag: String, clock: Long): Boolean {
            CmgNativeRuntime.setClock(clock)
            CmgNativeRuntime.reset()
            CmgNativeRuntime.configureLocation(location)
            return CmgNativeRuntime.configure(tag) && CmgNativeRuntime.initialize()
        }
        override fun update(tag: String, clock: Long): Boolean {
            CmgNativeRuntime.setPlayerTag(tag)
            CmgNativeRuntime.setClock(clock)
            return CmgNativeRuntime.updateSession()
        }
        override fun state(nal: ByteArray) = CmgNativeRuntime.decodeStateNal(nal) != null
        override fun video(nal: ByteArray) = CmgNativeRuntime.decodeVideoNalInPlace(nal, 0, nal.size)
    }

    companion object {
        const val MAX_SEGMENT_BYTES = 64 * 1024 * 1024
        private val nativeLock = Any()
        private var owner: CmgSession? = null
        private const val PAGE = "https://www.yangshipin.cn/tv/home"

        @JvmStatic fun create(uri: Uri?): CmgSession? = locationFor(uri)?.let { CmgSession(it) }

        @JvmStatic fun locationFor(uri: Uri?): String? {
            if (uri == null) return null
            val proxy = uri.toString().startsWith("proxy://")
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            if (!proxy && scheme != "https" && scheme != "http") return null
            val query = if (proxy) uri.toString().substring(8) else uri.encodedQuery.orEmpty()
            val params = parameters(query) ?: return null
            val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
            val ysp = (host == "ysp.cctv.cn" || host.endsWith(".ysp.cctv.cn"))
                && uri.path?.lowercase(Locale.ROOT)?.endsWith(".m3u8") == true
            if (params["cmg"] != "1" && !ysp) return null
            val pid = params["pid"]?.takeIf { it.length in 1..20 && it.all { char -> char in '0'..'9' } }
            return if (pid == null) PAGE else "$PAGE?pid=$pid"
        }

        internal fun parameters(query: String): Map<String, String>? {
            val params = mutableMapOf<String, String>()
            try {
                for (part in query.split('&')) {
                    val pair = part.split('=', limit = 2)
                    val key = URLDecoder.decode(pair[0], "UTF-8")
                    if (key !in params) params[key] = URLDecoder.decode(pair.getOrElse(1) { "" }, "UTF-8")
                }
            } catch (_: IllegalArgumentException) { return null }
            return params
        }
    }
}
