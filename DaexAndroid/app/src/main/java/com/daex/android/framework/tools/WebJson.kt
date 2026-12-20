package com.daex.android.framework.tools

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.Inet6Address
import java.util.concurrent.TimeUnit

/** Asks the open services behind the information cards. They want to know which app is asking. */
class WebJson(
    private val http: OkHttpClient = OkHttpClient.Builder()
        // Not every network reaches these services over IPv6, and OkHttp 4 tries one address at
        // a time: IPv4 first, and no single address may use up the whole call.
        .dns(object : Dns {
            override fun lookup(hostname: String) = Dns.SYSTEM.lookup(hostname).sortedBy { it is Inet6Address }
        })
        .connectTimeout(CONNECT_SECONDS, TimeUnit.SECONDS)
        .callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()
) {
    suspend fun get(url: String, vararg query: Pair<String, String>): JsonObject = withContext(Dispatchers.IO) {
        val full = url.toHttpUrl().newBuilder().apply { query.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        http.newCall(Request.Builder().url(full).header("User-Agent", AGENT).build()).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("${full.host} answered ${response.code}")
            JsonParser.parseString(body).asJsonObject
        }
    }

    private companion object {
        const val AGENT = "DAEX-Android"
        const val CONNECT_SECONDS = 4L
        const val TIMEOUT_SECONDS = 10L
    }
}

internal fun JsonObject.text(key: String): String = get(key)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
