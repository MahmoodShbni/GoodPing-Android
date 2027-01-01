package com.goodping.vpn

import android.app.Application
import android.content.Context
import com.goodping.vpn.account.Api
import com.goodping.vpn.account.DeviceVault
import com.goodping.vpn.account.Settings
import java.io.File

class App : Application() {
    val settings by lazy { Settings(File(noBackupFilesDir, "goodping"), DeviceVault(noBackupFilesDir)) }

    val api by lazy { Api(BuildConfig.BRAND, BuildConfig.API, BuildConfig.API_BACKUP) }
}

internal val Context.app: App get() = applicationContext as App

internal fun unixNow(): Long = System.currentTimeMillis() / 1000
