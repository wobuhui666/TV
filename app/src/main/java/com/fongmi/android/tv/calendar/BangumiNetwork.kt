package com.fongmi.android.tv.calendar

import com.fongmi.android.tv.BuildConfig
import com.fongmi.android.tv.api.TmdbLibraryApi
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException

/** Public routes only. Account credentials are never accepted by this transport. */
internal object BangumiNetwork {
    const val MIRROR = "https://api.kazumi.fyi/"

    fun routes(path: String, legacy: String, mode: Int, custom: String): List<HttpUrl> {
        val official = listOf("https://next.bgm.tv/$path".toHttpUrl(), "https://api.bgm.tv/$legacy".toHttpUrl())
        return when (mode) {
            1 -> official
            2 -> listOf(requireNotNull(root(custom)) { "Invalid Bangumi proxy" }.resolve(path)!!)
            else -> listOf("$MIRROR$path".toHttpUrl()) + official
        }
    }

    fun root(value: String): HttpUrl? = value.trim().let { if ("://" in it) it else "https://$it" }
        .toHttpUrlOrNull()?.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() && it.query == null && it.fragment == null }
        ?.let { if (it.encodedPath.endsWith('/')) it else it.newBuilder().addPathSegment("").build() }

    internal fun canFallback(error: Exception): Boolean = when (error) {
        is CalendarAccountHttpException -> error.status == 404 || error.status in 500..599
        else -> error is IOException || error is IllegalArgumentException || error is IllegalStateException || error is com.google.gson.JsonParseException
    }

    fun <T> get(path: String, legacy: String, tag: Any, parse: (String) -> T, listener: TmdbLibraryApi.Listener<T>) {
        val urls = try { routes(path, legacy, CalendarPreferences.bangumiMode, CalendarPreferences.bangumiProxy) }
        catch (error: IllegalArgumentException) { listener.onError(error); return }
        getFromRoutes(urls, tag, parse, listener)
    }

    internal fun <T> getFromRoutes(urls: List<HttpUrl>, tag: Any, parse: (String) -> T,
        listener: TmdbLibraryApi.Listener<T>, transport: CalendarRequestClient? = null) {
        require(urls.isNotEmpty())
        fun attempt(index: Int) {
            val headers = mapOf("User-Agent" to "wobuhui666/TV/${BuildConfig.VERSION_NAME} (Android) (https://github.com/wobuhui666/TV)")
            val callback = object : TmdbLibraryApi.Listener<T> {
                override fun onSuccess(value: T) = listener.onSuccess(value)
                override fun onError(error: Exception) {
                    if (index + 1 < urls.size && canFallback(error)) attempt(index + 1) else listener.onError(error)
                }
            }
            if (transport == null) CalendarHttpClient.get(urls[index], tag, headers, parse, callback)
            else transport.get(urls[index], tag, headers, parse, callback)
        }
        attempt(0)
    }

    fun image(value: String, enabled: Boolean): String {
        if (!enabled) return value
        val url = value.toHttpUrlOrNull() ?: return value
        val segments = url.pathSegments
        val apiImage = url.host == "api.bgm.tv" && segments.size == 4 && segments[0] == "v0" &&
            segments[1] in setOf("subjects", "characters", "persons") && segments[2].toLongOrNull()?.let { it > 0 } == true && segments[3] == "image"
        if (url.username.isNotEmpty() || url.password.isNotEmpty() ||
            url.host !in setOf("lain.bgm.tv", "lain.bangumi.tv") && !apiImage) return value
        return "https://wsrv.nl/".toHttpUrl().newBuilder().addQueryParameter("url", url.toString())
            .apply { if (url.encodedPath.endsWith(".gif", true)) addQueryParameter("n", "-1") }.build().toString()
    }
}
