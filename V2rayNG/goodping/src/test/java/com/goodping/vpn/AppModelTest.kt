package com.goodping.vpn

import com.goodping.vpn.account.AppsMode
import com.goodping.vpn.account.UnknownUserException
import com.goodping.vpn.account.UnreachableException
import com.goodping.vpn.model.AppModel
import com.goodping.vpn.model.LoginError
import com.goodping.vpn.model.Page
import com.goodping.vpn.model.Popup
import com.goodping.vpn.model.Problem
import com.goodping.vpn.model.Screen
import com.goodping.vpn.model.UpdateError
import com.goodping.vpn.tunnel.Failure
import com.goodping.vpn.tunnel.Status
import com.goodping.vpn.tunnel.Tunnel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException

class AppModelTest {

    private val api = FakeApi()
    private val settings = Samples.newSettings()
    private val connection = FakeConnection(settings)
    private val updater = FakeUpdater()
    private var now = Samples.NOW
    private var isAllowed = true

    /** Runs a test with everything on one thread, as in the app. */
    private fun check(test: suspend Run.() -> Unit) = runBlocking {
        val job = Job()
        Run(CoroutineScope(coroutineContext + job)).test()
        job.cancel()
    }

    private inner class Run(val scope: CoroutineScope) {
        fun newModel() = AppModel(
            scope = scope,
            io = Dispatchers.Unconfined,
            settings = settings,
            api = api,
            connection = connection,
            updater = updater,
            app = "goodping",
            version = "1.0",
            architecture = "arm64-v8a",
            now = { now },
            mayConnect = { isAllowed },
            shortestLoad = 0,
            longestLoad = 50,
        )

        suspend fun loggedIn(): AppModel {
            val model = newModel()
            model.start().join()
            model.login("ali4821").join()
            return model
        }

        suspend fun eventually(what: String, isSo: () -> Boolean) {
            repeat(200) {
                if (isSo()) return
                delay(10)
            }
            assertTrue(isSo(), what)
        }
    }

    private val AppModel.now: Screen get() = screen.value

    private suspend fun AppModel.connected() {
        connect().join()
        delay(1)
        assertEquals(Status.On, now.status)
    }

    @Test
    fun logsInAndOut() = check {
        val model = loggedIn()
        assertEquals(Page.Home, model.now.page)
        assertEquals("ali4821", model.now.user)
        assertEquals(6, model.now.rows.size)
        assertEquals("🌐 VIP-A2", model.now.rows[1].name)
        model.pickTab(true)
        assertEquals(2, model.now.rows.size)

        model.connected()
        model.askLogout()
        assertEquals(Popup.Logout, model.now.popup)
        model.logout()
        assertEquals(Page.Login, model.now.page)
        assertEquals(Popup.None, model.now.popup)
        assertEquals(Status.Off, model.now.status)
        assertEquals("stop", connection.log.last())
        assertNull(settings.loadAnswer())
        assertNull(settings.loadTarget())
        assertFalse(settings.loadChoices().nim)
    }

    @Test
    fun saysWhyLoginFails() = check {
        val model = newModel()
        model.start().join()
        assertEquals(Page.Login, model.now.page)
        model.login(" ").join()
        assertEquals(LoginError.Empty, model.now.loginError)
        api.error = UnknownUserException()
        model.login("nobody").join()
        assertEquals(LoginError.UnknownUser, model.now.loginError)
        api.error = UnreachableException()
        model.login("ali4821").join()
        assertEquals(LoginError.Unreachable, model.now.loginError)
        assertFalse(model.now.isLoggingIn)
        assertEquals(Page.Login, model.now.page)
        model.clearLoginError()
        assertNull(model.now.loginError)
    }

    @Test
    fun opensTheLastAccountWithoutTheApi() = check {
        loggedIn()
        api.error = UnreachableException()
        val model = newModel()
        model.start().join()
        assertEquals(Page.Home, model.now.page)
        assertTrue(model.now.isStale && model.now.hasError)
        assertEquals(Samples.NOW, model.now.refreshedAt)
        model.connected()
        assertFalse(model.now.hasError)
    }

    @Test
    fun loadsTheAccountAtTheStart() = check {
        loggedIn()
        api.answer = Samples.answer(used = 90)
        api.wait = CompletableDeferred()
        val model = newModel()
        val starting = model.start()
        assertTrue(model.now.page == Page.Loading && model.now.isRefreshing)
        assertEquals(42 * Samples.GIGA, model.now.left)
        api.wait!!.complete(Unit)
        starting.join()
        assertEquals(Page.Home, model.now.page)
        assertFalse(model.now.isRefreshing || model.now.hasError)
        assertEquals(10 * Samples.GIGA, model.now.left)
    }

