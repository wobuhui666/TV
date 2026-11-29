package com.github.catvod.net;

import com.github.catvod.utils.CallTimeout;

import org.junit.Test;

import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import okhttp3.Dispatcher;
import okhttp3.OkHttpClient;

import static org.junit.Assert.*;

public class NetDeadlineTest {
    @Test public void shouldExpireOrdinaryAndStreamingRequestsWhileQueued() throws Exception {
        for (boolean streaming : new boolean[]{false, true}) {
            try (Fixture fixture = new Fixture()) {
                CompletableFuture<?> request = fixture.request(streaming, 100);
                if (streaming) {
                    ExecutionException failure = assertThrows(ExecutionException.class, () -> request.get(2, TimeUnit.SECONDS));
                    assertTrue(failure.getCause() instanceof SocketTimeoutException);
                } else assertEquals("SocketTimeoutException: Timed out", ((Net.Result) request.get(2, TimeUnit.SECONDS)).error);
                assertEquals("Expired requests must never reach the server", 1, fixture.server.getRequestCount());
                fixture.release.countDown();
                fixture.holder.get(2, TimeUnit.SECONDS);
                assertEquals(200, fixture.net.requestAsync(fixture.server.url("/after").toString(), new NetOptions()).get(2, TimeUnit.SECONDS).code);
                assertEquals("Cancelled queue entries must not be transmitted later", 2, fixture.server.getRequestCount());
            }
        }
    }

    @Test public void shouldKeepZeroDeadlineAndExplicitCancellation() throws Exception {
        for (boolean streaming : new boolean[]{false, true}) {
            try (Fixture fixture = new Fixture()) {
                CompletableFuture<?> unlimited = fixture.request(streaming, 0);
                assertThrows(TimeoutException.class, () -> unlimited.get(200, TimeUnit.MILLISECONDS));
                CompletableFuture<?> cancelled = fixture.request(streaming, 1000);
                assertTrue(cancelled.cancel(true));
                fixture.release.countDown();
                fixture.holder.get(2, TimeUnit.SECONDS);
                Object response = unlimited.get(2, TimeUnit.SECONDS);
                if (response instanceof Net.StreamResult stream) {
                    try (stream) { assertEquals(200, stream.code); }
                } else assertEquals(200, ((Net.Result) response).code);
                assertTrue(cancelled.isCancelled());
            }
        }
    }

    @Test public void shouldRetainParentSourceCancellation() throws Exception {
        try (Fixture fixture = new Fixture(); CallTimeout scope = new CallTimeout(5000)) {
            Runnable restore = scope.enter();
            CompletableFuture<?> request;
            try { request = fixture.request(true, 0); }
            finally { restore.run(); }
            scope.close();
            assertTrue(request.isCancelled());
            assertEquals(1, fixture.server.getRequestCount());
        }
    }

    @Test public void shouldBoundStreamBodyAfterOpeningCompletes() throws Exception {
        try (MockWebServer server = new MockWebServer(); Net net = new Net(new OkHttpClient(), null)) {
            server.start();
            server.enqueue(new MockResponse.Builder().body("late").bodyDelay(3, TimeUnit.SECONDS).build());
            try (Net.StreamResult stream = net.requestStreamAsync(server.url("/body").toString(),
                    NetOptions.from("{\"callTimeout\":1000,\"timeout\":5000}")).get(2, TimeUnit.SECONDS)) {
                assertThrows(ExecutionException.class, () -> stream.readAsync(ByteBuffer.allocate(4)).get(2, TimeUnit.SECONDS));
            }
        }
    }

    private static final class Fixture implements AutoCloseable {
        final MockWebServer server = new MockWebServer();
        final CountDownLatch release = new CountDownLatch(1);
        final OkHttpClient client;
        final Net net;
        final CompletableFuture<Net.Result> holder;

        Fixture() throws Exception {
            CountDownLatch entered = new CountDownLatch(1);
            server.setDispatcher(new mockwebserver3.Dispatcher() {
                @Override public MockResponse dispatch(mockwebserver3.RecordedRequest request) throws InterruptedException {
                    if (request.getUrl().encodedPath().equals("/hold")) {
                        entered.countDown();
                        if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("Queue fixture was not released");
                    }
                    return new MockResponse.Builder().body("ok").build();
                }
            });
            server.start();
            Dispatcher dispatcher = new Dispatcher();
            dispatcher.setMaxRequests(1);
            dispatcher.setMaxRequestsPerHost(1);
            client = new OkHttpClient.Builder().dispatcher(dispatcher).build();
            net = new Net(client, null);
            holder = net.requestAsync(server.url("/hold").toString(), new NetOptions());
            assertTrue(entered.await(2, TimeUnit.SECONDS));
        }

        CompletableFuture<?> request(boolean streaming, int timeout) {
            NetOptions options = NetOptions.from("{\"callTimeout\":" + timeout + "}");
            String url = server.url("/queued").toString();
            return streaming ? net.requestStreamAsync(url, options) : net.requestAsync(url, options);
        }

        @Override public void close() throws Exception {
            release.countDown();
            net.close();
            server.close();
            client.connectionPool().evictAll();
            client.dispatcher().executorService().shutdownNow();
        }
    }
}
