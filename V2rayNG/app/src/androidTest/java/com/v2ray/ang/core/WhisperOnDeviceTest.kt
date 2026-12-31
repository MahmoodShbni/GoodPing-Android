package com.v2ray.ang.core

import android.system.Os
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.v2ray.ang.fmt.VlessFmt
import com.v2ray.ang.handler.MmkvManager
import libv2ray.CoreCallbackHandler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.DataInputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest

/**
 * The core and the configuration of the app, in the app's own process and without root, against a
 * server on the same device. The "Whisper APK" workflow starts that one (.github/whisper-device.sh)
 * and passes the SHA-256 of the file that it serves; without it the tests are skipped.
 */
@RunWith(AndroidJUnit4::class)
class WhisperOnDeviceTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val sha256: String? = InstrumentationRegistry.getArguments().getString("whisperFileSha256")

    @Before
    fun prepare() {
        assumeNotNull(sha256)
        assertTrue("the app must not run as root", Os.getuid() >= 10000)
        CoreNativeManager.initCoreEnv(context)
    }

    @Test
    fun whisper() = check("whisper", 20053)

    @Test
    fun echo() = check("echo", 53)

    private fun check(headerType: String, port: Int) {
        val link = "vless://01234567-89ab-cdef-0123-456789abcdef@127.0.0.1:$port" +
            "?type=tcp&security=none&encryption=none&headerType=$headerType#$headerType"
        val guid = MmkvManager.encodeServerConfig("", requireNotNull(VlessFmt.parse(link)))
        val config = CoreConfigManager.getV2rayConfig4Speedtest(context, guid)
        assertTrue(config.errorMessage, config.status)

        // The name exists for the server only: a connection past it cannot succeed.
        val delay = CoreNativeManager.measureOutboundDelay(config.content, "http://whisper.invalid/ok")
        assertTrue("$headerType: the delay test gave $delay", delay >= 0)

        val socks = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        val controller = CoreNativeManager.newCoreController(NoCallbacks)
        controller.startLoop(withSocks(config.content, socks), 0)
        try {
            assertEquals(sha256, download(socks))
        } finally {
            controller.stopLoop()
        }
    }

    private fun withSocks(config: String, port: Int): String {
        val root = JsonParser.parseString(config).asJsonObject
        val inbound = JsonObject().apply {
            addProperty("listen", "127.0.0.1")
            addProperty("port", port)
            addProperty("protocol", "socks")
        }
        root.add("inbounds", JsonArray().apply { add(inbound) })
        return root.toString()
    }

    /** Downloads the file and returns its SHA-256. */
    private fun download(socksPort: Int): String {
        val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", socksPort))
        Socket(proxy).use { socket ->
            socket.soTimeout = 20_000
            socket.connect(InetSocketAddress.createUnresolved("whisper.invalid", 80), 20_000)
            socket.getOutputStream().write("GET /big HTTP/1.0\r\nHost: whisper.invalid\r\n\r\n".toByteArray())
            val input = DataInputStream(socket.getInputStream().buffered())
            @Suppress("DEPRECATION")
            while (!input.readLine().isNullOrEmpty()) Unit
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }

    private object NoCallbacks : CoreCallbackHandler {
        override fun startup(): Long = 0
        override fun shutdown(): Long = 0
        override fun onEmitStatus(p0: Long, p1: String?): Long = 0
    }
}
