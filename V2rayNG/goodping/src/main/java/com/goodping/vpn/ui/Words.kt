package com.goodping.vpn.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import com.goodping.vpn.R
import com.goodping.vpn.account.AppsMode
import com.goodping.vpn.account.Block
import com.goodping.vpn.account.Texts
import com.goodping.vpn.model.LoginError
import com.goodping.vpn.model.Problem
import com.goodping.vpn.model.Row
import com.goodping.vpn.model.Screen
import com.goodping.vpn.tunnel.Status
import com.goodping.vpn.unixNow
import java.time.ZoneId

// What the screens say, in the words of the resources.

@Composable
internal fun label(row: Row): String =
    row.name.ifEmpty { stringResource(R.string.server_number, Texts.digits(row.number)) }

@Composable
internal fun status(status: Status): String = stringResource(
    when (status) {
        Status.On -> R.string.on
        Status.Connecting -> R.string.connecting
        Status.Off -> R.string.off
    }
)

/** The line below the status. */
@Composable
internal fun hint(screen: Screen): String = when {
    screen.status == Status.On -> stringResource(R.string.hint_on, screen.serverName)
    screen.status == Status.Connecting -> stringResource(R.string.hint_connecting, screen.serverName)
    screen.problem != null -> stringResource(
        when (screen.problem) {
            Problem.NoServers -> R.string.problem_no_servers
            Problem.ServerSilent -> R.string.problem_server
            Problem.NotStarted -> R.string.problem_core
            Problem.NotAllowed -> R.string.problem_permission
            Problem.OtherVpn -> R.string.problem_other_vpn
            Problem.Dropped -> R.string.problem_dropped
        }
    )

    screen.isStale -> stringResource(R.string.problem_stale)
    else -> stringResource(R.string.hint_off)
}

@Composable
internal fun loginError(error: LoginError): String = stringResource(
    when (error) {
        LoginError.Empty -> R.string.error_email_empty
        LoginError.UnknownUser -> R.string.error_email_unknown
        LoginError.Unreachable -> R.string.error_unreachable
    }
)

@Composable
internal fun blockTitle(block: Block): String = stringResource(
    when (block) {
        Block.Banned -> R.string.banned
        Block.Time -> R.string.time_over
        else -> R.string.traffic_over
    }
)

@Composable
internal fun unit(size: Texts.Size): String = stringResource(if (size.isGiga) R.string.gigabytes else R.string.megabytes)

@Composable
internal fun date(day: Texts.Day): String = stringResource(
    R.string.date, Texts.digits(day.day), stringArrayResource(R.array.months)[day.month - 1], Texts.digits(day.year)
)

@Composable
internal fun freshness(screen: Screen): String {
    if (screen.isRefreshing) return stringResource(R.string.freshness_refreshing)
    if (screen.isStale) return stringResource(R.string.freshness_stale)
    val moment = Texts.moment(screen.refreshedAt, unixNow(), ZoneId.systemDefault())
    return if (moment.day == null) {
        stringResource(R.string.freshness_today, moment.clock)
    } else {
        stringResource(R.string.freshness_day, date(moment.day), moment.clock)
    }
}

/** What the choice of the apps comes to. */
@Composable
internal fun apps(screen: Screen): String {
    val count = Texts.digits(screen.apps.size)
    return when {
        screen.appsMode == AppsMode.All || screen.apps.isEmpty() -> stringResource(R.string.apps_all)
        screen.appsMode == AppsMode.Only -> stringResource(R.string.apps_only, count)
        else -> stringResource(R.string.apps_except, count)
    }
}
