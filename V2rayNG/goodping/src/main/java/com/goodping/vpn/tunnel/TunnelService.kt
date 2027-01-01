package com.goodping.vpn.tunnel

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.Build
import android.os.DeadObjectException
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import android.os.SystemClock
import android.util.Log
import androidx.core.app.ServiceCompat
import com.goodping.vpn.BuildConfig
import com.goodping.vpn.R
import com.goodping.vpn.account.AppsMode
import com.goodping.vpn.account.Block
import com.goodping.vpn.account.KeptAnswer
import com.goodping.vpn.account.LocalProxy
import com.goodping.vpn.account.Target
import com.goodping.vpn.account.UnknownUserException
import com.goodping.vpn.account.UnreachableException
import com.goodping.vpn.account.Update
import com.goodping.vpn.app
import com.goodping.vpn.unixNow
import com.v2ray.ang.service.TProxyService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.security.SecureRandom

/**
 * The VPN, in a process of its own: it goes on when the screens are closed, and a fault in the native
 * code doesn't take them along. It alone knows whether there is a connection, see [TunnelClient].
 */
@SuppressLint("VpnServicePolicy")
class TunnelService : VpnService() {

    private class Ended(val failure: Failure, cause: Throwable? = null) : Exception(failure.name, cause)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val clients = mutableListOf<Messenger>()
    private val messenger = Messenger(Handler(Looper.getMainLooper(), ::receive))
    private val notices by lazy { Notices(this) }

    private var tunnel = Tunnel()
    private var running: Job? = null
    private var core: Core? = null
    private var device: ParcelFileDescriptor? = null

