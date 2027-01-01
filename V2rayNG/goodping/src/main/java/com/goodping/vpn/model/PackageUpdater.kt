package com.goodping.vpn.model

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import android.util.Log
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.goodping.vpn.BuildConfig
import com.goodping.vpn.account.Http
import com.goodping.vpn.account.LocalProxy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.URI

/** Fetches a newer package of this app, and gives it to the installer of Android. */
class PackageUpdater(private val context: Context) : Updater {

    private val folder = File(context.cacheDir, "update")

    override fun canInstall(link: String): Boolean {
        val uri = runCatching { URI(link) }.getOrNull() ?: return false
        // What comes over plain HTTP may have been changed on the way.
        val isSafe = uri.scheme.equals("https", true) || uri.host == "127.0.0.1"
        return isSafe && uri.path.orEmpty().endsWith(".apk", ignoreCase = true)
    }

    override suspend fun download(link: String, version: String, proxy: LocalProxy?, onProgress: (Int) -> Unit): File {
        val file = File(folder, "${BuildConfig.BRAND}-$version.apk")
        // The user may have said no to the installer, and come back.
        if (withContext(Dispatchers.IO) { isNewer(file) }) return file
        withContext(Dispatchers.IO) {
            folder.deleteRecursively()
            folder.mkdirs()
        }
        try {
            fetch(link, null, file, onProgress)
        } catch (e: IOException) {
            fetch(link, proxy ?: throw e, file, onProgress)
        }
        if (!withContext(Dispatchers.IO) { isNewer(file) }) {
            file.delete()
            throw IOException("not a newer package of this app")
        }
        return file
    }

    private suspend fun fetch(link: String, proxy: LocalProxy?, file: File, onProgress: (Int) -> Unit) {
        Http.open(Http.client(proxy, SILENCE, whole = false), link) { response ->
            if (!response.isSuccessful) throw IOException("status ${response.code}")
            val total = response.body.contentLength()
            var count = 0L
            var share = -1
            response.body.byteStream().use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(1 shl 16)
                    while (true) {
                        val size = input.read(buffer)
                        if (size < 0) break
                        output.write(buffer, 0, size)
                        count += size
                        if (total > 0 && share != (count * 100 / total).toInt()) {
                            share = (count * 100 / total).toInt()
                            onProgress(share)
                        }
                    }
                }
            }
            if (total >= 0 && count != total) throw IOException("only a part has come")
        }
    }

    /** Android refuses a package of another app or with another signature too, but only after asking the user. */
    private fun isNewer(file: File): Boolean {
        if (!file.isFile) return false
        val packages = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) SIGNERS else OLD_SIGNERS
        val new = packages.getPackageArchiveInfo(file.path, flags) ?: return false
        val mine = packages.getPackageInfo(context.packageName, flags)
        if (new.packageName != mine.packageName) return false
        val signers = signers(new)
        // Before Android 9 some devices don't read the signature of a file.
        return if (signers.isEmpty()) Build.VERSION.SDK_INT < Build.VERSION_CODES.P else signers == signers(mine)
    }

    @Suppress("DEPRECATION") // Android 8 and earlier have nothing else.
    private fun signers(info: PackageInfo): Set<Signature> {
        val all = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.signingInfo?.apkContentsSigners else info.signatures
        return all?.toSet().orEmpty()
    }

    override fun install(file: File): Boolean {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val install = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return open(install)
    }

    override fun openBrowser(link: String) {
        open(Intent(Intent.ACTION_VIEW, link.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun open(intent: Intent): Boolean {
        return try {
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            Log.w("GoodPing", "nothing opens it: ${e.javaClass.simpleName}")
            false
        }
    }

    private companion object {
        /** Without a byte for this long the download has failed, in milliseconds. */
        const val SILENCE = 30_000L

        @SuppressLint("InlinedApi")
        const val SIGNERS = PackageManager.GET_SIGNING_CERTIFICATES

        @Suppress("DEPRECATION")
        const val OLD_SIGNERS = PackageManager.GET_SIGNATURES
    }
}
