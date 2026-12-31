package com.goodping.vpn.account

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Keeps what is on the disk from being read by anything but this app on this device. */
interface Vault {
    fun seal(data: ByteArray): ByteArray

    /** Null for what can't be opened any more. */
    fun open(sealed: ByteArray): ByteArray?
}

/**
 * With a key that never leaves the keystore of Android. Some devices have one that fails, and there a
 * key among the private files of the app takes its place.
 */
class DeviceVault(private val folder: File) : Vault {

    override fun seal(data: ByteArray): ByteArray {
        val (kind, sealed) = try {
            KEYSTORE to encrypt(keystoreKey(), data)
        } catch (e: Exception) {
            Log.w("GoodPing", "the keystore can't be used: ${e.javaClass.simpleName}")
            FILE to encrypt(fileKey(), data)
        }
        return byteArrayOf(kind) + sealed
    }

    override fun open(sealed: ByteArray): ByteArray? {
        return try {
            val key = if (sealed[0] == KEYSTORE) keystoreKey() else fileKey()
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, sealed, 1, NONCE_SIZE))
            cipher.doFinal(sealed, 1 + NONCE_SIZE, sealed.size - 1 - NONCE_SIZE)
        } catch (e: Exception) {
            Log.w("GoodPing", "sealed with a key that is gone: ${e.javaClass.simpleName}")
            null
        }
    }

    private fun encrypt(key: SecretKey, data: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        if (cipher.iv.size != NONCE_SIZE) throw GeneralSecurityException("another nonce than expected")
        return cipher.iv + cipher.doFinal(data)
    }

    private fun keystoreKey(): SecretKey {
        val store = KeyStore.getInstance(STORE).apply { load(null) }
        (store.getKey(NAME, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE)
        generator.init(
            KeyGenParameterSpec.Builder(NAME, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    private fun fileKey(): SecretKey {
        val file = File(folder, "key")
        if (!file.exists()) {
            file.writeBytes(ByteArray(32).also(SecureRandom()::nextBytes))
        }
        return SecretKeySpec(file.readBytes(), "AES")
    }

    private companion object {
        const val STORE = "AndroidKeyStore"
        const val NAME = "goodping"
        const val CIPHER = "AES/GCM/NoPadding"
        const val NONCE_SIZE = 12
        const val TAG_BITS = 128
        const val KEYSTORE: Byte = 1
        const val FILE: Byte = 2
    }
}
