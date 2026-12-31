package com.goodping.vpn.account

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** Which apps go through the VPN. */
enum class AppsMode { All, Only, Except }

/** What the user has chosen. */
data class Choices(
    val nim: Boolean = false,
    /** The picked server of each tab, by [Server.id]. */
    val vipServer: String = "",
    val nimServer: String = "",
    val appsMode: AppsMode = AppsMode.All,
    /** The packages for [AppsMode.Only] and [AppsMode.Except]. */
    val apps: Set<String> = emptySet(),
    /** Connects once the device has started. */
    val autoStart: Boolean = false,
) {
    val server: String get() = if (nim) nimServer else vipServer

    fun withServer(id: String) = if (nim) copy(nimServer = id) else copy(vipServer = id)
}

/** @property time when the answer came, in Unix seconds. */
data class KeptAnswer(val answer: ApiAnswer, val time: Long)

/** The server to connect to. It stays the same until the user connects to another. */
data class Target(val id: String, val name: String, val config: JsonObject)

/**
 * What the app keeps between two runs, in one folder for its processes: that of the screens, which
 * writes everything, and that of the VPN, which reads it and writes newer answers of the API.
 */
class Settings(private val folder: File, private val vault: Vault) {

    fun loadChoices(): Choices {
        return try {
            val json = JsonParser.parseString(File(folder, CHOICES).readText()).asJsonObject
            Choices(
                nim = json.get("nim").asBoolean,
                vipServer = json.get("vipServer").asString,
                nimServer = json.get("nimServer").asString,
                appsMode = AppsMode.valueOf(json.get("appsMode").asString),
                apps = json.getAsJsonArray("apps").map { it.asString }.toSet(),
                autoStart = json.get("autoStart").asBoolean,
            )
        } catch (_: IOException) {
            // The first start.
            Choices()
        } catch (_: RuntimeException) {
            // A damaged file: from the beginning.
            Choices()
        }
    }

    fun saveChoices(choices: Choices) {
        val json = JsonObject().apply {
            addProperty("nim", choices.nim)
            addProperty("vipServer", choices.vipServer)
            addProperty("nimServer", choices.nimServer)
            addProperty("appsMode", choices.appsMode.name)
            add("apps", JsonArray().apply { choices.apps.forEach(::add) })
            addProperty("autoStart", choices.autoStart)
        }
        write(CHOICES, json.toString().toByteArray())
    }

    fun loadAnswer(): KeptAnswer? = open(ACCOUNT) { json ->
        KeptAnswer(ApiAnswer(json.get("user").asString, json.get("body").asString), json.get("time").asLong)
            .also { it.answer.toAccount() }
    }

    fun saveAnswer(answer: ApiAnswer, time: Long) = seal(ACCOUNT, JsonObject().apply {
        addProperty("user", answer.user)
        addProperty("body", answer.body)
        addProperty("time", time)
    })

    fun loadTarget(): Target? = open(TARGET) { json ->
        Target(json.get("id").asString, json.get("name").asString, json.getAsJsonObject("config"))
    }

    fun saveTarget(target: Target) = seal(TARGET, JsonObject().apply {
        addProperty("id", target.id)
        addProperty("name", target.name)
        add("config", target.config)
    })

    /** After a logout nothing about the account is left. */
    fun forgetAccount() {
        File(folder, ACCOUNT).delete()
        File(folder, TARGET).delete()
    }

    private fun seal(name: String, json: JsonObject) = write(name, vault.seal(json.toString().toByteArray()))

    private fun <T> open(name: String, read: (JsonObject) -> T): T? {
        return try {
            vault.open(File(folder, name).readBytes())?.let { read(JsonParser.parseString(String(it)).asJsonObject) }
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            // Written by another version of the app, or damaged.
            null
        }
    }

    /** Whoever reads gets the old file or the new one, and never a part of it. */
    private fun write(name: String, data: ByteArray) {
        folder.mkdirs()
        val next = File.createTempFile(name, ".new", folder)
        try {
            FileOutputStream(next).use {
                it.write(data)
                it.fd.sync()
            }
            if (!next.renameTo(File(folder, name))) throw IOException("can't write $name")
        } finally {
            next.delete()
        }
    }

    private companion object {
        const val CHOICES = "choices.json"
        const val ACCOUNT = "account"
        const val TARGET = "target"
    }
}
