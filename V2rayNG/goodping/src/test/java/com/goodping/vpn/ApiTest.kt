package com.goodping.vpn

import com.goodping.vpn.account.Api
import com.goodping.vpn.account.UnknownUserException
import com.goodping.vpn.account.UnreachableException
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.util.concurrent.Executors

class ApiTest {

    private class Web(answer: (String) -> Pair<Int, String>) : AutoCloseable {
        private val threads = Executors.newCachedThreadPool()
        private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            executor = threads
            createContext("/") { exchange ->
                val (code, text) = answer(exchange.requestURI.toString())
                val body = text.toByteArray()
                exchange.sendResponseHeaders(code, if (body.isEmpty()) -1 else body.size.toLong())
                if (body.isNotEmpty()) exchange.responseBody.write(body)
                exchange.close()
            }
            start()
        }

        val address = "http://127.0.0.1:${server.address.port}"

        override fun close() {
            server.stop(0)
            threads.shutdownNow()
        }
    }

    private fun answer(page: String) = when (page) {
        "/app?app=goodping" -> 200 to """{"update": {"android": {"version": "1.0"}}}"""
        "/app?app=goodping&email=ali4821" -> 200 to Samples.answer().body
        "/app?app=goodping&email=nobody" -> 404 to "<p>User not found</p>"
        "/app?app=goodping&email=broken" -> 500 to "<p>user not found</p>"
        "/app?app=goodping&email=strange" -> 200 to "<html>not the API</html>"
        else -> 404 to "<p>some other page</p>"
    }

    private suspend fun error(api: Api, user: String?): Class<out Exception>? = try {
        api.get(user, null)
        null
    } catch (e: Exception) {
        e.javaClass
    }

    @Test
    fun asksTheApi(): Unit = runBlocking {
        Web(::answer).use { web ->
            val api = Api("goodping", web.address, "")
            assertEquals(Samples.answer(), api.get("ali4821", null))
            assertNull(api.get(null, null).user)
            assertEquals(UnknownUserException::class.java, error(api, "nobody"))
            for (user in listOf("broken", "strange", "other")) {
                assertEquals(UnreachableException::class.java, error(api, user), user)
            }
            assertEquals(UnreachableException::class.java, error(Api("goodping", "http://127.0.0.1:1", ""), "a"))
            assertEquals(UnreachableException::class.java, error(Api("goodping", "", ""), "a"))
        }
    }

    @Test
    fun readsTheOtherAddressAfterFourSeconds(): Unit = runBlocking {
        val over = CompletableDeferred<Unit>()
        Web {
            runBlocking { over.await() }
            200 to ""
        }.use { silent ->
            Web(::answer).use { web ->
                Web { 200 to web.address + "\n" }.use { page ->
                    val begin = System.nanoTime()
                    val answer = Api("goodping", silent.address, page.address + "/other").get("ali4821", null)
                    val seconds = (System.nanoTime() - begin) / 1e9
                    over.complete(Unit)
                    assertEquals(Samples.answer(), answer)
                    assertTrue(seconds in 3.9..6.0, "after $seconds s")

                    // A server that gives an answer of its own, or none at all, doesn't take the time.
                    assertEquals(answer, Api("goodping", page.address, page.address).get("ali4821", null))
                    assertEquals(answer, Api("goodping", "http://127.0.0.1:1", page.address).get("ali4821", null))
                }

                // An unknown user is an answer.
                var isAsked = false
                Web {
                    isAsked = true
                    200 to ""
                }.use { other ->
                    assertEquals(UnknownUserException::class.java, error(Api("goodping", web.address, other.address), "nobody"))
                }
                assertFalse(isAsked)
            }
        }
        Web { 200 to "<html>filtered</html>" }.use { wrong ->
            assertEquals(UnreachableException::class.java, error(Api("goodping", "http://127.0.0.1:1", wrong.address), "a"))
        }
    }
}
