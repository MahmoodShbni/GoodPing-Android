package com.goodping.vpn.model

import com.goodping.vpn.account.AppsMode
import com.goodping.vpn.account.Block
import com.goodping.vpn.account.Update
import com.goodping.vpn.tunnel.Status

enum class Page {
    /** There is an account, and the API is being asked about it. */
    Loading,
    Login,
    Home,
    Settings,
    Apps,
}

enum class Popup { None, Banned, Renew, Logout, Update }

enum class LoginError { Empty, UnknownUser, Unreachable }

/** Why there is no connection, for the line below the button. */
enum class Problem {
    NoServers,
    ServerSilent,
    NotStarted,
    NotAllowed,
    OtherVpn,
    Dropped,
}

enum class UpdateError { Download, Install }

/** A server as the user sees it: its name and its ping, and nothing else about it. */
data class Row(
    val id: String,
    val name: String,
    /** Stands in for a missing name. */
    val number: Int,
    val isPicked: Boolean,
    val isTesting: Boolean,
    /** In milliseconds. */
    val ping: Int?,
    /** The last test got no answer. */
    val isSilent: Boolean,
)

/** Everything the screens show. */
data class Screen(
    val page: Page = Page.Loading,
    val popup: Popup = Popup.None,

    val status: Status = Status.Off,
    /** Of the server that is connected, or about to be. */
    val serverName: String = "",
    val problem: Problem? = null,

    val nim: Boolean = false,
    val rows: List<Row> = emptyList(),
    val isTesting: Boolean = false,

    val loginError: LoginError? = null,
    val isLoggingIn: Boolean = false,

    val isRefreshing: Boolean = false,
    /** The last time the API was asked, there was no answer. */
    val isStale: Boolean = false,
    /** When the last answer came, in Unix seconds. */
    val refreshedAt: Long = 0,
    /** The user may go on with what the API said the last time. */
    val maySkip: Boolean = false,

    val user: String = "",
    val block: Block = Block.None,
    /** In Unix seconds, 0 for no limit. */
    val expire: Long = 0,
    val daysLeft: Int = 0,
    /** In bytes, 0 for no limit. */
    val total: Long = 0,
    val left: Long = 0,

    val version: String = "",
    val update: Update? = null,
    /** How much of the update is here, from 0 to 100. Null when it isn't being downloaded. */
    val updateShare: Int? = null,
    val updateError: UpdateError? = null,

    val autoStart: Boolean = false,
    val appsMode: AppsMode = AppsMode.All,
    val apps: Set<String> = emptySet(),
) {
    val mustUpdate: Boolean get() = update?.required == true
    val hasError: Boolean get() = status == Status.Off && (problem != null || isStale)
}
