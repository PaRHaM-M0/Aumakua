package com.aumakua.app.engine

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** Shared OkHttp client with sane timeouts for Instagram endpoints. */
object Http {
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .writeTimeout(40, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val credentialClient: OkHttpClient by lazy {
        client.newBuilder().followRedirects(false).followSslRedirects(false).build()
    }

    internal fun canSendSessionCookies(url: okhttp3.HttpUrl): Boolean = url.isHttps &&
        (url.host == "instagram.com" || url.host.endsWith(".instagram.com"))

    /** Explicit session headers must never follow a redirect to an unrelated origin. */
    fun execute(request: Request): okhttp3.Response {
        val authenticated = request.header("Cookie") != null
        if (authenticated && !canSendSessionCookies(request.url))
            throw com.aumakua.app.core.AppError.InvalidLink("credential-origin")
        return (if (authenticated) credentialClient else client).newCall(request).execute()
    }

    const val WEB_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    const val MOBILE_USER_AGENT =
        "Instagram 155.0.0.37.107 Android (29/10; 420dpi; 1080x1920; " +
            "samsung; SM-G991B; o1s; exynos2100; en_US; 231488644)"

    /** Web app id (www.instagram.com). */
    const val WEB_APP_ID = "936619743392459"

    /** Mobile app id (i.instagram.com private API). */
    const val MOBILE_APP_ID = "567067343352427"

    fun get(url: String, headers: Map<String, String>): okhttp3.Response {
        val rb = Request.Builder().url(url).get()
        headers.forEach { (k, v) -> rb.header(k, v) }
        return execute(rb.build())
    }
    fun postForm(url: String, headers: Map<String, String>, values: Map<String, String>): okhttp3.Response {
        val body = okhttp3.FormBody.Builder().apply { values.forEach { (key, value) -> add(key, value) } }.build()
        val request = Request.Builder().url(url).post(body)
        headers.forEach { (key, value) -> request.header(key, value) }
        return execute(request.build())
    }
}
