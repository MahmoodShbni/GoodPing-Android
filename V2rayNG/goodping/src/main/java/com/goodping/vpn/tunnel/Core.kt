package com.goodping.vpn.tunnel

import android.content.Context
import android.util.Base64
import go.Seq
import kotlinx.coroutines.suspendCancellableCoroutine
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import java.util.concurrent.Executors
import kotlin.coroutines.resume

/** A running Xray, in the process that starts it. Everything here takes time and blocks. */
internal class Core private constructor(private val controller: CoreController) {

    fun stop() {
        controller.stopLoop()
    }

    /**
     * Asks for a small page through the server.
     *
     * The core can't be interrupted while it waits. A cancelled caller goes on at once, and has to
     * stop the core, which ends the waiting.
     *
     * @return the milliseconds of a request on an open connection, or null when nothing comes.
     */
    suspend fun ask(page: String): Int? = suspendCancellableCoroutine { waiting ->
        threads.execute {
            val time = runCatching { controller.measureDelay(page) }.getOrDefault(-1)
            waiting.resume(if (time >= 0) time.toInt().coerceAtLeast(1) else null)
        }
    }

    companion object {
        private val threads = Executors.newCachedThreadPool { Thread(it, "core").apply { isDaemon = true } }
        private var isReady = false

        /** Pages with nothing in them. */
        val PAGES = listOf("https://www.gstatic.com/generate_204", "https://cp.cloudflare.com/generate_204")

        /** @throws Exception when the config is wrong or its port is taken. */
        fun start(context: Context, config: String): Core {
            prepare(context)
            val controller = Libv2ray.newCoreController(Silent)
            controller.startLoop(config, 0)
            check(controller.isRunning) { "the core has not started" }
            return Core(controller)
        }

        @Synchronized
        private fun prepare(context: Context) {
            if (!isReady) {
                Seq.setContext(context.applicationContext)
                val key = ByteArray(32).also(SecureRandom()::nextBytes)
                Libv2ray.initCoreEnv(geoFiles(context).path, Base64.encodeToString(key, Base64.NO_PADDING or Base64.NO_WRAP or Base64.URL_SAFE))
                isReady = true
            }
        }

        /**
         * The lists behind geosite and geoip in the routing of a server. The core wants them as files, so
         * each version of the app unpacks its own. The process of the pings may do so at the same time.
         */
        private fun geoFiles(context: Context): File {
            val version = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
            val folder = File(context.noBackupFilesDir, "geo-$version")
            if (folder.exists()) return folder
            val next = File.createTempFile("next-", "", context.noBackupFilesDir)
            try {
                next.delete()
                next.mkdir()
                for (name in listOf("geoip.dat", "geosite.dat")) {
                    context.assets.open(name).use { input -> File(next, name).outputStream().use(input::copyTo) }
                }
                if (!next.renameTo(folder) && !folder.exists()) throw IOException("can't unpack the lists")
            } finally {
                next.deleteRecursively()
            }
            context.noBackupFilesDir.listFiles { file -> file.name.startsWith("geo-") && file != folder }
                ?.forEach { it.deleteRecursively() }
            return folder
        }
    }

    private object Silent : CoreCallbackHandler {
        override fun startup(): Long = 0

        override fun shutdown(): Long = 0

        override fun onEmitStatus(code: Long, text: String?): Long = 0
    }
}
