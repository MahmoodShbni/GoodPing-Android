package com.goodping.vpn.account

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlin.math.ceil

/**
 * One server of the user.
 *
 * @property id stays the same as long as the server keeps its name.
 * @property name the name the API gives it, for the user to see.
 * @property number its place among those of its kind, from 1. It stands in for a missing name.
 * @property config an Xray config. Nothing in it is for the user to see.
 */
class Server(val id: String, val nim: Boolean, val name: String, val number: Int, val config: JsonObject)

/** Why an account can't connect. */
enum class Block { None, Banned, Time, Traffic }

/** What the API says about one user: the servers, the traffic and the time. */
class Account(
    val user: String,
    val isBanned: Boolean,
    /** In bytes. */
    val used: Long,
    /** In bytes, 0 for no limit. */
    val total: Long,
    /** In Unix seconds, 0 for no limit. */
    val expire: Long,
    val servers: List<Server>,
) {
    val left: Long get() = (total - used).coerceAtLeast(0)

    fun isExpired(now: Long): Boolean = expire in 1..now

    fun daysLeft(now: Long): Int = ceil((expire - now) / 86400.0).coerceIn(0.0, 99999.0).toInt()

    fun block(now: Long): Block = when {
        isBanned -> Block.Banned
        isExpired(now) -> Block.Time
        total in 1..used -> Block.Traffic
        else -> Block.None
    }

    companion object {
        /**
         * @param body the "account" with its numbers, and the "servers": Xray configs, each with a
         * "type": "vip" or "nim".
         * @throws RuntimeException when it is something else.
         */
        fun parse(user: String, body: String): Account {
            val answer = JsonParser.parseString(body).asJsonObject
            val account = answer.get("account").asJsonObject
            fun number(name: String): Long = account.get(name).orNull()?.asLong?.coerceIn(0, Long.MAX_VALUE / 4) ?: 0

            val servers = mutableListOf<Server>()
            for (config in answer.get("servers").asJsonArray) {
                if (config !is JsonObject || config.get("outbounds") !is JsonArray) continue
                val nim = when (config.get("type").orNull()?.asString?.lowercase() ?: "vip") {
                    "vip" -> false
                    "nim" -> true
                    else -> continue
                }
                val name = config.get("remarks").orNull()?.asString?.trim().orEmpty()
                val twins = servers.count { it.nim == nim && it.name == name }
                servers += Server(
                    id = "${if (nim) "nim" else "vip"}:$name" + if (twins > 0) "#${twins + 1}" else "",
                    nim = nim,
                    name = name,
                    number = servers.count { it.nim == nim } + 1,
                    config = config,
                )
            }
            return Account(
                user = user,
                isBanned = account.get("blocked").orNull()?.asBoolean == true,
                used = number("upload") + number("download"),
                total = number("total"),
                expire = number("expire"),
                servers = servers,
            )
        }
    }
}

internal fun JsonElement?.orNull(): JsonElement? = this?.takeUnless { it.isJsonNull }
