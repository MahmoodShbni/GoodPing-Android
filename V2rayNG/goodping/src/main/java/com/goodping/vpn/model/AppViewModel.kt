package com.goodping.vpn.model

import android.app.Application
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.goodping.vpn.BuildConfig
import com.goodping.vpn.account.Server
import com.goodping.vpn.app
import com.goodping.vpn.ping.Pinger
import com.goodping.vpn.tunnel.Tunnel
import com.goodping.vpn.tunnel.TunnelClient
import com.goodping.vpn.unixNow
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Keeps the [AppModel] as long as the screens need it, also while Android makes them anew. */
class AppViewModel(application: Application) : AndroidViewModel(application) {

    private val client = TunnelClient(application)
    private val pinger = Pinger(application)

    /** Not null while the user has to be asked. The activity asks, and completes it. */
    val question = MutableStateFlow<CompletableDeferred<Boolean>?>(null)

    val model = AppModel(
        scope = viewModelScope,
        io = Dispatchers.IO.limitedParallelism(1),
        settings = application.app.settings,
        api = application.app.api,
        connection = object : Connection {
            override val state: StateFlow<Tunnel?> get() = client.state

            override fun start(name: String) = client.start(name)

            override fun stop() = client.stop()

            override suspend fun ping(servers: List<Server>, onResult: (Server, Int?) -> Unit) =
                pinger.ping(servers, onResult)
        },
        updater = PackageUpdater(application),
        app = BuildConfig.BRAND,
        version = BuildConfig.VERSION_NAME,
        architecture = Build.SUPPORTED_ABIS[0],
        now = ::unixNow,
        mayConnect = ::ask,
    )

    private var isStarted = false

    /** The app is in front of the user. */
    fun onOpen() {
        client.open()
        if (isStarted) {
            model.reopen()
        } else {
            isStarted = true
            model.start()
        }
    }

    fun onClose() {
        model.applyApps()
        client.close()
    }

    override fun onCleared() = client.close()

    private suspend fun ask(): Boolean {
        val answer = CompletableDeferred<Boolean>()
        question.value = answer
        try {
            return answer.await()
        } finally {
            question.value = null
        }
    }
}
