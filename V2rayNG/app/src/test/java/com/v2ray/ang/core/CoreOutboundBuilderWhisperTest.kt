package com.v2ray.ang.core

import com.google.gson.JsonObject
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.fmt.VlessFmt
import com.v2ray.ang.util.JsonUtil
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CoreOutboundBuilderWhisperTest {

    private val key = "A6EHv_POEL4dcN0Y50vAmWfk1jCbpQ1fHdyGZBJVMbg"
    private val link = "vless://01234567-89ab-cdef-0123-456789abcdef@8.8.8.8:53?type=tcp&security=none" +
        "&encryption=none&headerType=whisper&host=cdn.akamai.net&path=$key#node"
    private val mask = """{"tcp":[{"type":"whisper","settings":{"domain":"a.example"}}]}"""

    private fun parse(uri: String): ProfileItem = requireNotNull(VlessFmt.parse(uri))

    private fun stream(profile: ProfileItem): JsonObject {
        val outbound = requireNotNull(CoreOutboundBuilder.convert(profile))
        return requireNotNull(JsonUtil.parseString(JsonUtil.toJson(outbound))).getAsJsonObject("streamSettings")
    }

    private fun tcpMasks(stream: JsonObject) = stream.getAsJsonObject("finalmask").getAsJsonArray("tcp").map { it.asJsonObject }

    @Test
    fun linkBecomesAWhisperMaskOnPlainTcp() {
        val stream = stream(parse(link))

        assertEquals("tcp", stream["network"].asString)
        assertFalse(stream.has("security"))
        val whisper = tcpMasks(stream).single()
        assertEquals("whisper", whisper["type"].asString)
        assertEquals("cdn.akamai.net", whisper.getAsJsonObject("settings")["domain"].asString)
        assertEquals(key, whisper.getAsJsonObject("settings")["key"].asString)
        assertEquals("none", stream.getAsJsonObject("tcpSettings").getAsJsonObject("header")["type"].asString)
    }

    @Test
    fun exportedLinkKeepsDomainAndKey() {
        val again = parse(AppConfig.VLESS + VlessFmt.toUri(parse(link)))

        assertEquals(AppConfig.HEADER_TYPE_WHISPER, again.headerType)
        assertEquals("cdn.akamai.net", again.host)
        assertEquals(key, again.path)
    }

    @Test
    fun echoLinkBecomesAnEchoMaskWithoutADomain() {
        val profile = parse(link.replace("headerType=whisper", "headerType=echo"))

        val echo = tcpMasks(stream(profile)).single()
        assertEquals("echo", echo["type"].asString)
        assertEquals(key, echo.getAsJsonObject("settings")["key"].asString)
        assertFalse(echo.getAsJsonObject("settings").has("domain"))
        assertTrue(CoreOutboundBuilder.usesWhisper(profile))

        val again = parse(AppConfig.VLESS + VlessFmt.toUri(profile))
        assertEquals(AppConfig.HEADER_TYPE_ECHO, again.headerType)
        assertEquals(key, again.path)
    }

    @Test
    fun whisperDomainIsNotUsedAsServerName() {
        val profile = parse(link).apply {
            security = AppConfig.REALITY
            publicKey = "key"
            host = "cdn.akamai.net"
        }

        assertFalse(stream(profile).getAsJsonObject("realitySettings").has("serverName"))
    }

    @Test
    fun whisperComesBeforeOtherTcpMasksAndOnlyOnce() {
        val other = """{"tcp":[{"type":"fragment"}],"udp":[]}"""

        val masks = tcpMasks(stream(parse(link).apply { finalMask = other }))
        assertEquals(listOf("whisper", "fragment"), masks.map { it["type"].asString })

        val own = tcpMasks(stream(parse(link).apply { finalMask = mask })).single()
        assertEquals("a.example", own.getAsJsonObject("settings")["domain"].asString)
    }

    @Test
    fun usesWhisperRecognizesHeaderTypeAndMaskJson() {
        fun vless(change: ProfileItem.() -> Unit) = ProfileItem.create(EConfigType.VLESS).apply(change)

        assertTrue(CoreOutboundBuilder.usesWhisper(parse(link)))
        assertTrue(CoreOutboundBuilder.usesWhisper(vless { network = "tcp"; finalMask = mask }))
        assertFalse(CoreOutboundBuilder.usesWhisper(vless { network = "ws"; headerType = "whisper" }))
        assertFalse(CoreOutboundBuilder.usesWhisper(vless { network = "tcp"; headerType = "none" }))
        assertFalse(CoreOutboundBuilder.usesWhisper(vless { network = "tcp"; finalMask = """{"tcp":[{"type":"fragment"}]}""" }))
    }
}
