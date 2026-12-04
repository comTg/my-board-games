package org.boardgames.prototype

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal object DeviceIdentity {
    private const val ALIAS = "board_games_device_identity_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val KEY_SIZE = 32
    private const val IV_SIZE = 12
    private const val TAG_BITS = 128

    @Synchronized
    fun load(context: Context): ByteArray {
        val file = AtomicFile(File(context.noBackupFilesDir, "device-identity-v1.enc"))
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val encrypted = try {
            file.readFully()
        } catch (_: FileNotFoundException) {
            null
        }
        val existingKey = store.getKey(ALIAS, null) as? SecretKey
        if (encrypted != null) {
            check(encrypted.size == IV_SIZE + KEY_SIZE + TAG_BITS / 8)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, checkNotNull(existingKey), GCMParameterSpec(TAG_BITS, encrypted, 0, IV_SIZE))
            return cipher.doFinal(encrypted, IV_SIZE, encrypted.size - IV_SIZE)
        }

        val key = existingKey ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build())
            generateKey()
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        check(cipher.iv.size == IV_SIZE)
        val secret = ByteArray(KEY_SIZE).also(SecureRandom()::nextBytes)
        try {
            val ciphertext = cipher.iv + cipher.doFinal(secret)
            val stream = file.startWrite()
            try {
                stream.write(ciphertext)
                file.finishWrite(stream)
            } catch (error: Exception) {
                file.failWrite(stream)
                throw error
            }
            return secret
        } catch (error: Exception) {
            secret.fill(0)
            throw error
        }
    }
}
