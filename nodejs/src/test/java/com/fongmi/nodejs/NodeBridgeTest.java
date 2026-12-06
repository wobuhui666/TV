package com.fongmi.nodejs;

import org.junit.Test;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

import static org.junit.Assert.*;

public class NodeBridgeTest {

    @Test
    public void shouldForwardRequestIdentityOnlyForAuthenticatedMessages() throws Exception {
        NodeBridge bridge = new NodeBridge((body, requestId) -> requestId);
        bridge.setToken("test-token");
        bridge.open();
        OkHttpClient http = new OkHttpClient();
        try {
            Request request = new Request.Builder().url("http://127.0.0.1:" + bridge.getListeningPort() + "/msg")
                    .header("X-CatVod-Token", "test-token").header("X-CatVod-Request", "request-a")
                    .post(RequestBody.create("{}", MediaType.get("application/json"))).build();
            try (Response response = http.newCall(request).execute()) {
                assertEquals(200, response.code());
                assertEquals("request-a", response.body().string());
            }
            try (Response response = http.newCall(request.newBuilder().removeHeader("X-CatVod-Token").build()).execute()) {
                assertEquals(403, response.code());
            }
        } finally {
            bridge.stop();
            http.connectionPool().evictAll();
            http.dispatcher().executorService().shutdown();
        }
    }
}
