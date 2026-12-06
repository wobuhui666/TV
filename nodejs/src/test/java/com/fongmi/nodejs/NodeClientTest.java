package com.fongmi.nodejs;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;

import com.github.catvod.Init;
import com.github.catvod.runtime.NodeRuntimeApi;
import com.github.catvod.utils.CallTimeout;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Field;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

import static org.junit.Assert.*;

public class NodeClientTest {

    private static final String WEB_MESSAGE = "{\"action\":\"openInternalWebview\",\"opt\":{\"url\":\"https://example.com/login\"}}";
    private final AtomicInteger callbacks = new AtomicInteger();
    private final AtomicReference<Activity> callbackOwner = new AtomicReference<>();
    private MockWebServer server;
    private NodeClient client;
    private Activity activity;

    @Before
    public void setUp() throws Exception {
        server = new MockWebServer();
        server.start();
        activity = new Activity();
        Init.setActivity(() -> activity);
        Context context = new ContextWrapper(null) {
            @Override public Context getApplicationContext() { return this; }
        };
        client = new NodeClient(context, new NodeRuntimeApi.Callback() {
            @Override public String onMessage(String action, JsonObject options) {
                callbacks.incrementAndGet();
                callbackOwner.set(Init.activity());
                return "{\"success\":true}";
            }
            @Override public void onPlayInfo(String flag, String id) {}
        });
        setAddress("http://127.0.0.1:" + server.getPort());
    }

    @After
    public void tearDown() throws Exception {
        client.clear();
        server.close();
        Init.setActivity(null);
    }

    @Test
    public void shouldPreserveExternalWebUrlsAndCookieTargetsOnTheRuntimePort() throws Exception {
        setAddress("http://127.0.0.1:23456");
        JsonObject options = JsonParser.parseString("{\"url\":\"http://example.com:23456/login\",\"cookie\":[{\"url\":\"http://example.com:23456/cookie\",\"keys\":[\"sid\"]}]}").getAsJsonObject();
        JsonObject normalized = client.normalizeWeb(options);
        assertEquals("http://example.com:23456/login", normalized.get("url").getAsString());
        assertEquals("http://example.com:23456/cookie", normalized.getAsJsonArray("cookie").get(0).getAsJsonObject().get("url").getAsString());
    }

    @Test
    public void shouldNormalizeOnlyLoopbackWebUrls() throws Exception {
        setAddress("http://127.0.0.1:23456");
        JsonObject options = new JsonObject();
        options.addProperty("url", "http://localhost:23456/login");
        assertEquals("http://127.0.0.1:23456/login", client.normalizeWeb(options).get("url").getAsString());
        options.addProperty("url", "https://localhost:23456/login");
        assertEquals("https://localhost:23456/login", client.normalizeWeb(options).get("url").getAsString());
    }

    @Test
    public void shouldRestoreTheCallingPageForWebCallbacks() throws Exception {
        dispatchWebCallback();
        assertTrue(success(client.post("node:/spider/demo/3/action", new JsonObject())));
        assertEquals(1, callbacks.get());
        assertSame(activity, callbackOwner.get());
        assertNull(Init.currentActivityOwner());
    }

    @Test
    public void shouldRejectWebCallbacksDuringBackgroundRequests() throws Exception {
        dispatchWebCallback();
        String response = CallTimeout.withoutDialogs(() -> client.post("node:/spider/demo/3/home", new JsonObject()));
        assertFalse(success(response));
        assertEquals(0, callbacks.get());
    }

    @Test
    public void shouldRejectWebCallbacksWithoutAnActiveRequest() {
        assertFalse(success(client.onMessage(WEB_MESSAGE)));
        assertFalse(success(client.onMessage(WEB_MESSAGE, "unknown-request")));
        assertEquals(0, callbacks.get());
    }

    @Test
    public void shouldRejectLateCallbacksAfterARequestCompletes() throws Exception {
        server.enqueue(new MockResponse().setBody("{}"));
        client.post("node:/spider/demo/3/action", new JsonObject());
        RecordedRequest request = server.takeRequest(2, TimeUnit.SECONDS);
        assertNotNull(request);
        assertFalse(success(client.onMessage(WEB_MESSAGE, request.getHeader("X-CatVod-Request"))));
        assertEquals(0, callbacks.get());
    }

