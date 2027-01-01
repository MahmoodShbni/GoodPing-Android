package com.goodping.vpn

import com.goodping.vpn.account.Account
import com.goodping.vpn.account.Api
import com.goodping.vpn.account.AppsMode
import com.goodping.vpn.account.Block
import com.goodping.vpn.account.Choices
import com.goodping.vpn.account.LocalProxy
import com.goodping.vpn.account.Settings
import com.goodping.vpn.account.Target
import com.goodping.vpn.account.Texts
import com.goodping.vpn.account.Update
import com.goodping.vpn.tunnel.CoreConfig
import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneId

class AccountTest {

    @Test
    fun readsAnAccount() {
        val account = Samples.answer().toAccount()
        assertEquals(6, account.servers.count { !it.nim })
        assertEquals(2, account.servers.count { it.nim })
        assertEquals("🌐 VIP-A1", account.servers[0].name)
        assertEquals(18, account.daysLeft(Samples.NOW))
        assertEquals(42 * Samples.GIGA, account.left)
        assertEquals(Block.None, account.block(Samples.NOW))
    }

    @Test
    fun knowsTheEnd() {
        fun block(answer: com.goodping.vpn.account.ApiAnswer) = answer.toAccount().block(Samples.NOW)
        assertEquals(Block.Traffic, block(Samples.answer(used = 100)))
        assertEquals(Block.Time, block(Samples.answer(days = -0.1)))
        assertEquals(Block.Banned, block(Samples.answer(banned = true, days = -0.1)))
        assertEquals(0, Samples.answer(days = -0.1).toAccount().daysLeft(Samples.NOW))
        // Zero stands for no limit.
        assertEquals(Block.None, block(Samples.answer(used = 500, total = 0, days = 0.0)))
    }

    @Test
    fun namesTheServers() {
        val servers = """[{"type": "VIP", "remarks": "A", "outbounds": []}, {"remarks": " A ", "outbounds": []},
            {"type": "nim", "remarks": "A", "outbounds": []}, {"type": "vip", "remarks": null, "outbounds": []},
            {"type": "other", "outbounds": []}, {"type": "vip"}, 7]"""
        val account = Account.parse("a", """{"account": {"expire": null}, "servers": $servers}""")
        assertEquals(listOf("vip:A", "vip:A#2", "nim:A", "vip:"), account.servers.map { it.id })
        assertEquals(3, account.servers.last().number)
        assertEquals(0L, account.expire)
    }

    @Test
    fun findsTheUser() {
        assertEquals("ali4821", Api.findUser("ali4821"))
        assertEquals("ali4821", Api.findUser("  ali4821@goodping.com "))
        assertEquals("ali4821", Api.findUser("https://api.example.com/sub?b64=1&email=ali4821"))
        assertEquals("a b".take(1), Api.findUser("https://api.example.com/sub?email=a%40goodping.com"))
        for (wrong in listOf("", "two words", "https://api.example.com/sub", "@goodping.com")) {
            assertNull(Api.findUser(wrong), wrong)
        }
    }

    @Test
    fun findsTheLink() {
        fun link(address: String) = Api.link(address, "sidevpn", "a&b c")
        assertEquals("https://api.example.com/app?app=sidevpn&email=a%26b%20c", link("https://api.example.com"))
        assertEquals("https://api.example.com/app?app=sidevpn&email=a%26b%20c", link("\uFEFFapi.example.com/\n"))
        assertEquals("http://1.2.3.4:8080/app?app=sidevpn&email=a%26b%20c", link("http://1.2.3.4:8080"))
        assertEquals("http://1.2.3.4:8080/app?app=sidevpn&email=a%26b%20c", link("http://1.2.3.4:8080/sub?email=USERNAME"))
        assertEquals("https://example.com/api/app?app=sidevpn&email=a%26b%20c", link("https://example.com/api/app/"))
        assertNull(link(""))
        assertNull(link("<!DOCTYPE html>\n<html>"))
        assertEquals("https://api.example.com/app?app=goodping", Api.link("api.example.com", "goodping", null))
    }

    @Test
    fun comparesVersions() {
        assertTrue(Update.compare("1.1", "1.0") > 0)
        assertTrue(Update.compare("v1.10", "1.9") > 0)
        assertEquals(0, Update.compare("1.0", "1"))
        assertTrue(Update.compare("1.0.1", "1.0") > 0)
        assertTrue(Update.compare("0.9", "1.0") < 0)
    }

    @Test
    fun findsTheUpdateForThisDevice() {
        val body = Samples.answer(version = "v1.1", required = true).body
        assertEquals(Update("1.1", true, "https://dl.example/app.apk"), Update.find(body, "goodping", "1.0", "arm64-v8a"))
        assertNull(Update.find(body, "goodping", "1.1", "arm64-v8a"))
        // No link for this one.
        assertNull(Update.find(body, "goodping", "1.0", "armeabi-v7a"))
        assertNull(Update.find(body, "goodping", "1.0", "x86_64"))
        // A mistake there must not keep anyone from connecting.
        for (wrong in listOf("", "[]", "{}", """{"update": 7}""", """{"update": {"android": {"version": "new", "links": {"a": "https://a.b"}}}}""")) {
            assertNull(Update.find(wrong, "goodping", "1.0", "a"), wrong)
        }
        assertNull(Update.find(Samples.answer(version = "1.1", link = "file:///a.apk").body, "goodping", "1.0", "arm64-v8a"))
    }

