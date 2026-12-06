package com.fongmi.android.tv.api.node;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.github.catvod.crawler.Spider;
import com.github.catvod.crawler.SpiderNull;
import com.github.catvod.runtime.NodeRuntimeApi;

import org.junit.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public class NodeRuntimeTest {

    @Test
    public void isConfigMatchesIndexJsMd5UrlsOnly() {
        assertTrue(NodeRuntime.isConfig("https://example.com/index.js.md5"));
        assertTrue(NodeRuntime.isConfig("http://example.com/sub/index.js.md5?t=1#frag"));
        assertTrue(NodeRuntime.isConfig("https://example.com/%69ndex.js.md5"));
        assertFalse(NodeRuntime.isConfig("content://provider/index.js.md5"));
        assertFalse(NodeRuntime.isConfig("https://example.com/config.json"));
        assertFalse(NodeRuntime.isConfig(null));
    }

    @Test
    public void forwardsLifecycleCallsToClient() throws Exception {
        FakeClient client = new FakeClient();
        AtomicInteger factoryCalls = new AtomicInteger();
        NodeRuntime runtime = new NodeRuntime(cb -> {
            factoryCalls.incrementAndGet();
            return client;
        });

        NodeRuntimeApi.LoadedConfig loaded = runtime.loadConfig("https://example.com/index.js.md5");
        assertEquals(1, factoryCalls.get());
        assertSame(client, runtime.client());
        assertEquals(1, client.loadCount);
        assertEquals(7L, loaded.session());

        runtime.prune(loaded, List.of("https://example.com/index.js.md5"), "https://example.com/index.js.md5");
        runtime.accept(loaded);
        assertEquals(1, client.pruneCount);
        assertEquals(1, client.acceptCount);

        assertFalse(runtime.fail(null));
        runtime.fail(loaded);
        assertEquals(1, client.failCount);

        runtime.cancelLoad();
        runtime.clear();
        assertEquals(1, client.cancelCount);
        assertEquals(1, client.clearCount);
    }

    private static final class FakeClient implements NodeRuntimeApi.Client {
        int loadCount;
        int clearCount;
        int acceptCount;
        int pruneCount;
        int failCount;
        int cancelCount;

        @Override
        public NodeRuntimeApi.LoadedConfig loadConfig(String source) {
            loadCount++;
            return new NodeRuntimeApi.LoadedConfig("{}", 7L);
        }

        @Override
        public void check() {
        }

        @Override
        public void clear() {
            clearCount++;
        }

        @Override
        public void accept(NodeRuntimeApi.LoadedConfig loaded) {
            acceptCount++;
        }

        @Override
        public void prune(NodeRuntimeApi.LoadedConfig loaded, Iterable<String> sources, String currentSource) {
            pruneCount++;
        }

        @Override
        public boolean fail(NodeRuntimeApi.LoadedConfig loaded) {
            failCount++;
            return true;
        }

        @Override
        public void cancelLoad() {
            cancelCount++;
        }

        @Override
        public Spider spider(String api) {
            return new SpiderNull();
        }
    }
}
