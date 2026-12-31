package com.goodping.vpn.tunnel

import com.goodping.vpn.account.LocalProxy
import com.google.gson.JsonArray
import com.google.gson.JsonObject

/** The configs of Xray. They go to it in memory, and never to a file. */
internal object CoreConfig {

    /** The server's own outbounds and routing, behind one local port for SOCKS and HTTP. */
    fun tunnel(server: JsonObject, proxy: LocalProxy): String {
        val config = silent()
        config.add("inbounds", JsonArray().apply {
            add(JsonObject().apply {
                addProperty("tag", "socks")
                addProperty("listen", "127.0.0.1")
                addProperty("port", proxy.port)
                addProperty("protocol", "socks")
                add("settings", JsonObject().apply {
                    // Without a password every app on the device could use the port, and find the server.
                    addProperty("auth", "password")
                    add("accounts", JsonArray().apply {
                        add(JsonObject().apply {
                            addProperty("user", proxy.user)
                            addProperty("pass", proxy.password)
                        })
                    })
                    addProperty("udp", true)
                })
            })
        })
        take(server, config, "outbounds", "routing", "dns")
        return config.toString()
    }

    /** Only the way to the server, so that everything asked for goes through it. */
    fun probe(server: JsonObject): String = silent().also { take(server, it, "outbounds") }.toString()

    private fun silent() = JsonObject().apply {
        add("log", JsonObject().apply {
            addProperty("loglevel", "none")
            addProperty("access", "none")
        })
    }

    private fun take(server: JsonObject, config: JsonObject, vararg parts: String) {
        for (part in parts) {
            server.get(part)?.let { config.add(part, it.deepCopy()) }
        }
    }
}
