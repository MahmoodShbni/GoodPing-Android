package com.goodping.vpn.model

import com.goodping.vpn.account.Account
import com.goodping.vpn.account.AccountApi
import com.goodping.vpn.account.Api
import com.goodping.vpn.account.ApiAnswer
import com.goodping.vpn.account.AppsMode
import com.goodping.vpn.account.Block
import com.goodping.vpn.account.Choices
import com.goodping.vpn.account.LocalProxy
import com.goodping.vpn.account.Server
import com.goodping.vpn.account.Settings
import com.goodping.vpn.account.Target
import com.goodping.vpn.account.UnknownUserException
import com.goodping.vpn.account.UnreachableException
import com.goodping.vpn.account.Update
import com.goodping.vpn.tunnel.Failure
import com.goodping.vpn.tunnel.Status
import com.goodping.vpn.tunnel.Tunnel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException

/** The VPN and what else the app does with servers. */
interface Connection {
    /** Null until it is known. */
    val state: StateFlow<Tunnel?>

    /** Connects to the target in the settings. */
    fun start(name: String)

    fun stop()

    suspend fun ping(servers: List<Server>, onResult: (Server, Int?) -> Unit)
}

interface Updater {
    /** The link is a package that the app can fetch and install. Anything else is for the browser. */
    fun canInstall(link: String): Boolean

    /**
     * @param onProgress from 0 to 100, on any thread.
     * @throws IOException
     */
    suspend fun download(link: String, version: String, proxy: LocalProxy?, onProgress: (Int) -> Unit): File

    /** Has Android ask the user, and then put the new version in place of this one. */
    fun install(file: File): Boolean

    fun openBrowser(link: String)
}

/**
 * What the app does. All of it runs on the main thread, and what takes longer on [io], where one
 * thing comes after the other.
 *
 * @param architecture the first ABI of the device.
 * @param now in Unix seconds.
 * @param mayConnect asks the user for what Android wants to know before the first connection.
 * @param shortestLoad the loading screen stays at least this long, as a flash of it would only be a flicker.
 * @param longestLoad after this long the user may go on with what the API said the last time.
 */