    @Test
    fun aSlowApiKeepsNobodyWaiting() = check {
        loggedIn()
        api.answer = Samples.answer(used = 90)
        api.wait = CompletableDeferred()
        val model = newModel()
        val starting = model.start()
        assertFalse(model.now.maySkip)
        eventually("may skip") { model.now.maySkip }
        model.skipLoading()
        assertTrue(model.now.page == Page.Home && model.now.isRefreshing)
        model.openSettings()

        // The answer still counts, and doesn't take the user anywhere.
        api.wait!!.complete(Unit)
        starting.join()
        assertEquals(10 * Samples.GIGA, model.now.left)
        assertEquals(Page.Settings, model.now.page)
    }

    @Test
    fun followsAConnectionThatIsThere() = check {
        loggedIn().connected()
        api.wait = CompletableDeferred()
        val calls = api.calls
        val model = newModel()
        val starting = model.start()
        delay(1)
        // No loading screen: nothing stands between the user and the button.
        assertEquals(Page.Home, model.now.page)
        assertEquals(Status.On, model.now.status)
        assertEquals("🌐 VIP-A1", model.now.serverName)
        assertTrue(model.now.isRefreshing)
        api.wait!!.complete(Unit)
        starting.join()
        assertEquals(calls + 1, api.calls)
        assertEquals(10909, api.proxy?.port)

        // The server that is connected already.
        connection.log.clear()
        model.pickServer(model.now.rows[0].id)
        assertTrue(connection.log.isEmpty())
        model.pickServer(model.now.rows[1].id)
        eventually("the other server") { "start vip:🌐 VIP-A2" in connection.log }
    }

    @Test
    fun asksAgainWhenTheAppComesBack() = check {
        val model = loggedIn()
        val calls = api.calls
        model.reopen().join()
        assertEquals(calls, api.calls)

        // A little later, and behind the loading screen.
        now += 30
        api.answer = Samples.answer(used = 90)
        api.wait = CompletableDeferred()
        var opening = model.reopen()
        assertEquals(Page.Loading, model.now.page)
        api.wait!!.complete(Unit)
        opening.join()
        assertEquals(Page.Home, model.now.page)
        assertEquals(10 * Samples.GIGA, model.now.left)

        // Beside the connection.
        model.connected()
        now += 30
        api.answer = Samples.answer(used = 95)
        api.wait = CompletableDeferred()
        opening = model.reopen()
        assertTrue(model.now.page == Page.Home && model.now.isRefreshing)
        api.wait!!.complete(Unit)
        opening.join()
        assertEquals(5 * Samples.GIGA, model.now.left)
        assertEquals(Status.On, model.now.status)
    }

    @Test
    fun saysThatNothingNewCame() = check {
        val model = loggedIn()
        assertFalse(model.now.isStale)
        connection.failure = Failure.Server
        model.connect().join()
        delay(1)
        assertEquals(Problem.ServerSilent, model.now.problem)
        // What went wrong before the app was put away is over.
        api.error = UnreachableException()
        now += 60
        model.reopen().join()
        assertNull(model.now.problem)
        assertTrue(model.now.hasError && model.now.isStale)
        api.error = null
        model.refresh().join()
        assertFalse(model.now.hasError || model.now.isStale)
    }

    @Test
    fun connectsWithTheChosenServer() = check {
        val model = loggedIn()
        model.connected()
        assertEquals("start vip:🌐 VIP-A1", connection.log.last())
        assertEquals("🌐 VIP-A1", model.now.serverName)
        model.toggle()
        delay(1)
        assertEquals(Status.Off, model.now.status)
        assertNull(model.now.problem)

        model.pickTab(true)
        model.pickServer(model.now.rows[1].id)
        assertTrue(model.now.rows[1].isPicked)
        assertEquals("stop", connection.log.last())
        model.connected()
        assertEquals("start nim:Nim2 نیم مصرف", connection.log.last())
    }

    @Test
    fun reconnectsOnAnotherServer() = check {
        val model = loggedIn()
        model.connected()
        connection.log.clear()
        model.pickServer(model.now.rows[0].id)
        assertTrue(connection.log.isEmpty())
        // Looking at the other tab changes nothing.
        model.pickTab(true)
        model.pickTab(false)
        assertTrue(connection.log.isEmpty())
        model.pickServer(model.now.rows[3].id)
        eventually("connected") { model.now.status == Status.On && connection.log.isNotEmpty() }
        assertEquals(listOf("start vip:🔒 VIP-Secure"), connection.log)
        assertEquals("🔒 VIP-Secure", model.now.serverName)
    }

