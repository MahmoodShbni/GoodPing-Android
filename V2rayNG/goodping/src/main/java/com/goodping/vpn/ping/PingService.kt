package com.goodping.vpn.ping

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.util.Log
import com.goodping.vpn.tunnel.Core
import com.goodping.vpn.tunnel.CoreConfig
import com.google.gson.JsonParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Asks for pages through servers, beside the VPN and in another process: many cores start and end
 * here, and none of that may disturb the connection.
 */
class PingService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val room = Semaphore(AT_ONCE)
    private val ending = Mutex()
    private val messenger = Messenger(Handler(Looper.getMainLooper(), ::receive))

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun receive(message: Message): Boolean {
        val client = message.replyTo
        val index = message.arg1
        val server = message.data.getString(SERVER).orEmpty()
        scope.launch {
            val time = room.withPermit { measure(server) }
            try {
                client.send(Message.obtain(null, 0, index, time ?: SILENT))
            } catch (_: RemoteException) {
                // Nobody waits for it any more.
            }
        }
        return true
    }

    private suspend fun measure(server: String): Int? {
        val core = try {
            // Not to be left alone half-way, as nobody would stop it then.
            withContext(NonCancellable + Dispatchers.IO) {
                Core.start(this@PingService, CoreConfig.probe(JsonParser.parseString(server).asJsonObject))
            }
        } catch (e: Exception) {
            Log.w("GoodPing", "a server can't be tested: ${e.javaClass.simpleName}")
            return null
        }
        try {
            return withTimeoutOrNull(PATIENCE) { best(core) }
        } finally {
            // Several at once have been seen to bring the process down.
            withContext(NonCancellable + Dispatchers.IO) { ending.withLock { core.stop() } }
        }
    }

    /** At first the other cores are still starting. The best of a few, a little apart, is the ping. */
    private suspend fun best(core: Core): Int? {
        for (page in Core.PAGES) {
            var best = core.ask(page) ?: continue
            repeat(ROUNDS) {
                delay(PAUSE)
                best = minOf(best, core.ask(page) ?: best)
            }
            return best
        }
        return null
    }

    internal companion object {
        const val SERVER = "server"
        const val SILENT = -1

        private const val AT_ONCE = 10
        private const val ROUNDS = 2
        private const val PAUSE = 100L
        private const val PATIENCE = 12_000L
    }
}
