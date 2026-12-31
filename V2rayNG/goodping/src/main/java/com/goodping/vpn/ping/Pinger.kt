package com.goodping.vpn.ping

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import com.goodping.vpn.account.Server
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/** Tests servers with a [PingService] that lives as long as the test. */
class Pinger(private val context: Context) {

    /**
     * @param onResult the milliseconds of a server as soon as they are there, or null for one that is
     * silent. On the main thread, as all of this.
     */
    suspend fun ping(servers: List<Server>, onResult: (Server, Int?) -> Unit) {
        val waiting = servers.indices.toMutableSet()
        val done = CompletableDeferred<Unit>()
        val me = Messenger(Handler(Looper.getMainLooper()) { message ->
            if (waiting.remove(message.arg1)) {
                onResult(servers[message.arg1], message.arg2.takeIf { it != PingService.SILENT })
            }
            if (waiting.isEmpty()) done.complete(Unit)
            true
        })
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                val service = Messenger(binder)
                try {
                    for (index in waiting) {
                        service.send(Message.obtain(null, 0, index, 0).apply {
                            replyTo = me
                            data = Bundle().apply { putString(PingService.SERVER, servers[index].config.toString()) }
                        })
                    }
                } catch (_: RemoteException) {
                    done.complete(Unit)
                }
            }

            override fun onServiceDisconnected(name: ComponentName) {
                done.complete(Unit)
            }
        }
        val isBound = context.bindService(Intent(context, PingService::class.java), connection, Context.BIND_AUTO_CREATE)
        try {
            if (isBound) withTimeoutOrNull(PATIENCE) { done.await() }
        } finally {
            context.unbindService(connection)
        }
        waiting.toList().forEach { onResult(servers[it], null) }
        waiting.clear()
    }

    private companion object {
        /** Longer than the service takes for the slowest servers. */
        const val PATIENCE = 40_000L
    }
}
