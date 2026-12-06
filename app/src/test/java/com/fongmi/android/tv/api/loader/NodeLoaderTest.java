package com.fongmi.android.tv.api.loader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import com.github.catvod.crawler.Spider;
import com.github.catvod.crawler.SpiderNull;
import com.github.catvod.runtime.NodeRuntimeApi;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;

public class NodeLoaderTest {

    @Test
    public void cachesSpiderPerKeyAndDestroysOnClear() {
        AtomicInteger created = new AtomicInteger();
        FakeSpider spy = new FakeSpider();
        NodeLoader loader = new NodeLoader(() -> new StubClient(() -> {
            created.incrementAndGet();
            return spy;
        }));

        Spider first = loader.getSpider("baseset", "node:/spider/baseset/3", "{\"ext\":1}");
        Spider second = loader.getSpider("baseset", "node:/spider/baseset/3", "{\"ext\":1}");

        assertSame(spy, first);
        assertSame(spy, second);
        assertEquals(1, created.get());
        assertEquals("baseset", spy.siteKey);
        assertEquals("{\"ext\":1}", spy.initExt);

        loader.clear();
        assertTrue(spy.destroyed);
    }

    @Test
    public void returnsSpiderNullWhenSpiderCreationFails() {
        NodeLoader loader = new NodeLoader(() -> new StubClient(() -> {
            throw new IllegalStateException("boom");
        }));

        Spider spider = loader.getSpider("broken", "node:/spider/broken/3", "");
        assertTrue(spider instanceof SpiderNull);
    }

    @Test
    public void detectsNodeApiPrefixForBaseLoaderDispatch() {
        assertTrue(BaseLoader.isNode("node:/spider/douban/3"));
        assertTrue(BaseLoader.isNode("node:/spider/baseset/3"));
        org.junit.Assert.assertFalse(BaseLoader.isNode(null));
        org.junit.Assert.assertFalse(BaseLoader.isNode(""));
        org.junit.Assert.assertFalse(BaseLoader.isNode("csp_Demo"));
    }

    private static final class FakeSpider extends Spider {
        String initExt;
        boolean destroyed;

        @Override
        public void init(Context context, String extend) {
            initExt = extend;
        }

        @Override
        public void destroy() {
            destroyed = true;
        }
    }

    private interface SpiderFactory {
        Spider create();
    }

    private record StubClient(SpiderFactory factory) implements NodeRuntimeApi.Client {
        @Override public NodeRuntimeApi.LoadedConfig loadConfig(String source) { return null; }
        @Override public void check() {}
        @Override public void clear() {}
        @Override public void accept(NodeRuntimeApi.LoadedConfig loaded) {}
        @Override public void prune(NodeRuntimeApi.LoadedConfig loaded, Iterable<String> sources, String currentSource) {}
        @Override public boolean fail(NodeRuntimeApi.LoadedConfig loaded) { return false; }
        @Override public void cancelLoad() {}
        @Override public Spider spider(String api) { return factory.create(); }
    }
}