    @Test(timeout = 10_000)
    public void shouldRejectCallbacksAfterTheCallingTaskIsCanceled() throws Exception {
        CountDownLatch received = new CountDownLatch(1);
        CountDownLatch canceled = new CountDownLatch(1);
        CountDownLatch callbackDone = new CountDownLatch(1);
        AtomicReference<String> response = new AtomicReference<>();
        server.setDispatcher(new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest request) throws InterruptedException {
                received.countDown();
                assertTrue(canceled.await(5, TimeUnit.SECONDS));
                response.set(client.onMessage(WEB_MESSAGE, request.getHeader("X-CatVod-Request")));
                callbackDone.countDown();
                return new MockResponse().setBody("{}");
            }
        });
        CallTimeout scope = new CallTimeout(0, true);
        var executor = Executors.newSingleThreadExecutor();
        try {
            var request = executor.submit(() -> {
                Runnable restore = scope.enter();
                try { return client.post("node:/spider/demo/3/action", new JsonObject()); }
                finally { restore.run(); }
            });
            assertTrue(received.await(5, TimeUnit.SECONDS));
            scope.close();
            canceled.countDown();
            assertThrows(java.util.concurrent.ExecutionException.class, () -> request.get(5, TimeUnit.SECONDS));
            assertTrue(callbackDone.await(2, TimeUnit.SECONDS));
            assertNotNull(response.get());
            assertFalse(success(response.get()));
            assertEquals(0, callbacks.get());
        } finally {
            scope.close();
            canceled.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    public void shouldRejectCallbacksWhenTheCallingPageIsGone() throws Exception {
        AtomicReference<Activity> owner = new AtomicReference<>(activity);
        Runnable restore = Init.enterActivity(owner::get);
        server.setDispatcher(new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest request) {
                owner.set(null);
                return new MockResponse().setBody(client.onMessage(WEB_MESSAGE, request.getHeader("X-CatVod-Request")));
            }
        });
        try {
            assertFalse(success(client.post("node:/spider/demo/3/action", new JsonObject())));
            assertEquals(0, callbacks.get());
        } finally {
            restore.run();
        }
    }

    @Test(timeout = 10_000)
    public void shouldKeepConcurrentRequestOwnersAndPermissionsSeparate() throws Exception {
        Activity first = new Activity();
        Activity second = new Activity();
        CountDownLatch firstReceived = new CountDownLatch(1);
        CountDownLatch secondFinished = new CountDownLatch(1);
        server.setDispatcher(new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest request) throws InterruptedException {
                if (request.getPath().endsWith("/first")) {
                    firstReceived.countDown();
                    assertTrue(secondFinished.await(5, TimeUnit.SECONDS));
                }
                String result = client.onMessage(WEB_MESSAGE, request.getHeader("X-CatVod-Request"));
                if (request.getPath().endsWith("/second")) secondFinished.countDown();
                return new MockResponse().setBody(result);
            }
        });
        var executor = Executors.newFixedThreadPool(2);
        try {
            var allowed = executor.submit(() -> {
                Runnable restore = Init.enterActivity(() -> first);
                try { return client.post("node:/first", new JsonObject()); }
                finally { restore.run(); }
            });
            assertTrue(firstReceived.await(5, TimeUnit.SECONDS));
            var denied = executor.submit(() -> {
                Runnable restore = Init.enterActivity(() -> second);
                try { return CallTimeout.withoutDialogs(() -> client.post("node:/second", new JsonObject())); }
                finally { restore.run(); }
            });
            assertFalse(success(denied.get(5, TimeUnit.SECONDS)));
            assertTrue(success(allowed.get(5, TimeUnit.SECONDS)));
            assertEquals(1, callbacks.get());
            assertSame(first, callbackOwner.get());
        } finally {
            secondFinished.countDown();
            executor.shutdownNow();
        }
    }

    private void dispatchWebCallback() {
        server.setDispatcher(new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest request) {
                return new MockResponse().setBody(client.onMessage(WEB_MESSAGE, request.getHeader("X-CatVod-Request")));
            }
        });
    }

    private void setAddress(String address) throws Exception {
        Field field = NodeClient.class.getDeclaredField("address");
        field.setAccessible(true);
        field.set(client, address);
    }

    private static boolean success(String response) {
        return JsonParser.parseString(response).getAsJsonObject().get("success").getAsBoolean();
    }
}
