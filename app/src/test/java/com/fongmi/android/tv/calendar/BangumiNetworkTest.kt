package com.fongmi.android.tv.calendar

import com.fongmi.android.tv.api.TmdbLibraryApi
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class BangumiNetworkTest {
    @Test(timeout = 10000) fun shouldFallbackAfterInvalidMirrorBodyWithoutSendingCredentials() {
        val server = MockWebServer()
        val network = OkHttpClient()
        val deliveries = LinkedBlockingQueue<() -> Unit>()
        val client = CalendarRequestClient(network::newCall, { deliveries.add(it) })
        val values = mutableListOf<AiringCalendarPage>()
        val errors = mutableListOf<Exception>()
        val date = LocalDate.of(2026, 11, 29)
        try {
            server.enqueue(MockResponse().setBody("{\"error\":\"bad gateway\"}"))
            server.enqueue(MockResponse().setBody("[]"))
            BangumiNetwork.getFromRoutes(listOf(server.url("/mirror/p1/calendar"), server.url("/official/calendar")), Any(),
                { BangumiCalendarApi.parse(it, date, date) }, object : TmdbLibraryApi.Listener<AiringCalendarPage> {
                    override fun onSuccess(value: AiringCalendarPage) { values.add(value) }
                    override fun onError(error: Exception) { errors.add(error) }
                }, client)
            repeat(2) { deliveries.poll(3, TimeUnit.SECONDS)!!.invoke() }
            assertEquals(1, values.size)
            assertTrue(values.single().items.isEmpty())
            assertTrue(errors.isEmpty())
            repeat(2) {
                val request = server.takeRequest(2, TimeUnit.SECONDS)!!
                assertNull(request.getHeader("Authorization"))
                assertNull(request.getHeader("Cookie"))
            }
        } finally { client.close(); network.dispatcher.executorService.shutdownNow(); network.connectionPool.evictAll(); server.close() }
    }

    @Test(timeout = 10000) fun shouldCancelQueuedFallbackAndPreserveRateLimit() {
        val server = MockWebServer()
        val network = OkHttpClient()
        val deliveries = LinkedBlockingQueue<() -> Unit>()
        val client = CalendarRequestClient(network::newCall, { deliveries.add(it) })
        val errors = mutableListOf<Exception>()
        val callback = object : TmdbLibraryApi.Listener<String> {
            override fun onSuccess(value: String) { fail("Must not succeed") }
            override fun onError(error: Exception) { errors.add(error) }
        }
        try {
            server.enqueue(MockResponse().setResponseCode(502))
            val tag = Any()
            BangumiNetwork.getFromRoutes(listOf(server.url("/mirror"), server.url("/official")), tag, { it }, callback, client)
            val delivery = deliveries.poll(3, TimeUnit.SECONDS)!!
            client.cancel(tag)
            delivery()
            assertEquals(1, server.requestCount)
            assertTrue(errors.isEmpty())
            server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "60"))
            BangumiNetwork.getFromRoutes(listOf(server.url("/mirror2"), server.url("/official")), Any(), { it }, callback, client)
            deliveries.poll(3, TimeUnit.SECONDS)!!.invoke()
            assertEquals(2, server.requestCount)
            assertEquals(429, (errors.single() as CalendarAccountHttpException).status)
        } finally { client.close(); network.dispatcher.executorService.shutdownNow(); network.connectionPool.evictAll(); server.close() }
    }
}
