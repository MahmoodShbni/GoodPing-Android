package com.goodping.vpn.ui

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.goodping.vpn.model.AppViewModel
import com.goodping.vpn.tunnel.Status
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val viewModel: AppViewModel by viewModels()

    private val askForVpn = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        answer(it.resultCode == Activity.RESULT_OK)
    }

    // Without notifications the VPN works as well, so any answer will do.
    private val askForNotices = registerForActivityResult(ActivityResultContracts.RequestPermission()) { prepareVpn() }

    override fun onCreate(savedInstanceState: Bundle?) {
        val bars = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            viewModel.question.filterNotNull().collect { ask() }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    delay(TICK)
                    viewModel.model.tick()
                }
            }
        }
        setContent {
            val screen by viewModel.model.screen.collectAsStateWithLifecycle()
            GoodPingTheme(isConnected = screen.status == Status.On) {
                Screens(screen, viewModel.model, quit = ::finishAndRemoveTask)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.onOpen()
    }

    override fun onStop() {
        if (!isChangingConfigurations) viewModel.onClose()
        super.onStop()
    }

    private fun ask() {
        val needsNotices = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsNotices) {
            // Once the user has said no twice, Android answers by itself.
            askForNotices.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            prepareVpn()
        }
    }

    private fun prepareVpn() {
        val question = VpnService.prepare(this)
        if (question == null) {
            answer(true)
            return
        }
        try {
            askForVpn.launch(question)
        } catch (e: ActivityNotFoundException) {
            Log.w("GoodPing", "this device has no VPN: ${e.javaClass.simpleName}")
            answer(false)
        }
    }

    private fun answer(isAllowed: Boolean) {
        viewModel.question.value?.complete(isAllowed)
    }

    private companion object {
        const val TICK = 5_000L
    }
}
