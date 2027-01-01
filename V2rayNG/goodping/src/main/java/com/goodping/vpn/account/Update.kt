package com.goodping.vpn.account

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URI

/**
 * A newer version of the app than this one, as the API announces it.
 *
 * @property required until it is installed, the app is of no use.
 */
data class Update(val version: String, val required: Boolean, val link: String) {
    companion object {
        /**
         * @param app the answer has to be for this app. One that names none is for GoodPing VPN, which was alone once.
         * @param architecture the first ABI of the device, which is also the name of its link.
         * @return null when the answer has nothing newer, or no link for this kind of device.
         */
        fun find(body: String, app: String, current: String, architecture: String): Update? {
            return try {
                val answer = JsonParser.parseString(body) as? JsonObject ?: return null
                if ((answer.get("app").orNull()?.asString ?: "goodping") != app) return null
                val android = answer.getAsJsonObject("update")?.getAsJsonObject("android") ?: return null
                val version = android.get("version").orNull()?.asString?.trim().orEmpty()
                val link = android.getAsJsonObject("links")?.get(architecture).orNull()?.asString?.trim().orEmpty()
                if (compare(version, current) > 0 && isWebLink(link)) {
                    Update(plain(version), android.get("required").orNull()?.asBoolean == true, link)
                } else {
                    null
                }
            } catch (_: RuntimeException) {
                // A mistake there must not keep anyone from connecting.
                null
            }
        }

        /** By the numbers: 1.10 is newer than 1.9, and 1.0 the same as 1. */
        internal fun compare(one: String, other: String): Int {
            fun numbers(version: String) = plain(version).split('.').map {
                require(it.isNotEmpty() && it.all { digit -> digit in '0'..'9' }) { "not a version" }
                it.toInt()
            }

            val a = numbers(one)
            val b = numbers(other)
            for (i in 0 until maxOf(a.size, b.size)) {
                val order = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 })
                if (order != 0) return order
            }
            return 0
        }

        private fun plain(version: String) = version.trimStart('v', 'V')

        private fun isWebLink(link: String): Boolean {
            val uri = runCatching { URI(link) }.getOrNull() ?: return false
            return uri.scheme?.lowercase() in setOf("http", "https") && !uri.host.isNullOrEmpty()
        }
    }
}
