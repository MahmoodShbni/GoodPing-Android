package com.goodping.vpn.tunnel

import android.os.Bundle
import com.goodping.vpn.account.LocalProxy

enum class Status { Off, Connecting, On }

/** Why a connection has ended, other than by the user. */
enum class Failure {
    /** Nothing comes back through the server. */
    Server,

    /** Xray or the network adapter doesn't start. */
    Core,

    /** Android hasn't allowed the app to be a VPN. */
    Permission,

    /** Another VPN app has taken over. */
    Revoked,

    /** The account is banned or at its end, or the app needs an update. */
    Account,
}

/**
 * The state of the VPN. The service makes it, and everything else follows.
 *
 * @property session of the start or stop that it belongs to: a later one has a larger number.
 * @property name of the server, as the user knows it.
 * @property proxy the local proxy, while there is one.
 */
data class Tunnel(
    val status: Status = Status.Off,
    val session: Long = 0,
    val name: String = "",
    val failure: Failure? = null,
    val proxy: LocalProxy? = null,
) {
    internal fun toBundle() = Bundle().apply {
        putString("status", status.name)
        putLong("session", session)
        putString("name", name)
        putString("failure", failure?.name)
        proxy?.let {
            putInt("port", it.port)
            putString("user", it.user)
            putString("password", it.password)
        }
    }

    internal companion object {
        fun of(bundle: Bundle) = Tunnel(
            status = Status.valueOf(bundle.getString("status")!!),
            session = bundle.getLong("session"),
            name = bundle.getString("name").orEmpty(),
            failure = bundle.getString("failure")?.let(Failure::valueOf),
            proxy = bundle.getInt("port").takeIf { it > 0 }?.let {
                LocalProxy(it, bundle.getString("user").orEmpty(), bundle.getString("password").orEmpty())
            },
        )
    }
}
