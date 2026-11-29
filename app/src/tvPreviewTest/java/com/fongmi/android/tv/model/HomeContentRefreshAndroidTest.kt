package com.fongmi.android.tv.model

import android.content.Intent
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fongmi.android.tv.api.config.VodConfig
import com.fongmi.android.tv.bean.Result
import com.fongmi.android.tv.bean.Cache
import com.fongmi.android.tv.server.process.Action
import com.fongmi.android.tv.ui.activity.HomePreviewFixtures
import com.fongmi.android.tv.ui.activity.TvHomePreviewActivity
import com.fongmi.android.tv.ui.activity.VodActivity
import com.fongmi.android.tv.ui.adapter.TypeAdapter
import com.fongmi.android.tv.ui.fragment.FolderFragment
import com.github.catvod.net.OkHttp
import fi.iki.elonen.NanoHTTPD
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class HomeContentRefreshAndroidTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var fixture: HomePreviewFixtures.Session
    private lateinit var home: TvHomePreviewActivity
    private var page: VodActivity? = null
    private val requests = AtomicInteger()
    @Volatile private var body = "{\"class\":[{\"type_id\":\"updated\",\"type_name\":\"Updated category\"}],\"list\":[]}"
    @Volatile private var fail = false
    @Volatile private var entered: CountDownLatch? = null
    @Volatile private var release: CountDownLatch? = null

    @Before fun open() {
        main { fixture = HomePreviewFixtures.openCompact(instrumentation.targetContext) }
        home = instrumentation.startActivitySync(Intent(instrumentation.targetContext, TvHomePreviewActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as TvHomePreviewActivity
        await("original categories load") { result().types.size == 2 }
        val client = OkHttp.client().newBuilder()
        client.interceptors().add(0, Interceptor { chain ->
            if (chain.request().url.host != "tv-home-fixture.invalid") return@Interceptor chain.proceed(chain.request())
            val category = chain.request().url.queryParameter("ac") != null
            val reply = if (category) "{\"list\":[]}" else body
            if (!category) {
                requests.incrementAndGet()
                entered?.countDown()
                release?.await(5, TimeUnit.SECONDS)
                if (fail) throw IOException("Controlled home refresh failure")
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(reply.toResponseBody("application/json".toMediaType())).build()
        })
        main { setField(OkHttp.get(), "client", client.build()) }
    }

    @After fun close() {
        release?.countDown()
        page?.let { main { it.finish() }; await("category page closes") { it.isDestroyed } }
        if (::home.isInitialized) { main { home.finish() }; await("home closes") { home.isDestroyed } }
        if (::fixture.isInitialized) main { fixture.close() }
    }

    @Test fun shouldApplyCrawlerRefreshToTheHomeAndOpenRootCategories() {
        val initial = result()
        page = instrumentation.startActivitySync(Intent(instrumentation.targetContext, VodActivity::class.java)
            .putExtra("key", VodConfig.get().home.key).putExtra("result", initial)
            .putExtra("home", true).putExtra("cid", VodConfig.getCid()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as VodActivity
        main { assertEquals("home", action(VodConfig.get().home.key)) }
        await("home refresh replaces categories") { result().types.singleOrNull()?.typeId == "updated" }
        await("open category page receives the replacement") {
            page!!.intent.getParcelableExtra<Result>("result")?.types?.singleOrNull()?.typeId == "updated"
        }
        main {
            val adapter = HomePreviewFixtures.field(page, "mAdapter") as TypeAdapter
            assertEquals(1, adapter.itemCount)
            assertEquals("updated", adapter.get(0).typeId)
            assertTrue(Cache.contains("updated"))
            assertFalse(Cache.contains("movie"))
            assertFalse(page!!.supportFragmentManager.fragments.filterIsInstance<FolderFragment>()
                .any { it.type.typeId == "movie" || it.type.typeId == "tv" })
        }
        val before = requests.get()
        main { action("other-source") }
        SystemClock.sleep(200)
        assertEquals(before, requests.get())
    }

    @Test fun shouldRetainCategoriesOnFailureAndAllowASuccessfulEmptyRefresh() {
        val initial = result()
        fail = true
        main { action(null) }
        await("failed refresh starts") { requests.get() > 0 }
        SystemClock.sleep(250)
        main { assertSame(initial, result()) }
        fail = false
        body = "{\"class\":[],\"list\":[]}"
        main { action(null) }
        await("successful empty response replaces old categories") { result() !== initial && result().types.isEmpty() }
    }

    @Test fun shouldDiscardTheOldReplyAfterSwitchingSource() {
        entered = CountDownLatch(1)
        release = CountDownLatch(1)
        main { action(null) }
        assertTrue(entered!!.await(3, TimeUnit.SECONDS))
        val initial = result()
        main { setField(VodConfig.get(), "home", VodConfig.get().sites[1]) }
        release!!.countDown()
        SystemClock.sleep(250)
        main { assertSame(initial, result()) }
    }

    private fun action(key: String?): String {
        val params = mutableMapOf("do" to "refresh", "type" to "home")
        if (key != null) params["siteKey"] = key
        val session = Proxy.newProxyInstance(NanoHTTPD.IHTTPSession::class.java.classLoader,
            arrayOf(NanoHTTPD.IHTTPSession::class.java)) { _, method, _ ->
            when (method.name) { "getParms" -> params; else -> null }
        } as NanoHTTPD.IHTTPSession
        return Action().doResponse(session, "/action", emptyMap()).use { String(it.data.readBytes()) }
    }

    private fun result() = HomePreviewFixtures.field(home, "mResult") as Result
    private fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)
    private fun await(label: String, condition: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 10_000
        while (SystemClock.elapsedRealtime() < end) {
            var ready = false
            main { ready = condition() }
            if (ready) return
            SystemClock.sleep(30)
        }
        fail(label)
    }

    private fun setField(target: Any, name: String, value: Any) {
        var type: Class<*>? = target.javaClass
        while (type != null) {
            try { type.getDeclaredField(name).apply { isAccessible = true }.set(target, value); return }
            catch (_: NoSuchFieldException) { type = type.superclass }
        }
        error("Missing field $name")
    }
}