    @Test
    fun keepsTheChoiceWhenTheServersChange() = check {
        var model = loggedIn()
        model.pickServer(model.now.rows[1].id)
        api.answer = Samples.answer(vip = 4)
        model = newModel()
        model.start().join()
        assertEquals("🌐 VIP-A2", model.now.rows.single { it.isPicked }.name)
        api.answer = Samples.answer(vip = 1)
        model.refresh().join()
        assertEquals("🌐 VIP-A1", model.now.rows.single { it.isPicked }.name)
        api.answer = Samples.answer(vip = 0)
        model.refresh().join()
        model.connect().join()
        assertEquals(Problem.NoServers, model.now.problem)
    }

    @Test
    fun asksForThePermission() = check {
        isAllowed = false
        val model = loggedIn()
        model.connect().join()
        assertEquals(Problem.NotAllowed, model.now.problem)
        assertTrue(connection.log.none { it.startsWith("start") })
        isAllowed = true
        model.connected()
        assertNull(model.now.problem)
    }

    @Test
    fun saysHowTheConnectionEnded() = check {
        val model = loggedIn()
        connection.failure = Failure.Core
        model.connect().join()
        delay(1)
        assertEquals(Problem.NotStarted, model.now.problem)
        connection.failure = null
        model.connected()
        connection.drop(Failure.Core)
        delay(1)
        assertTrue(model.now.status == Status.Off && model.now.hasError)
        assertEquals(Problem.Dropped, model.now.problem)
        model.connected()
        connection.drop(Failure.Revoked)
        delay(1)
        assertEquals(Problem.OtherVpn, model.now.problem)
        // Disconnected from the notification.
        model.connected()
        connection.state.value = Tunnel(session = 99)
        delay(1)
        assertFalse(model.now.hasError)
    }

    @Test
    fun testsEveryServerAtOnce() = check {
        val model = loggedIn()
        connection.pings["🌐 VIP-A1"] = 85
        connection.pings["Nim1 نیم مصرف"] = 140
        connection.pingWait = CompletableDeferred()
        val testing = model.testAll()
        assertTrue(model.now.isTesting && model.now.rows.all { it.isTesting })
        assertNull(model.testAll())
        connection.pingWait!!.complete(Unit)
        testing!!.join()
        assertFalse(model.now.isTesting || model.now.rows.any { it.isTesting })
        assertEquals(85, model.now.rows[0].ping)
        assertTrue(model.now.rows[1].isSilent)
        model.pickTab(true)
        assertEquals(140, model.now.rows[0].ping)

        // A refresh keeps them, as long as the servers are the same.
        model.refresh().join()
        assertEquals(140, model.now.rows[0].ping)
        assertTrue(model.now.rows[0].isPicked)
    }

    @Test
    fun logoutEndsTheTest() = check {
        val model = loggedIn()
        connection.pingWait = CompletableDeferred()
        val testing = model.testAll()
        model.logout()
        testing!!.join()
        assertFalse(model.now.isTesting)
        assertTrue(model.now.rows.isEmpty())
    }

    @Test
    fun cancelsWhileConnecting() = check {
        val model = loggedIn()
        connection.isSlow = true
        model.connect().join()
        delay(1)
        assertEquals(Status.Connecting, model.now.status)
        model.toggle()
        delay(1)
        assertEquals(Status.Off, model.now.status)
        assertFalse(model.now.hasError)
    }

    @Test
    fun disconnectsAtTheEnd() = check {
        for (isTime in listOf(true, false)) {
            api.answer = Samples.answer()
            now = Samples.NOW
            val model = loggedIn()
            model.connected()
            if (isTime) {
                // Even when the API can't be reached.
                api.error = UnreachableException()
                now += 18 * Samples.DAY
            } else {
                api.answer = Samples.answer(used = 100)
                now += 6 * 60
            }
            model.tick().join()
            delay(1)
            assertEquals(Status.Off, model.now.status)
            assertEquals(Popup.Renew, model.now.popup)

            // Closed once, it stays away until the user wants to connect.
            model.closePopup()
            model.tick().join()
            assertEquals(Popup.None, model.now.popup)
            model.connect().join()
            assertEquals(Popup.Renew, model.now.popup)
            assertEquals(Status.Off, model.now.status)

            // Renewed: the next try works.
            api.error = null
            api.answer = Samples.answer(used = 0, days = 50.0)
            model.connected()
            assertEquals(Popup.None, model.now.popup)
            model.logout()
        }
    }

