package com.goodping.vpn.tunnel

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.goodping.vpn.R
import com.goodping.vpn.app
import com.goodping.vpn.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The button next to those for Wi-Fi and Bluetooth. */
class QuickTile : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val client by lazy { TunnelClient(applicationContext) }
    private var watching: Job? = null

    override fun onStartListening() {
        client.open()
        watching = scope.launch {
            client.state.collect(::show)
        }
    }

    override fun onStopListening() {
        watching?.cancel()
        client.close()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        if ((client.state.value?.status ?: Status.Off) != Status.Off) {
            client.stop()
            return
        }
        scope.launch {
            val hasTarget = withContext(Dispatchers.IO) { app.settings.loadTarget() != null }
            if (!hasTarget || !TunnelClient.startByItself(applicationContext)) openApp()
        }
    }

    private fun show(tunnel: Tunnel?) {
        val tile = qsTile ?: return
        tile.label = getString(R.string.app_name)
        tile.state = if ((tunnel?.status ?: Status.Off) == Status.Off) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = getString(
                when (tunnel?.status) {
                    Status.On -> R.string.on
                    Status.Connecting -> R.string.connecting
                    else -> R.string.off
                }
            )
        }
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated") // Android 13 and earlier have nothing else.
    private fun openApp() {
        val open = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(open)
        }
    }
}
