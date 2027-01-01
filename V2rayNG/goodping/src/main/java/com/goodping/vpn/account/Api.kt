package com.goodping.vpn.account

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

class UnknownUserException : Exception("the API doesn't know this user")

class UnreachableException(cause: Throwable? = null) : Exception("the API can't be reached", cause)

/**
 * The answer of the API, as it came. It is also what is kept for the times the API can't be reached.
 *
 * @property user null for an answer about the newest version only.
 */
data class ApiAnswer(val user: String?, val body: String) {
    fun toAccount(): Account = Account.parse(requireNotNull(user), body)
}

fun interface AccountApi {
    /**
     * @param user null before the login, to ask for the newest version only.
     * @param proxy the local proxy of the app, tried when the API doesn't answer directly.
     * @throws UnknownUserException
     * @throws UnreachableException
     */
    suspend fun get(user: String?, proxy: LocalProxy?): ApiAnswer
}

/**
 * @param app which app this is, as each has updates of its own.
 * @param address where the API is.
 * @param backup a page with nothing but another address of the API, for when the first doesn't answer.
 */
class Api(private val app: String, private val address: String, private val backup: String) : AccountApi {

    override suspend fun get(user: String?, proxy: LocalProxy?): ApiAnswer {
        val link = link(address, app, user)
        var failure: UnreachableException? = null
        for (way in listOfNotNull(NO_PROXY, proxy)) {
            val through = way.takeIf { it !== NO_PROXY }
            if (link != null) {
                try {
                    return fetch(link, user, through, PATIENCE)
                } catch (e: UnreachableException) {
                    failure = e
                }
            }
            if (backup.isNotEmpty()) {
                try {
                    return fetch(findOther(user, through), user, through, BACKUP_TIMEOUT)
                } catch (e: UnreachableException) {
                    failure = e
                }
            }
        }
        throw failure ?: UnreachableException()
    }

    private suspend fun findOther(user: String?, proxy: LocalProxy?): String {
        val (code, text) = try {
            Http.read(Http.client(proxy, BACKUP_TIMEOUT), backup)
        } catch (e: IOException) {
            throw UnreachableException(e)
        }
        return if (code == 200) link(text, app, user) ?: throw UnreachableException() else throw UnreachableException()
    }

    private suspend fun fetch(link: String, user: String?, proxy: LocalProxy?, timeout: Long): ApiAnswer {
        try {
            val (code, body) = Http.read(Http.client(proxy, timeout), link)
            // Any other "not found" comes from something that isn't the API.
            if (code == 404 && body.contains("user not found", ignoreCase = true)) {
                throw UnknownUserException()
            }
            if (code != 200) {
                throw IOException("status $code")
            }
            val answer = ApiAnswer(user, body)
            if (user != null) {
                answer.toAccount()
            } else {
                requireNotNull((JsonParser.parseString(body) as? JsonObject)?.get("update").orNull())
            }
            return answer
        } catch (e: IOException) {
            throw UnreachableException(e)
        } catch (e: RuntimeException) {
            // Not the API: Gson and the checks say so. The end of a coroutine is one as well.
            if (e is java.util.concurrent.CancellationException) throw e
            throw UnreachableException(e)
        }
    }

    companion object {
        /** After this long without an answer, the page with the other address is read. */
        private const val PATIENCE = 4_000L

        private const val BACKUP_TIMEOUT = 10_000L

        private val NO_PROXY = LocalProxy(0, "", "")

        /** The name in a login: the name itself, name@goodping.com, or a link of the API with ?email=name. */
        fun findUser(input: String): String? {
            var text = input.trim()
            if (text.startsWith("http://", true) || text.startsWith("https://", true)) {
                val value = text.substringAfter('?', "").substringBefore('#').split('&')
                    .firstOrNull { it.startsWith("email=", true) }?.substring("email=".length).orEmpty()
                text = runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault("")
            }
            val name = text.substringBefore('@').trim()
            return name.takeIf { it.length in 1..128 && it.none { char -> char.isWhitespace() || char.isISOControl() } }
        }

        /** What to ask at an address, which may also be the one of the subscription. */
        internal fun link(address: String, app: String, user: String?): String? {
            var link = address.trim { it.isWhitespace() || it == '\uFEFF' }
            if (link.isEmpty()) return null
            if ("://" !in link) {
                link = "https://$link"
            }
            link = link.substringBefore('?').trimEnd('/')
            for (page in listOf("/sub", "/app")) {
                if (link.endsWith(page, ignoreCase = true)) {
                    link = link.dropLast(page.length)
                }
            }
            link += "/app?app=$app"
            if (user != null) {
                link += "&email=" + URLEncoder.encode(user, "UTF-8").replace("+", "%20")
            }
            val uri = runCatching { URI(link) }.getOrNull() ?: return null
            return link.takeIf { uri.scheme?.lowercase() in setOf("http", "https") && !uri.host.isNullOrEmpty() }
        }
    }
}