    @Test
    fun disconnectsABannedAccount() = check {
        val model = loggedIn()
        model.connected()
        api.answer = Samples.answer(banned = true)
        model.refresh().join()
        delay(1)
        assertEquals(Status.Off, model.now.status)
        assertEquals(Popup.Banned, model.now.popup)

        // A connection that is there all the same, such as one from the background, ends too.
        model.closePopup()
        connection.state.value = Tunnel(Status.On, 99, "A")
        model.tick().join()
        assertEquals(Status.Off, model.now.status)
        assertEquals(Popup.Banned, model.now.popup)

        // Closed, and back with the next try. The same after a login.
        model.closePopup()
        model.connect().join()
        assertEquals(Popup.Banned, model.now.popup)
        assertEquals(Popup.Banned, loggedIn().now.popup)

        api.answer = Samples.answer()
        model.refresh().join()
        assertEquals(Popup.None, model.now.popup)
        model.connected()
    }

    @Test
    fun offersAnUpdate() = check {
        val model = loggedIn()
        model.connected()
        assertNull(model.now.update)
        api.answer = Samples.answer(version = "1.1")
        model.refresh().join()
        assertEquals(Popup.Update, model.now.popup)
        assertEquals(Status.On, model.now.status)

        model.postponeUpdate()
        model.refresh().join()
        assertEquals(Popup.None, model.now.popup)
        assertEquals("1.1", model.now.update?.version)
        model.offerUpdate()
        assertEquals(Popup.Update, model.now.popup)

        updater.wait = CompletableDeferred()
        val installing = model.installUpdate()!!
        delay(1)
        assertEquals(45, model.now.updateShare)
        updater.wait!!.complete(Unit)
        installing.join()
        assertEquals(listOf("download https://dl.example/app.apk", "install app.apk"), updater.log)
        assertNull(model.now.updateShare)
    }

    @Test
    fun aRequiredUpdateStopsTheApp() = check {
        var model = loggedIn()
        model.connected()
        api.answer = Samples.answer(version = "2.0", required = true)
        model.refresh().join()
        delay(1)
        assertTrue(model.now.status == Status.Off && model.now.mustUpdate)
        model.postponeUpdate()
        model.closePopup()
        model.connect().join()
        assertEquals(Status.Off, model.now.status)
        assertEquals(Popup.Update, model.now.popup)

        // Without the API as well, once it has been said.
        api.error = UnreachableException()
        model = newModel()
        model.start().join()
        assertEquals(Popup.Update, model.now.popup)

        // It comes before a login too.
        api.error = null
        model.logout()
        model = newModel()
        model.start().join()
        assertEquals(Page.Login, model.now.page)
        assertEquals(Popup.Update, model.now.popup)

        api.answer = Samples.answer()
        model.refresh().join()
        assertEquals(Popup.None, model.now.popup)
    }

    @Test
    fun saysWhyAnUpdateFails() = check {
        api.answer = Samples.answer(version = "1.1")
        val model = loggedIn()
        updater.error = IOException()
        model.installUpdate()!!.join()
        assertEquals(UpdateError.Download, model.now.updateError)
        updater.error = null
        updater.isRefused = true
        model.installUpdate()!!.join()
        assertEquals(UpdateError.Install, model.now.updateError)

        // Postponed in the middle.
        updater.wait = CompletableDeferred()
        val updating = model.installUpdate()!!
        model.postponeUpdate()
        updating.join()
        assertNull(model.now.updateShare)
        assertNull(model.now.updateError)
        assertEquals(Popup.None, model.now.popup)

        // Not a package: the browser takes it.
        updater.log.clear()
        api.answer = Samples.answer(version = "1.1", link = "https://dl.example/page")
        model.refresh().join()
        assertNull(model.installUpdate())
        assertEquals(listOf("browser https://dl.example/page"), updater.log)
    }

    @Test
    fun choosesTheApps() = check {
        val model = loggedIn()
        model.openSettings()
        model.openApps()
        model.setAppsMode(AppsMode.Only)
        model.toggleApp("com.example.a")
        model.toggleApp("com.example.b")
        model.toggleApp("com.example.a")
        model.setAutoStart(true)
        assertEquals(setOf("com.example.b"), model.now.apps)
        assertTrue(model.goBack())
        assertEquals(Page.Settings, model.now.page)
        // There is no connection that would have to know.
        assertTrue(connection.log.isEmpty())
        assertTrue(model.goBack())
        assertFalse(model.goBack())

        val saved = settings.loadChoices()
        assertEquals(AppsMode.Only, saved.appsMode)
        assertEquals(setOf("com.example.b"), saved.apps)
        assertTrue(saved.autoStart)

        model.connected()
        connection.log.clear()
        model.openApps()
        model.goBack()
        assertTrue(connection.log.isEmpty())
        model.openApps()
        model.setAppsMode(AppsMode.Except)
        model.goBack()
        assertEquals(listOf("start vip:🌐 VIP-A1"), connection.log)

        // They belong to the device, not to the account.
        model.logout()
        assertEquals(AppsMode.Except, settings.loadChoices().appsMode)
    }
}
