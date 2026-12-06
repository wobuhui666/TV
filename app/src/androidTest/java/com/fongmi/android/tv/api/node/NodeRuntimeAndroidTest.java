package com.fongmi.android.tv.api.node;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.Process;
import android.os.SystemClock;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.api.SiteApi;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Config;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.impl.Callback;
import com.fongmi.android.tv.server.Server;
import com.fongmi.android.tv.test.CorePlaybackActivity;
import com.fongmi.android.tv.ui.activity.WebActivity;
import com.github.catvod.Init;
import com.github.catvod.utils.Crypto;
import com.github.catvod.utils.CallTimeout;
import com.google.gson.JsonParser;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.net.InetAddress;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

@RunWith(AndroidJUnit4.class)
public final class NodeRuntimeAndroidTest {

    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private MockWebServer server;
    private Activity hostActivity;
    private Activity webActivity;

    @After
    public void tearDown() throws Exception {
        NodeRuntime.get().clear();
        VodConfig.get().clear();
        finishOnMain(webActivity);
        finishOnMain(hostActivity);
        if (server != null) server.close();
    }

    @Test(timeout = 120_000)
    public void builtInNodeRuntimeLoadsBundleRoutesSpiderOpensWebAndCleansUp() throws Exception {
        server = new MockWebServer();
        server.start(InetAddress.getLoopbackAddress(), 0);
        String baseUrl = server.url("/bundle/").toString();
        String loginUrl = server.url("/web-login").toString();

        String indexJs = """
                'use strict';
                const http = require('http');
                function readBody(req) {
                    return new Promise(resolve => {
                        const chunks = [];
                        req.on('data', c => chunks.push(c));
                        req.on('end', () => resolve(Buffer.concat(chunks).toString('utf8')));
                    });
                }
                function postBridge(action, opt) {
                    return new Promise(resolve => {
                        const payload = JSON.stringify({ action, opt });
                        const req = http.request({
                            host: '127.0.0.1',
                            port: globalThis.catDartServerPort(),
                            path: '/msg',
                            method: 'POST',
                            headers: {
                                'Content-Type': 'application/json',
                                'Content-Length': Buffer.byteLength(payload),
                            },
                        }, res => {
                            res.resume();
                            res.on('end', resolve);
                        });
                        req.on('error', resolve);
                        req.end(payload);
                    });
                }
                module.exports = {
                    start(config) {
                        let lateCompleted = false;
                        const server = global.catServerFactory(async (req, res) => {
                            const url = (req.url || '/').split('?', 1)[0];
                            const rawBody = await readBody(req);
                            res.setHeader('Content-Type', 'application/json');
                            if (url === '/config') {
                                return res.end(JSON.stringify(config));
                            }
                            if (url.endsWith('/init')) {
                                return res.end(JSON.stringify({ ok: true }));
                            }
                            if (url.endsWith('/home')) {
                                return res.end(JSON.stringify({
                                    class: [{ type_id: 'movie', type_name: 'Movies' }],
                                    list: [{ vod_id: 'v1', vod_name: 'Sample Film' }]
                                }));
                            }
                            if (url.endsWith('/detail')) {
                                return res.end(JSON.stringify({
                                    list: [{
                                        vod_id: 'v1',
                                        vod_name: 'Sample Film',
                                        vod_play_from: 'Line1',
                                        vod_play_url: 'HD$ep1'
                                    }]
                                }));
                            }
                            if (url.endsWith('/play')) {
                                return res.end(JSON.stringify({
                                    parse: 0,
                                    url: 'http://127.0.0.1:9978/media/stream.mp4'
                                }));
                            }
                            if (url.endsWith('/action')) {
                                const parsed = rawBody ? JSON.parse(rawBody) : {};
                                if (parsed.action === 'late_auth') {
                                    setTimeout(async () => {
                                        await postBridge('openInternalWebview', { url: config.loginUrl });
                                        lateCompleted = true;
                                    }, 100);
                                    return res.end(JSON.stringify({ msg: 'scheduled' }));
                                }
                                if (parsed.action === 'await_late') {
                                    while (!lateCompleted) await new Promise(resolve => setTimeout(resolve, 20));
                                    return res.end(JSON.stringify({ msg: 'finished' }));
                                }
                                if (parsed.action === 'open_auth') {
                                    await postBridge('openInternalWebview', { url: config.loginUrl });
                                    return res.end(JSON.stringify({ msg: 'ok' }));
                                }
                                return res.end(JSON.stringify({ msg: 'done' }));
                            }
                            res.writeHead(404);
                            res.end('{}');
                        });
                        server.listen(0);
                    }
                };
                """;
        String configJs = "module.exports = " + String.format(
                java.util.Locale.ROOT,
                "{\"loginUrl\":\"%s\",\"video\":{\"sites\":[{\"key\":\"nodejs_demo\",\"name\":\"Demo\",\"type\":3},{\"key\":\"nodejs_baseset\",\"name\":\"Setting\",\"type\":3}]}}",
                loginUrl
        ) + ";\n";
        String indexMd5 = Crypto.md5(indexJs);
        AtomicReference<String> currentIndex = new AtomicReference<>(indexJs);
        String configMd5 = Crypto.md5(configJs);
        String fallbackJson = "{\"sites\":[{\"key\":\"plain\",\"name\":\"Plain\",\"type\":3,\"api\":\"csp_Plain\"}]}";

        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                String path = request.getPath();
                if ("/bundle/index.js.md5".equals(path)) return new MockResponse().setBody(Crypto.md5(currentIndex.get()) + "\n");
                if ("/bundle/index.config.js.md5".equals(path)) return new MockResponse().setBody(configMd5 + "\n");
                if ("/bundle/index.js".equals(path)) return new MockResponse().setBody(currentIndex.get());
                if ("/bundle/index.config.js".equals(path)) return new MockResponse().setBody(configJs);
                if ("/plain.json".equals(path)) return new MockResponse().setBody(fallbackJson);
                if ("/web-login".equals(path)) return new MockResponse().addHeader("Content-Type", "text/html").setBody("<html><body>OK</body></html>");
                return new MockResponse().setResponseCode(404);
            }
        });

        Init.setActivity(App::activity);
        hostActivity = instrumentation.startActivitySync(new Intent(instrumentation.getTargetContext(), CorePlaybackActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        instrumentation.waitForIdleSync();
        awaitResumed(hostActivity);
        Server.get().start();

        loadConfigOrThrow(Config.find(baseUrl + "index.js.md5", 0));

        assertTrue("Node child process (:nodejs) must be running after loading Node config", awaitNodeProcess(true, 10_000));
        Site demo = VodConfig.get().getSite("nodejs_demo");
        Site baseset = VodConfig.get().getSite("nodejs_baseset");
        assertFalse(demo.isEmpty());
        assertFalse(baseset.isEmpty());
        assertTrue(demo.getApi().startsWith("node:"));

        Result home = SiteApi.homeContent(demo);
        assertFalse(home.getTypes().isEmpty());
        assertFalse(home.getList().isEmpty());

        Result detail = SiteApi.detailContent(demo.getKey(), "v1");
        assertFalse(detail.getList().isEmpty());

        Result play = SiteApi.playerContent(demo.getKey(), "Line1", "ep1");
        String resolvedUrl = play.getUrl().v();
        assertTrue("Legacy loopback port should rewrite to active Node server", resolvedUrl.startsWith("http://127.0.0.1:") && !resolvedUrl.startsWith("http://127.0.0.1:9978/"));

        Instrumentation.ActivityMonitor monitor = instrumentation.addMonitor(WebActivity.class.getName(), null, false);
        try {
            CallTimeout.withoutDialogs(() -> SiteApi.action(baseset.getKey(), "open_auth"));
            instrumentation.waitForIdleSync();
            assertTrue("Background callbacks must not open a login page", monitor.getHits() == 0);
            SiteApi.action(baseset.getKey(), "late_auth");
            SiteApi.action(baseset.getKey(), "await_late");
            instrumentation.waitForIdleSync();
            assertTrue("Completed requests must not open a login page during another action", monitor.getHits() == 0);
            SiteApi.action(baseset.getKey(), "open_auth");
            webActivity = instrumentation.waitForMonitorWithTimeout(monitor, 10_000);
            assertNotNull("openInternalWebview must open WebActivity", webActivity);
        } finally {
            instrumentation.removeMonitor(monitor);
        }
        finishOnMain(webActivity);
        webActivity = null;
        instrumentation.waitForIdleSync();

        currentIndex.set("throw new Error('broken update');");
        loadConfigOrThrow(Config.find(baseUrl + "index.js.md5", 0));
        assertFalse("Failed updates must restore the accepted source", SiteApi.homeContent(VodConfig.get().getSite("nodejs_demo")).getList().isEmpty());
        String diagnostics = ((com.fongmi.nodejs.NodeClient) NodeRuntime.get().client()).diagnostics();
        assertTrue("The running bundle must be the accepted version", indexMd5.equals(JsonParser.parseString(diagnostics).getAsJsonObject().get("indexMd5").getAsString()));
        loadConfigOrThrow(Config.find(baseUrl + "index.js.md5", 0));
        assertFalse("Retrying a rejected update must keep the accepted source usable", SiteApi.homeContent(VodConfig.get().getSite("nodejs_demo")).getList().isEmpty());

        loadConfigOrThrow(Config.find(server.url("/plain.json").toString(), 0));
        assertTrue("Node child process (:nodejs) must terminate after switching to non-Node config", awaitNodeProcess(false, 10_000));
    }

    private void loadConfigOrThrow(Config config) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> errorRef = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> VodConfig.load(config, new Callback() {
            @Override
            public void success() {
                latch.countDown();
            }

            @Override
            public void error(String msg) {
                errorRef.set(msg == null ? "Unknown config error" : msg);
                latch.countDown();
            }
        }));
        assertTrue("VodConfig.load timed out", latch.await(45, TimeUnit.SECONDS));
        if (errorRef.get() != null) throw new AssertionError(errorRef.get());
    }

    private boolean awaitNodeProcess(boolean expectedAlive, long timeoutMs) {
        String target = instrumentation.getTargetContext().getPackageName() + ":nodejs";
        ActivityManager manager = instrumentation.getTargetContext().getSystemService(ActivityManager.class);
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        while (SystemClock.elapsedRealtime() < deadline) {
            boolean alive = false;
            List<ActivityManager.RunningAppProcessInfo> list = manager == null ? null : manager.getRunningAppProcesses();
            if (list != null) {
                for (ActivityManager.RunningAppProcessInfo info : list) {
                    if (target.equals(info.processName) && info.pid != Process.myPid()) {
                        alive = true;
                        break;
                    }
                }
            }
            if (alive == expectedAlive) return true;
            SystemClock.sleep(150);
        }
        return false;
    }

    private static void awaitResumed(Activity activity) {
        long deadline = SystemClock.elapsedRealtime() + 5000;
        while (SystemClock.elapsedRealtime() < deadline && App.activity() != activity) {
            SystemClock.sleep(50);
        }
    }

    private void finishOnMain(Activity target) {
        if (target == null) return;
        instrumentation.runOnMainSync(() -> {
            if (!target.isFinishing() && !target.isDestroyed()) target.finish();
        });
    }
}
