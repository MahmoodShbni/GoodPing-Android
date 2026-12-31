package com.goodping.vpn.tunnel

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.goodping.vpn.app
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Connects after the device or an update of the app has started, when the user wants that. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val settings = context.app.settings
                if (settings.loadChoices().autoStart && settings.loadTarget() != null) {
                    TunnelClient.startByItself(context)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
