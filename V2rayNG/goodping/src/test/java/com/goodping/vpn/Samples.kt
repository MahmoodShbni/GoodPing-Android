package com.goodping.vpn

import com.goodping.vpn.account.AccountApi
import com.goodping.vpn.account.ApiAnswer
import com.goodping.vpn.account.LocalProxy
import com.goodping.vpn.account.Server
import com.goodping.vpn.account.Settings
import com.goodping.vpn.account.Vault
import com.goodping.vpn.model.Connection
import com.goodping.vpn.model.Updater
import com.goodping.vpn.tunnel.Failure
import com.goodping.vpn.tunnel.Status
import com.goodping.vpn.tunnel.Tunnel
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.io.IOException
import java.nio.file.Files

/** An API and a connection that only pretend, with servers that don't exist. */
internal object Samples {
    // 1 Dey 1405, 12:00 UTC
    const val NOW = 1797940800L
    const val DAY = 86400L
    const val GIGA = 1L shl 30

    private val vipNames = listOf("🌐 VIP-A1", "🌐 VIP-A2", "⚡ VIP-A3", "🔒 VIP-Secure", "🇳🇱 VIP-Secure-Netherlands", "🦓 VIP-Zebra")

    fun config(type: String, name: String): JsonObject = JsonParser.parseString(
        """
        {"remarks": "$name", "type": "$type", "inbounds": [{"port": 10808}],
         "outbounds": [
           {"tag": "proxy", "protocol": "vless", "streamSettings": {"network": "raw"},
            "settings": {"address": "server.example", "port": 443, "id": "01234567-89ab-cdef-0123-456789abcdef", "encryption": "none"}},
           {"tag": "direct", "protocol": "freedom"}],
         "routing": {"domainStrategy": "AsIs", "rules": [{"type": "field", "network": "tcp,udp", "outboundTag": "proxy"}]}}
        """
    ).asJsonObject

    fun answer(
        used: Long = 58,
        total: Long = 100,
        days: Double = 17.5,
        vip: Int = 6,
        banned: Boolean = false,
        version: String = "1.0",
        required: Boolean = false,
        link: String = "https://dl.example/app.apk",
    ): ApiAnswer {
        val servers = JsonArray()
        if (!banned) {
            repeat(vip) { servers.add(config("vip", vipNames[it % vipNames.size])) }
            repeat(2) { servers.add(config("nim", "Nim${it + 1} نیم مصرف")) }
        }
        val expire = if (days == 0.0) 0 else NOW + (days * DAY).toLong()
        return ApiAnswer(
            "ali4821",
            """
            {"update": {"windows": {"version": "9.0", "links": {"x64": "https://dl.example/setup.exe"}},
                        "android": {"version": "$version", "required": $required, "links": {"arm64-v8a": "$link", "armeabi-v7a": null}}},
             "account": {"email": "ali4821", "blocked": $banned, "upload": 0, "download": ${used * GIGA}, "total": ${total * GIGA}, "expire": $expire},
             "servers": $servers}
            """.trimIndent(),
        )
    }

    fun newSettings() = Settings(Files.createTempDirectory("goodping").toFile(), Scrambler)
}

/** In place of the one that needs Android. */
internal object Scrambler : Vault {
    override fun seal(data: ByteArray) = ByteArray(data.size) { (data[it].toInt() xor 0x5A).toByte() }

    override fun open(sealed: ByteArray) = seal(sealed)
}

internal class FakeApi : AccountApi {
    var answer = Samples.answer()
    var error: Exception? = null
    var calls = 0
    var proxy: LocalProxy? = null

    /** When set, the answer takes until this ends. */
    var wait: CompletableDeferred<Unit>? = null

    override suspend fun get(user: String?, proxy: LocalProxy?): ApiAnswer {
        calls++
        this.proxy = proxy
        wait?.await()
        error?.let { throw it }
        return if (user == null) answer.copy(user = null) else answer
    }
}

internal class FakeConnection(private val settings: Settings) : Connection {
    override val state = MutableStateFlow<Tunnel?>(Tunnel())
    val log = mutableListOf<String>()
    var failure: Failure? = null

    /** The connection stays in between, until the test says how it goes on. */
    var isSlow = false

    /** The pings by the name of the server. The others are silent. */
    val pings = mutableMapOf<String, Int>()
    var pingWait: CompletableDeferred<Unit>? = null
    private var session = 0L

    override fun start(name: String) {
        log += "start ${settings.loadTarget()?.id}"
        state.value = Tunnel(Status.Connecting, ++session, name)
        if (!isSlow) finish()
    }

    fun finish() {
        val name = state.value!!.name
        state.value = failure?.let { Tunnel(Status.Off, session, name, it) }
            ?: Tunnel(Status.On, session, name, proxy = LocalProxy(10909, "a", "b"))
    }

    override fun stop() {
        log += "stop"
        state.value = Tunnel(Status.Off, ++session)
    }

    fun drop(failure: Failure) {
        state.value = Tunnel(Status.Off, session, state.value!!.name, failure)
    }

    override suspend fun ping(servers: List<Server>, onResult: (Server, Int?) -> Unit) {
        pingWait?.await()
        servers.forEach { onResult(it, pings[it.name]) }
    }
}

internal class FakeUpdater : Updater {
    val log = mutableListOf<String>()
    var error: IOException? = null
    var isRefused = false
    var wait: CompletableDeferred<Unit>? = null

    override fun canInstall(link: String) = link.endsWith(".apk")

    override suspend fun download(link: String, version: String, proxy: LocalProxy?, onProgress: (Int) -> Unit): File {
        log += "download $link"
        onProgress(45)
        wait?.await()
        error?.let { throw it }
        return File("app.apk")
    }

    override fun install(file: File): Boolean {
        log += "install $file"
        return !isRefused
    }

    override fun openBrowser(link: String) {
        log += "browser $link"
    }
}
