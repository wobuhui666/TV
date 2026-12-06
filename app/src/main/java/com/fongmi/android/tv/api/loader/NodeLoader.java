package com.fongmi.android.tv.api.loader;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.api.node.NodeRuntime;
import com.github.catvod.crawler.Spider;
import com.github.catvod.crawler.SpiderDebug;
import com.github.catvod.crawler.SpiderNull;
import com.github.catvod.runtime.NodeRuntimeApi;
import com.github.catvod.utils.CallTimeout;

import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Caches Node.js spider instances per site key and handles lifecycle cleanup and init errors.
 */
public class NodeLoader {

    private final ConcurrentHashMap<String, Spider> spiders;
    private final Supplier<NodeRuntimeApi.Client> clientSupplier;

    public NodeLoader() {
        this(() -> NodeRuntime.get().client());
    }

    NodeLoader(Supplier<NodeRuntimeApi.Client> clientSupplier) {
        this.spiders = new ConcurrentHashMap<>();
        this.clientSupplier = clientSupplier;
    }

    public void clear() {
        for (Spider spider : spiders.values()) destroySpider(spider);
        spiders.clear();
    }

    public Spider getSpider(String key, String api, String ext) {
        Spider created = spiders.computeIfAbsent(key, k -> {
            Spider spider = null;
            try {
                spider = clientSupplier.get().spider(api);
                spider.siteKey = key;
                spider.init(App.get(), ext);
                return spider;
            } catch (Throwable e) {
                if (spider != null) destroySpider(spider);
                if (CallTimeout.currentDeniedDialog() || CallTimeout.currentHasDialog() || Thread.currentThread().isInterrupted()) return null;
                SpiderDebug.log(e);
                return new SpiderNull();
            }
        });
        return created != null ? created : new SpiderNull();
    }

    private static void destroySpider(Spider spider) {
        try {
            spider.destroy();
        } catch (Throwable e) {
            SpiderDebug.log(e);
        }
    }
}