    /** Not even from an API that doesn't know this app yet. */
    @Test
    fun leavesTheUpdateOfTheOtherAppAlone() {
        val body = Samples.answer(version = "1.1", required = true).body
        assertNull(Update.find(body, "sidevpn", "1.0", "arm64-v8a"))
        val other = body.replaceFirst("{", "{\"app\": \"sidevpn\", ")
        assertEquals("1.1", Update.find(other, "sidevpn", "1.0", "arm64-v8a")?.version)
        assertNull(Update.find(other, "goodping", "1.0", "arm64-v8a"))
    }

    @Test
    fun writesPersianDates() {
        fun check(year: Int, month: Int, day: Int, persian: Texts.Day) =
            assertEquals(persian, Texts.persian(LocalDate.of(year, month, day)))
        check(2026, 12, 22, Texts.Day(1405, 10, 1))
        check(2026, 12, 21, Texts.Day(1405, 9, 30))
        check(2025, 3, 20, Texts.Day(1403, 12, 30))
        check(2025, 3, 21, Texts.Day(1404, 1, 1))
        check(2024, 3, 20, Texts.Day(1403, 1, 1))
        check(2021, 3, 20, Texts.Day(1399, 12, 30))
        check(2021, 3, 21, Texts.Day(1400, 1, 1))
        check(2027, 3, 21, Texts.Day(1406, 1, 1))
        check(2028, 3, 20, Texts.Day(1407, 1, 1))
        check(2029, 3, 20, Texts.Day(1408, 1, 1))
        check(2030, 3, 20, Texts.Day(1408, 12, 30))
        check(2030, 3, 21, Texts.Day(1409, 1, 1))
        check(1979, 2, 11, Texts.Day(1357, 11, 22))
        check(2026, 9, 22, Texts.Day(1405, 6, 31))
        check(2026, 9, 23, Texts.Day(1405, 7, 1))
    }

    @Test
    fun writesTimesAndSizes() {
        val tehran = ZoneId.of("Asia/Tehran")
        assertEquals(Texts.Moment("۱۵:۳۰", null), Texts.moment(Samples.NOW, Samples.NOW + 60, tehran))
        assertEquals(
            Texts.Moment("۱۵:۳۰", Texts.Day(1405, 10, 1)), Texts.moment(Samples.NOW, Samples.NOW + Samples.DAY, tehran)
        )
        assertEquals(Texts.Size("۴۲", true), Texts.size(42 * Samples.GIGA + 7))
        assertEquals(Texts.Size("۳٫۵", true), Texts.size((3.59 * Samples.GIGA).toLong()))
        assertEquals(Texts.Size("۳", true), Texts.size(3 * Samples.GIGA))
        assertEquals(Texts.Size("۵۱۲", false), Texts.size(Samples.GIGA / 2))
        assertEquals(Texts.Size("۰", false), Texts.size(1000))
    }

    @Test
    fun keepsWhatItIsGiven() {
        val folder = Files.createTempDirectory("goodping").toFile()
        val settings = Settings(folder, Scrambler)
        assertEquals(Choices(), settings.loadChoices())
        assertNull(settings.loadAnswer())
        assertNull(settings.loadTarget())

        val choices = Choices(true, "vip:🌐 A", "nim:B", AppsMode.Except, setOf("com.example.a", "com.example.b"), true)
        settings.saveChoices(choices)
        settings.saveAnswer(Samples.answer(), Samples.NOW)
        val config = Samples.config("vip", "A")
        settings.saveTarget(Target("vip:A", "A", config))

        val again = Settings(folder, Scrambler)
        assertEquals(choices, again.loadChoices())
        assertEquals(Samples.answer(), again.loadAnswer()?.answer)
        assertEquals(Samples.NOW, again.loadAnswer()?.time)
        assertEquals(Target("vip:A", "A", config), again.loadTarget())
        // Nobody finds the servers in the files.
        for (file in folder.listFiles()!!) {
            assertFalse(file.readText().contains("server.example"), file.name)
        }

        again.forgetAccount()
        assertNull(settings.loadAnswer())
        assertNull(settings.loadTarget())
        folder.resolve("choices.json").writeText("{")
        assertEquals(Choices(), settings.loadChoices())
        assertEquals(1, folder.listFiles()!!.size)
    }

    @Test
    fun makesTheConfigs() {
        val server = Samples.config("vip", "A")
        val config = JsonParser.parseString(CoreConfig.tunnel(server, LocalProxy(20001, "me", "secret"))).asJsonObject
        val inbounds = config.getAsJsonArray("inbounds")
        assertEquals(1, inbounds.size())
        val inbound = inbounds[0].asJsonObject
        assertEquals("127.0.0.1", inbound.get("listen").asString)
        assertEquals(20001, inbound.get("port").asInt)
        assertEquals("password", inbound.getAsJsonObject("settings").get("auth").asString)
        assertEquals(server.get("outbounds"), config.get("outbounds"))
        assertEquals(server.get("routing"), config.get("routing"))
        assertEquals("none", config.getAsJsonObject("log").get("access").asString)
        assertNull(config.get("remarks"))

        val probe = JsonParser.parseString(CoreConfig.probe(server)).asJsonObject
        assertEquals(setOf("log", "outbounds"), probe.keySet())
        assertNotNull(server.get("inbounds"))
    }
}