class AppModel(
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val settings: Settings,
    private val api: AccountApi,
    private val connection: Connection,
    private val updater: Updater,
    private val app: String,
    private val version: String,
    private val architecture: String,
    private val now: () -> Long,
    private val mayConnect: suspend () -> Boolean,
    private val shortestLoad: Long = 1_000,
    private val longestLoad: Long = 5_000,
) {
    private class Item(val server: Server) {
        var isTesting = false
        var ping: Int? = null
        var isSilent = false

        fun forget() {
            isTesting = false
            ping = null
            isSilent = false
        }
    }

    private val _screen = MutableStateFlow(Screen(version = version))
    val screen: StateFlow<Screen> = _screen

    private var choices = settings.loadChoices()
    private var account: Account? = null
    private var items: List<Item> = emptyList()

    private var page = Page.Loading
    private var popup = Popup.None
    private var problem: Problem? = null
    private var loginError: LoginError? = null
    private var isLoggingIn = false

    private var refreshing: Job? = null
    private var refreshedAt = 0L
    private var answerTime = 0L
    private var isStale = false
    private var maySkip = false
    private var lastBlock = Block.None

    private var update: Update? = null
    private var postponed: String? = null
    private var updating: Job? = null
    private var updateShare: Int? = null
    private var updateError: UpdateError? = null

    private var before = Tunnel()
    private var connecting: Job? = null

    /** The server that the VPN was last started with. */
    private var connectedTo = ""
    private var testing: Job? = null
    private var haveAppsChanged = false

    private val tunnel: Tunnel get() = connection.state.value ?: Tunnel()
    private val mustUpdate: Boolean get() = update?.required == true

    /** Opens the last account, and asks the API what has changed since. */
    fun start(): Job = go {
        val kept = withContext(io) {
            connectedTo = settings.loadTarget()?.id.orEmpty()
            settings.loadAnswer()
        }
        if (kept != null) {
            open(kept.answer, kept.time)
            withTimeoutOrNull(FIRST_STATE) { connection.state.filterNotNull().first() }
        }
        scope.launch { connection.state.filterNotNull().collect(::follow) }
        when {
            kept == null -> {
                page = Page.Login
                refresh().join()
            }

            tunnel.status == Status.Off -> load()
            else -> {
                page = Page.Home
                refresh().join()
            }
        }
    }

    /** The user comes back to the app, and wants to see how things are now. */
    fun reopen(): Job = go {
        if (now() - refreshedAt < NEW || refreshing?.isActive == true) return@go
        // While connected, nothing stands between the user and the button.
        if (account != null && tunnel.status == Status.Off && page == Page.Home && shownPopup() == Popup.None) {
            load()
        } else {
            refresh().join()
        }
    }

    /** Called every few seconds while the app is open. */
    fun tick(): Job = go {
        checkBlock()
        if (now() - refreshedAt >= REFRESH_EVERY) refresh().join()
    }

    /** Asks the API, and shows that until the answer is here. */
    private suspend fun load() {
        maySkip = false
        problem = null
        page = Page.Loading
        publish()
        val asking = refresh()
        val patience = scope.launch {
            delay(longestLoad)
            maySkip = true
            publish()
        }
        delay(shortestLoad)
        asking.join()
        patience.cancel()
        skipLoading()
    }

    /** On with the last answer. The new one is taken over when it comes. */
    fun skipLoading() {
        if (page == Page.Loading) {
            page = Page.Home
            publish()
        }
    }

    fun login(text: String): Job = go {
        if (isLoggingIn) return@go
        val user = Api.findUser(text)
        loginError = LoginError.Empty.takeIf { user == null }
        if (user == null) return@go
        isLoggingIn = true
        publish()
        try {
            val answer = api.get(user, null)
            refreshedAt = now()
            isStale = false
            lastBlock = Block.None
            open(answer, now())
            page = Page.Home
            checkBlock()
            keep(answer)
        } catch (_: UnknownUserException) {
            loginError = LoginError.UnknownUser
        } catch (_: UnreachableException) {
            loginError = LoginError.Unreachable
        } finally {
            isLoggingIn = false
        }
    }

    fun clearLoginError() = change { loginError = null }

    fun askLogout() = change { popup = Popup.Logout }

    fun logout() {
        disconnect()
        testing?.cancel()
        choices = choices.copy(nim = false, vipServer = "", nimServer = "")
        write {
            settings.forgetAccount()
            settings.saveChoices(it)
        }
        change {
            popup = Popup.None
            account = null
            isStale = false
            problem = null
            items = emptyList()
            page = Page.Login
        }
    }

    fun closePopup() = change { popup = Popup.None }

    fun openSettings() {
        change { page = Page.Settings }
        refresh()
    }

    fun openApps() = change { page = Page.Apps }

    /** @return false where there is nothing to go back to. */
    fun goBack(): Boolean {
        when (page) {
            Page.Apps -> {
                page = Page.Settings
                applyApps()
            }

            Page.Settings -> page = Page.Home
            else -> return false
        }
        publish()
        return true
    }

    fun pickTab(nim: Boolean) = choose(choices.copy(nim = nim))

    fun pickServer(id: String) {
        choose(choices.withServer(id))
        if (tunnel.status != Status.Off && connectedTo != id) connect()
    }

    fun setAutoStart(on: Boolean) = choose(choices.copy(autoStart = on))

    fun setAppsMode(mode: AppsMode) {
        haveAppsChanged = haveAppsChanged || mode != choices.appsMode
        choose(choices.copy(appsMode = mode))
    }

    fun toggleApp(name: String) {
        haveAppsChanged = true
        choose(choices.copy(apps = if (name in choices.apps) choices.apps - name else choices.apps + name))
    }

    /** The VPN takes other apps only when it starts. Called once the user is done with the list. */
    fun applyApps() {
        if (haveAppsChanged) {
            haveAppsChanged = false
            if (tunnel.status != Status.Off) connection.start(tunnel.name)
        }
    }

    /** The big button. */
    fun toggle() {
        if (tunnel.status == Status.Off) connect() else disconnect()
    }

    fun connect(): Job {
        connecting?.cancel()
        return go {
            problem = null
            publish()
            if (mustUpdate) return@go
            if (block() != Block.None) {
                // The subscription may have been renewed a moment ago.
                refresh().join()
                if (account == null || mustUpdate) return@go
                if (block() != Block.None) {
                    showBlock()
                    return@go
                }
            }
            val server = pick()
            if (server == null) {
                problem = Problem.NoServers
                return@go
            }
            if (!mayConnect()) {
                problem = Problem.NotAllowed
                return@go
            }
            withContext(io) { settings.saveTarget(Target(server.id, server.name, server.config)) }
            connectedTo = server.id
            connection.start(server.name)
        }.also { connecting = it }
    }

    fun disconnect() {
        connecting?.cancel()
        connection.stop()
        publish()
    }

    /** The VPN has changed: by this app, or by a notification, the tile, or Android itself. */
    private fun follow(state: Tunnel) {
        val last = before
        before = state
        if (state.status == Status.Off && state.failure != null && state != last) {
            problem = when (state.failure) {
                Failure.Permission -> Problem.NotAllowed
                Failure.Revoked -> Problem.OtherVpn
                Failure.Core -> if (last.status == Status.On) Problem.Dropped else Problem.NotStarted
                Failure.Server -> Problem.ServerSilent
                Failure.Account -> null
            }
        } else if (state.status != Status.Off) {
            problem = null
        }
        publish()
        if (state.status == Status.On && last.status != Status.On) refresh()
    }

    /** Asks for a page through every server of both tabs at once, and writes the time next to it. */
    fun testAll(): Job? {
        if (testing?.isActive == true || items.isEmpty()) return null
        if (block() != Block.None) {
            showBlock()
            publish()
            return null
        }
        val tested = items.associateBy { it.server }
        tested.values.forEach {
            it.forget()
            it.isTesting = true
        }
        return go {
            try {
                connection.ping(tested.keys.toList()) { server, ping ->
                    val item = tested.getValue(server)
                    item.isTesting = false
                    item.ping = ping
                    item.isSilent = ping == null
                    publish()
                }
            } finally {
                tested.values.filter { it.isTesting }.forEach { it.forget() }
                testing = null
            }
        }.also {
            if (it.isActive) testing = it
            publish()
        }
    }

    /** Asks the API. Who comes while it is being asked waits for the same answer. */
    fun refresh(): Job = refreshing?.takeIf { it.isActive } ?: go { refreshNow() }.also {
        refreshing = it
        publish()
    }

    private suspend fun refreshNow() {
        val user = account?.user
        try {
            val answer = api.get(user, tunnel.proxy)
            if (account?.user != user) return
            if (user == null) {
                announce(answer)
                return
            }
            isStale = false
            open(answer, now())
            checkBlock()
            keep(answer)
        } catch (_: UnreachableException) {
            // The servers may still work: the last answer stays.
            isStale = account != null
        } catch (_: UnknownUserException) {
            isStale = account != null
        } finally {
            refreshedAt = now()
            refreshing = null
        }
    }

    private suspend fun keep(answer: ApiAnswer) = withContext(io) {
        try {
            settings.saveAnswer(answer, now())
        } catch (_: IOException) {
            // The disk is full. It is only for the next start.
        }
    }

    /** Takes over what the API says about the versions of the app. */
    private fun announce(answer: ApiAnswer) {
        val new = Update.find(answer.body, app, version, architecture)
        if (new == update) return
        val must = mustUpdate
        update = new
        updating?.cancel()
        updateError = null
        if (mustUpdate && !must) {
            disconnect()
            testing?.cancel()
        }
    }

    private fun open(answer: ApiAnswer, time: Long) {
        announce(answer)
        val new = answer.toAccount()
        account = new
        answerTime = time
        // The items stay as long as their servers do, and keep their pings.
        val old = items.associateBy { it.server.id }
        items = new.servers.map { server ->
            old[server.id]?.takeIf { it.server.config == server.config } ?: Item(server)
        }
        publish()
    }

    /** Of the open tab: the one that the user has picked, as long as it is there. */
    private fun pick(): Server? {
        val servers = items.map { it.server }.filter { it.nim == choices.nim }
        return servers.firstOrNull { it.id == choices.server } ?: servers.firstOrNull()
    }

    private fun block(): Block = account?.block(now()) ?: Block.None

    private fun showBlock() {
        popup = if (block() == Block.Banned) Popup.Banned else Popup.Renew
    }

    /** Once the account is banned, or its time or traffic runs out: disconnects, and says where to ask. */
    private fun checkBlock() {
        val block = block()
        if (block != Block.None && (block != lastBlock || tunnel.status != Status.Off)) {
            disconnect()
            showBlock()
        } else if (block == Block.None && (popup == Popup.Banned || popup == Popup.Renew)) {
            popup = Popup.None
        }
        lastBlock = block
    }

    /** Not now. The settings still offer it, and so does the next start. */
    fun postponeUpdate() {
        updating?.cancel()
        change {
            updateError = null
            postponed = update?.version
        }
    }

    /** The user comes back to it. */
    fun offerUpdate() = change { postponed = null }

    fun installUpdate(): Job? {
        val update = update ?: return null
        if (updating?.isActive == true) return null
        if (!updater.canInstall(update.link)) {
            updater.openBrowser(update.link)
            return null
        }
        updateError = null
        updateShare = 0
        return go {
            try {
                val file = updater.download(update.link, update.version, tunnel.proxy) { share ->
                    scope.launch {
                        if (updateShare != null) change { updateShare = share }
                    }
                }
                if (!updater.install(file)) updateError = UpdateError.Install
            } catch (_: IOException) {
                updateError = UpdateError.Download
            } finally {
                updateShare = null
            }
        }.also { updating = it }
    }

    fun openUpdateInBrowser() {
        update?.let { updater.openBrowser(it.link) }
    }

    private fun choose(new: Choices) {
        if (new != choices) {
            choices = new
            write(settings::saveChoices)
        }
        publish()
    }

    private fun write(what: (Choices) -> Unit) {
        val chosen = choices
        scope.launch(io) {
            try {
                what(chosen)
            } catch (_: IOException) {
                // The disk is full. The choice still holds until the app ends.
            }
        }
    }

    private inline fun change(what: () -> Unit) {
        what()
        publish()
    }

    /** Begins at once, and shows what has come of it. */
    private fun go(what: suspend () -> Unit): Job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            what()
        } finally {
            publish()
        }
    }

    /** One at a time: a required update before all, and an optional one after the others. */
    private fun shownPopup(): Popup = when {
        mustUpdate -> Popup.Update
        popup != Popup.None -> popup
        update != null && postponed != update?.version && page != Page.Loading -> Popup.Update
        else -> Popup.None
    }

    private fun publish() {
        val account = account
        val picked = pick()
        _screen.value = Screen(
            page = page,
            popup = shownPopup(),
            status = tunnel.status,
            serverName = tunnel.name,
            problem = problem,
            nim = choices.nim,
            rows = items.filter { it.server.nim == choices.nim }.map {
                Row(it.server.id, it.server.name, it.server.number, it.server === picked, it.isTesting, it.ping, it.isSilent)
            },
            isTesting = items.any { it.isTesting },
            loginError = loginError,
            isLoggingIn = isLoggingIn,
            isRefreshing = refreshing?.isActive == true,
            isStale = isStale && refreshing?.isActive != true,
            refreshedAt = answerTime,
            maySkip = maySkip,
            user = account?.user.orEmpty(),
            block = block(),
            expire = account?.expire ?: 0,
            daysLeft = account?.daysLeft(now()) ?: 0,
            total = account?.total ?: 0,
            left = account?.left ?: 0,
            version = version,
            update = update,
            updateShare = updateShare,
            updateError = updateError,
            autoStart = choices.autoStart,
            appsMode = choices.appsMode,
            apps = choices.apps,
        )
    }

    private companion object {
        /** All in seconds. */
        const val REFRESH_EVERY = 5 * 60

        /** What came this short a time ago is still new when the app is opened again. */
        const val NEW = 10

        /** The service says how things are almost at once, in milliseconds. */
        const val FIRST_STATE = 2_000L
    }
}