    override fun onBind(intent: Intent?): IBinder? =
        if (intent?.action == WATCH) messenger.binder else super.onBind(intent)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android waits only a few seconds for this, and for every start again.
        goForeground()
        if (intent?.action == STOP) {
            stop(System.currentTimeMillis())
            return START_NOT_STICKY
        }
        if (intent?.action == KEEP && running?.isActive == true) return START_STICKY
        // A null intent, or that of the alarm: the process has ended before the connection. Its own action: the VPN that is always on.
        val byUser = intent?.action == CONNECT
        start(if (byUser) intent.getLongExtra(SESSION, 0) else System.currentTimeMillis(), byUser)
        return START_STICKY
    }

    override fun onRevoke() {
        val job = running
        running = scope.launch {
            job?.cancelAndJoin()
            end(tunnel.session, Failure.Revoked)
        }
    }

    override fun onDestroy() {
        // Android ends the service without asking when it needs the memory.
        tearDown()
        scope.cancel()
        super.onDestroy()
    }

    private fun receive(message: Message): Boolean {
        when (message.what) {
            HELLO -> {
                clients += message.replyTo
                send(message.replyTo)
            }

            BYE -> clients -= message.replyTo
            HANG_UP -> stop(message.data.getLong(SESSION))
        }
        return true
    }

    private fun send(client: Messenger) {
        try {
            client.send(Message.obtain(null, STATE).apply { data = tunnel.toBundle() })
        } catch (_: DeadObjectException) {
            clients -= client
        } catch (_: RemoteException) {
            // The next state may get there.
        }
    }

    private fun show(next: Tunnel) {
        tunnel = next
        clients.toList().forEach(::send)
        if (next.status != Status.Off) goForeground()
    }

    private fun goForeground() {
        try {
            startForeground(Notices.CONNECTION_ID, notices.connection(tunnel))
        } catch (e: IllegalStateException) {
            // Android 12 and later refuse it to an app in the background that isn't the VPN any more.
            Log.w(TAG, "not in the foreground: ${e.javaClass.simpleName}")
        }
    }

    private fun start(session: Long, byUser: Boolean) {
        val before = running
        running = scope.launch {
            before?.cancelAndJoin()
            notices.clearMessage()
            val failure = try {
                run(session, byUser)
            } catch (e: Ended) {
                Log.w(TAG, "ended: ${e.failure}", e.cause)
                e.failure
            } finally {
                withContext(NonCancellable + Dispatchers.IO) { tearDown() }
            }
            end(session, failure)
        }
    }

    private fun stop(session: Long) {
        val before = running
        running = scope.launch {
            before?.cancelAndJoin()
            end(session, null)
        }
    }

    /**
     * An alarm that starts the service should its process end. Android doesn't always do that for a VPN:
     * once the tunnel is gone it lets go of the service, before it finds that the process is gone too.
     * It comes when the device is awake anyway, and is over when the device is.
     */
    private fun keep(on: Boolean) {
        val start = intent(this, KEEP)
        val alarm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(this, 0, start, PendingIntent.FLAG_IMMUTABLE)
        } else {
            PendingIntent.getService(this, 0, start, PendingIntent.FLAG_IMMUTABLE)
        }
        val alarms = getSystemService(AlarmManager::class.java)
        if (on) {
            alarms.setInexactRepeating(
                AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + KEEP_EVERY, KEEP_EVERY, alarm
            )
        } else {
            alarms.cancel(alarm)
        }
    }

    private fun end(session: Long, failure: Failure?) {
        keep(false)
        val wasOn = tunnel.status == Status.On
        show(Tunnel(session = session, name = tunnel.name, failure = failure))
        if (clients.isEmpty() && failure != null && failure != Failure.Account) {
            notices.tell(if (wasOn) R.string.dropped else R.string.not_connected, R.string.open_the_app)
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Connects, and stays until the connection ends. */
    private suspend fun run(session: Long, byUser: Boolean): Failure = coroutineScope {
        val target = withContext(Dispatchers.IO) { app.settings.loadTarget() }
        show(Tunnel(Status.Connecting, session, target?.name.orEmpty()))
        if (target == null) throw Ended(Failure.Account)
        checkAccount(withContext(Dispatchers.IO) { app.settings.loadAnswer() })
        if (prepare(this@TunnelService) != null) throw Ended(Failure.Permission)

        Log.i(TAG, "connecting, ${if (byUser) "as the user wants" else "by itself"}")
        val proxy = withContext(Dispatchers.IO) { newProxy() }
        startCore(target, proxy)
        Log.i(TAG, "the core is there")
        if (byUser) {
            // The other apps keep their network until the server has answered.
            withTimeoutOrNull(PATIENCE) { reachServer() } ?: throw Ended(Failure.Server)
            startDevice(target, proxy)
        } else {
            // After a start of the device there may be no network yet, and nobody to ask.
            startDevice(target, proxy)
        }

        val changes = Channel<Unit>(Channel.CONFLATED)
        val monitor = watchNetwork(changes)
        try {
            if (!byUser) reachServer()
            show(tunnel.copy(status = Status.On, proxy = proxy))
            keep(true)
            Log.i(TAG, "connected")
            launch { watchAccount(proxy) }
            for (change in changes) {
                // The new network needs a moment, and often it changes more than once.
                delay(SETTLING)
                changes.tryReceive()
                Log.i(TAG, "another network: the core starts again")
                withContext(Dispatchers.IO) { core?.stop() }
                startCore(target, proxy)
            }
        } finally {
            monitor?.let { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) it.stop() }
        }
        Failure.Core
    }

    private suspend fun startCore(target: Target, proxy: LocalProxy) {
        val config = CoreConfig.tunnel(target.config, proxy)
        for (attempt in 1..3) {
            try {
                // Kept at once: whoever cancels this has to find it.
                withContext(Dispatchers.IO) { core = Core.start(this@TunnelService, config) }
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // What it says may hold a part of the config, and that isn't for the log.
                Log.w(TAG, "the core doesn't start: ${e.javaClass.simpleName}")
                delay(500)
            }
        }
        throw Ended(Failure.Core)
    }

    /** Comes back once a page has come through the server. */
    private suspend fun reachServer() {
        var attempt = 0
        while (core?.ask(Core.PAGES[attempt % Core.PAGES.size]) == null) {
            attempt++
            delay((attempt * 500L).coerceAtMost(10_000))
        }
    }

    private suspend fun startDevice(target: Target, proxy: LocalProxy) = withContext(Dispatchers.IO) {
        val choices = app.settings.loadChoices()
        try {
            val builder = Builder()
                .setSession(target.name.ifEmpty { getString(R.string.app_name) })
                .setMtu(MTU)
                .addAddress(ADDRESS, 30)
                .addDnsServer(DNS)
            // Without an address for it, IPv6 is blocked, and the apps go on with IPv4.
            ROUTES.forEach { builder.addRoute(it.substringBefore('/'), it.substringAfter('/').toInt()) }
            chooseApps(builder, choices.appsMode, choices.apps)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                builder.setMetered(false)
            }
            val made = builder.establish() ?: throw Ended(Failure.Permission)
            device = made
            val config = File(noBackupFilesDir, "tunnel.yaml").apply { writeText(deviceConfig(proxy)) }
            if (!TProxyService.TProxyStartService(config.path, made.fd)) throw Ended(Failure.Core)
        } catch (e: IOException) {
            throw Ended(Failure.Core, e)
        } catch (e: IllegalStateException) {
            throw Ended(Failure.Core, e)
        } catch (e: SecurityException) {
            throw Ended(Failure.Permission, e)
        }
    }

    /** The app itself always stays outside: the core has to reach the server past the VPN. */
    private fun chooseApps(builder: Builder, mode: AppsMode, chosen: Set<String>) {
        val apps = (chosen - packageName).filter {
            try {
                packageManager.getPackageInfo(it, 0)
                true
            } catch (_: PackageManager.NameNotFoundException) {
                false
            }
        }
        if (mode == AppsMode.Only && apps.isNotEmpty()) {
            apps.forEach(builder::addAllowedApplication)
        } else {
            builder.addDisallowedApplication(packageName)
            if (mode == AppsMode.Except) apps.forEach(builder::addDisallowedApplication)
        }
    }

    private fun deviceConfig(proxy: LocalProxy) = """
        tunnel:
          mtu: $MTU
          ipv4: $ADDRESS
        socks5:
          port: ${proxy.port}
          address: 127.0.0.1
          udp: 'udp'
          username: '${proxy.user}'
          password: '${proxy.password}'
        misc:
          tcp-read-write-timeout: 300000
          udp-read-write-timeout: 60000
          log-level: error
    """.trimIndent()

    private fun watchNetwork(changes: Channel<Unit>): NetworkMonitor? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        return NetworkMonitor(
            connectivity = getSystemService(ConnectivityManager::class.java),
            onNetwork = { setUnderlyingNetworks(it?.let { network -> arrayOf(network) }) },
            onChange = { changes.trySend(Unit) },
        ).also { it.start() }
    }

    /** Ends the connection when the account does, also while the screens are closed. */
    private suspend fun watchAccount(proxy: LocalProxy) {
        while (true) {
            delay(CHECK_EVERY)
            var kept = withContext(Dispatchers.IO) { app.settings.loadAnswer() }
            if (kept != null && unixNow() - kept.time >= ASK_EVERY) {
                kept = try {
                    val answer = app.api.get(kept.answer.user, proxy)
                    withContext(Dispatchers.IO) {
                        KeptAnswer(answer, unixNow()).also { app.settings.saveAnswer(it.answer, it.time) }
                    }
                } catch (_: UnreachableException) {
                    kept
                } catch (_: UnknownUserException) {
                    kept
                } catch (e: IOException) {
                    Log.w(TAG, "the account can't be kept: ${e.javaClass.simpleName}")
                    kept
                }
            }
            checkAccount(kept)
        }
    }

    /** Whoever has the app open sees it there. */
    private fun checkAccount(kept: KeptAnswer?) {
        if (kept == null) throw Ended(Failure.Account)
        val update = Update.find(kept.answer.body, BuildConfig.BRAND, BuildConfig.VERSION_NAME, Build.SUPPORTED_ABIS[0])
        val title = when {
            update?.required == true -> R.string.update_required
            else -> when (kept.answer.toAccount().block(unixNow())) {
                Block.None -> return
                Block.Banned -> R.string.banned
                Block.Time -> R.string.time_over
                Block.Traffic -> R.string.traffic_over
            }
        }
        if (clients.isEmpty()) notices.tell(title, R.string.open_the_app)
        throw Ended(Failure.Account)
    }

    private fun tearDown() {
        Log.i(TAG, "cleaning up")
        core?.let { quietly { it.stop() } }
        core = null
        device?.let {
            quietly { TProxyService.TProxyStopService() }
            quietly { it.close() }
        }
        device = null
        Log.i(TAG, "clean")
    }

    /** One part that fails must not keep the others from ending. */
    private inline fun quietly(what: () -> Unit) {
        try {
            what()
        } catch (e: Exception) {
            Log.w(TAG, "a part doesn't end: ${e.javaClass.simpleName}")
        }
    }

    companion object {
        private const val TAG = "GoodPing"

        internal const val CONNECT = "com.goodping.vpn.CONNECT"
        internal const val STOP = "com.goodping.vpn.STOP"
        internal const val KEEP = "com.goodping.vpn.KEEP"
        internal const val WATCH = "com.goodping.vpn.WATCH"
        internal const val SESSION = "session"

        /** From a client. */
        internal const val HELLO = 1
        internal const val BYE = 2
        internal const val HANG_UP = 3

        /** To a client. */
        internal const val STATE = 1

        private const val PATIENCE = 20_000L
        private const val SETTLING = 1_000L
        private const val CHECK_EVERY = 60_000L
        private const val KEEP_EVERY = BuildConfig.KEEP_EVERY * 60_000L

        /** In seconds. The open app asks more often. */
        private const val ASK_EVERY = 15 * 60

        private const val MTU = 1500
        private const val ADDRESS = "10.10.14.1"
        private const val DNS = "1.1.1.1"

        /** Everything but the networks at home, such as a printer or a router. */
        private val ROUTES = listOf(
            "0.0.0.0/5", "8.0.0.0/7", "11.0.0.0/8", "12.0.0.0/6", "16.0.0.0/4", "32.0.0.0/3", "64.0.0.0/2",
            "128.0.0.0/3", "160.0.0.0/5", "168.0.0.0/6", "172.0.0.0/12", "172.32.0.0/11", "172.64.0.0/10",
            "172.128.0.0/9", "173.0.0.0/8", "174.0.0.0/7", "176.0.0.0/4", "192.0.0.0/9", "192.128.0.0/11",
            "192.160.0.0/13", "192.169.0.0/16", "192.170.0.0/15", "192.172.0.0/14", "192.176.0.0/12",
            "192.192.0.0/10", "193.0.0.0/8", "194.0.0.0/7", "196.0.0.0/6", "200.0.0.0/5", "208.0.0.0/4",
            "240.0.0.0/4",
        )

        internal fun intent(context: Context, action: String) = Intent(context, TunnelService::class.java).setAction(action)

        /** A port that is free now, behind a password for this connection only. */
        private fun newProxy(): LocalProxy {
            val port = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
            val bytes = ByteArray(16).also(SecureRandom()::nextBytes)
            return LocalProxy(port, "goodping", bytes.joinToString("") { "%02x".format(it) })
        }
    }
}
