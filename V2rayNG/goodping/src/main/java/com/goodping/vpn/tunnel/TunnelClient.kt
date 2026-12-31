package com.goodping.vpn.tunnel

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Follows the VPN and gives it orders, on the main thread. */
class TunnelClient(private val context: Context) {

    private val _state = MutableStateFlow<Tunnel?>(null)

    /** Null until the service has said it. */
    val state: StateFlow<Tunnel?> = _state

    private val me = Messenger(Handler(Looper.getMainLooper(), ::receive))
    private var service: Messenger? = null
    private var isOpen = false

    /** Of the last order. What the service says about an earlier one is over. */
    private var session = 0L

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            service = Messenger(binder)
            send(TunnelService.HELLO) { replyTo = me }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            // Its process has ended. Android starts it again, and then it says how things are.
            service = null
            session = 0
        }
    }

    fun open() {
        if (!isOpen) {
            session = 0
            isOpen = context.bindService(
                TunnelService.intent(context, TunnelService.WATCH), connection, Context.BIND_AUTO_CREATE
            )
        }
    }

    fun close() {
        if (isOpen) {
            isOpen = false
            send(TunnelService.BYE) { replyTo = me }
            service = null
            context.unbindService(connection)
        }
    }

    /** Connects to the target in the settings, in place of a connection that there is. */
    fun start(name: String) {
        session = nextSession()
        _state.value = Tunnel(Status.Connecting, session, name)
        val intent = TunnelService.intent(context, TunnelService.CONNECT).putExtra(TunnelService.SESSION, session)
        try {
            ContextCompat.startForegroundService(context, intent)
        } catch (e: RuntimeException) {
            Log.w("GoodPing", "the VPN doesn't start: ${e.javaClass.simpleName}")
            _state.value = Tunnel(Status.Off, session, name, Failure.Core)
        }
    }

    fun stop() {
        session = nextSession()
        _state.value = Tunnel(Status.Off, session)
        send(TunnelService.HANG_UP) { data.putLong(TunnelService.SESSION, session) }
    }

    private fun nextSession() = maxOf(session + 1, System.currentTimeMillis())

    private fun send(what: Int, fill: Message.() -> Unit) {
        try {
            service?.send(Message.obtain(null, what).apply(fill))
        } catch (_: RemoteException) {
            // Its process has just ended, and with it the connection.
        }
    }

    private fun receive(message: Message): Boolean {
        val tunnel = Tunnel.of(message.data)
        if (isOpen && tunnel.session >= session) {
            _state.value = tunnel
        }
        return true
    }

    companion object {
        /** For the tile and the start of the device. False when Android has to ask the user first. */
        internal fun startByItself(context: Context): Boolean {
            if (android.net.VpnService.prepare(context) != null) return false
            return try {
                ContextCompat.startForegroundService(context, Intent(context, TunnelService::class.java))
                true
            } catch (e: RuntimeException) {
                Log.w("GoodPing", "the VPN doesn't start: ${e.javaClass.simpleName}")
                false
            }
        }
    }
}
