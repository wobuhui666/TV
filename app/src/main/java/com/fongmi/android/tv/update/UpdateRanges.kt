package com.fongmi.android.tv.update

import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.BlockingQueue
import java.util.concurrent.TimeUnit

/**
 * The download thread owns the file and all offsets. OkHttp workers hand it bounded
 * blocks. Cancelling a slow request invalidates its queued blocks, including late EOFs.
 */
internal class UpdateRanges(
    private val client: OkHttpClient,
    private val size: Long,
    private val ready: BlockingQueue<Request>
) {
    fun interface Listener {
        @Throws(IOException::class)
        fun update(bytes: Long, connections: Int, host: String)
    }

    private class Part(var next: Long, var end: Long) {
        val left get() = end - next
        var transfer: Transfer? = null
    }

    private class Transfer(val call: Call, val part: Part, val start: Long, val since: Long) {
        val request = call.request()
        // An idle worker may later take the tail. Validate against the original HTTP request.
        val requestedEnd = part.end
        fun average(time: Long) = rate(part.next - start, time - since)
        var sampledAt = since
        var sampledBytes = start
    }

    private class Block(val transfer: Transfer, val data: ByteArray?)

    private val parts = List(PARALLELISM) { Part(size * it / PARALLELISM, size * (it + 1) / PARALLELISM) }
    private val queue = ArrayBlockingQueue<Block>(12)
    private val idle = mutableMapOf<Request, Long>()
    private val retired = ArrayDeque<Request>()
    private var downloaded = 0L

    @Throws(IOException::class)
    fun download(file: File, listener: Listener) {
        try {
            RandomAccessFile(file, "rw").use { output ->
                output.setLength(0)
                val started = now()
                var nextCheck = started
                while (downloaded < size) {
                    val time = now()
                    if (time - started >= 600_000) throw RangeFailure("Update ranges timed out")
                    if (time >= nextCheck) {
                        schedule(time)
                        val active = parts.mapNotNull { it.transfer }
                        if (active.isEmpty()) {
                            // A fast prefix can be followed by an immediate 403/416.
                            // Give other in-flight probes a chance before restarting a full GET.
                            val request = ready.poll(750, TimeUnit.MILLISECONDS)
                                ?: throw RangeFailure("No usable update ranges")
                            start(parts.first { it.left > 0 }, request, now())
                            continue
                        }
                        listener.update(downloaded, active.size, active.first().request.url.host)
                        nextCheck = time + 150
                    }
                    val block = queue.poll(150, TimeUnit.MILLISECONDS) ?: continue
                    val transfer = block.transfer
                    val part = transfer.part
                    if (part.transfer !== transfer) continue
                    if (block.data != null) {
                        val count = minOf(part.left, block.data.size.toLong()).toInt()
                        output.seek(part.next)
                        output.write(block.data, 0, count)
                        part.next += count
                        downloaded += count
                        if (part.left > 0) continue
                        if (part.end < transfer.requestedEnd) transfer.call.cancel()
                        idle[transfer.request] = transfer.average(now())
                    }
                    // Failed requests leave their confirmed prefix in place for another source.
                    part.transfer = null
                    nextCheck = 0
                }
                output.fd.sync()
            }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException("Update interrupted")
        } catch (e: IOException) {
            if (e is RangeFailure || e is InterruptedIOException) throw e
            throw UpdateDownloader.LocalFileException("Cannot save update ranges", e)
        } finally {
            parts.forEach { it.transfer?.call?.cancel() }
        }
    }

    private fun schedule(time: Long) {
        for (part in parts) {
            if (part.next == part.end) continue
            val current = part.transfer
            val best = idle.maxByOrNull { it.value }
            val request = if (current == null) {
                best?.key ?: ready.poll() ?: retired.removeFirstOrNull() ?: continue
            } else {
                val elapsed = time - current.sampledAt
                if (elapsed < 1_500) continue
                val speed = rate(part.next - current.sampledBytes, elapsed)
                val sampled = elapsed >= 3_000
                if (sampled) {
                    current.sampledAt = time
                    current.sampledBytes = part.next
                }
                // Switch earlier only for a proven faster source. Leave the last two seconds alone.
                if (part.left <= speed * 2) continue
                val replacement = when {
                    best != null && best.value > speed * 3 / 2 -> best.key
                    sampled && speed < 768 * 1024 -> ready.poll() ?: continue
                    else -> continue
                }
                current.call.cancel()
                retired.addLast(current.request)
                replacement
            }
            start(part, request, time)
        }

        // Give a proven free connection work from the longest unfinished range.
        // Keep the original stream open until it reaches the new boundary.
        for (free in parts) {
            if (free.left > 0) continue
            val best = idle.maxByOrNull { it.value } ?: break
            val busy = parts.filter { it.transfer != null }.maxByOrNull { it.left } ?: break
            val speed = busy.transfer?.average(time) ?: break
            if (busy.left < maxOf(6L * 1024 * 1024, speed * 5) || best.value * 2 < speed) break
            val share = (busy.left.toDouble() * best.value / (speed + best.value).coerceAtLeast(1)).toLong()
                .coerceIn(busy.left / 3, busy.left * 3 / 4)
            free.end = busy.end
            busy.end -= share
            free.next = busy.end
            start(free, best.key, time)
        }
    }

    private fun start(part: Part, request: Request, time: Long) {
        idle.remove(request)
        val call = client.newCall(request.newBuilder()
            .header("Range", "bytes=${part.next}-${part.end - 1}").build())
        val transfer = Transfer(call, part, part.next, time)
        part.transfer = transfer
        call.enqueue(Reader(transfer))
    }

    private inner class Reader(private val transfer: Transfer) : Callback {
        override fun onFailure(call: Call, e: IOException) = send(null)

        override fun onResponse(call: Call, response: Response) {
            try {
                response.use {
                    val end = transfer.requestedEnd
                    val range = "bytes ${transfer.start}-${end - 1}/$size"
                    if (it.code != 206 || !range.equals(it.header("Content-Range"), true)) {
                        throw IOException("Unexpected update range")
                    }
                    var left = end - transfer.start
                    val source = UpdateDownloader.checkedBody(it, left).source()
                    while (left > 0 && !call.isCanceled()) {
                        val bytes = source.readByteArray(minOf(left, 32L * 1024))
                        left -= bytes.size
                        // Do not commit the final block until the response ends exactly here.
                        if (left == 0L && !source.exhausted()) throw IOException("Oversized update range")
                        send(bytes)
                    }
                }
            } catch (e: IOException) {
                onFailure(call, e)
            }
        }

        private fun send(data: ByteArray?) {
            val block = Block(transfer, data)
            try {
                while (!transfer.call.isCanceled()) {
                    if (queue.offer(block, 150, TimeUnit.MILLISECONDS)) return
                }
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    private class RangeFailure(message: String) : IOException(message)

    private companion object {
        const val PARALLELISM = 3
        fun now() = TimeUnit.NANOSECONDS.toMillis(System.nanoTime())
        fun rate(bytes: Long, millis: Long) = bytes * 1000 / maxOf(1L, millis)
    }
}
