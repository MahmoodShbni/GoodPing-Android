package com.goodping.vpn.account

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** The local proxy of a connection. No other app on the device knows the password. */
data class LocalProxy(val port: Int, val user: String, val password: String)

internal object Http {
    // No connection is kept: the next request may come after a change of the network.
    private val base by lazy {
        OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY)
            .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
            .build()
    }

    /** @param whole the time is for all of a request, not for each of its steps. */
    fun client(proxy: LocalProxy?, millis: Long, whole: Boolean = true): OkHttpClient {
        val builder = base.newBuilder()
            .connectTimeout(millis, TimeUnit.MILLISECONDS)
            .readTimeout(millis, TimeUnit.MILLISECONDS)
            .writeTimeout(millis, TimeUnit.MILLISECONDS)
            .callTimeout(if (whole) millis else 0, TimeUnit.MILLISECONDS)
        if (proxy != null) {
            val password = Credentials.basic(proxy.user, proxy.password)
            builder.proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", proxy.port)))
                .proxyAuthenticator { _, response ->
                    response.request.newBuilder().header("Proxy-Authorization", password).build()
                        .takeIf { response.request.header("Proxy-Authorization") == null }
                }
        }
        return builder.build()
    }

    /** The code and the text of a page. */
    suspend fun read(client: OkHttpClient, link: String): Pair<Int, String> = open(client, link) { it.code to it.body.string() }

    /** [use] runs on a thread of the client, and the end of the coroutine closes what it reads from. */
    suspend fun <T> open(client: OkHttpClient, link: String, use: (Response) -> T): T {
        val request = try {
            Request.Builder().url(link).build()
        } catch (e: IllegalArgumentException) {
            throw IOException(e)
        }
        return suspendCancellableCoroutine { waiting ->
            val call = client.newCall(request)
            waiting.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = waiting.resumeWithException(e)

                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching { response.use(use) }
                    result.fold(waiting::resume, waiting::resumeWithException)
                }
            })
        }
    }
}
