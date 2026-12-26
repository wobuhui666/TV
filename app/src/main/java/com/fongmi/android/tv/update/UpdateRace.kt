package com.fongmi.android.tv.update

import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.io.Closeable
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.LinkedBlockingQueue

/** One consumer takes validated results in completion order. OkHttp owns the I/O threads. */
internal class UpdateRace<T : Any> : Closeable {
    fun interface Reader<T> {
        @Throws(IOException::class)
        fun read(response: Response): T
    }

    private val calls = mutableListOf<Call>()
    private val results = LinkedBlockingQueue<Result<T>>()
    private var remaining = 0
    @Volatile private var closed = false

    @Synchronized
    fun submit(call: Call, reader: Reader<T>) {
        if (closed) return
        calls.add(call)
        remaining++
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                results.offer(Result.failure(e))
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    results.offer(Result.success(response.use { reader.read(it) }))
                } catch (e: Exception) {
                    results.offer(Result.failure(e))
                }
            }
        })
    }

    @Throws(InterruptedIOException::class)
    fun next(): T? {
        while (remaining > 0 && !closed) {
            remaining--
            val result = try {
                results.take()
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw InterruptedIOException("Update interrupted")
            }
            result.getOrNull()?.let { return it }
        }
        if (closed) throw InterruptedIOException("Update cancelled")
        return null
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        results.offer(Result.failure(InterruptedIOException()))
        calls.forEach { it.cancel() }
    }
}
