package der.wegweiser.georouter.platform

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore as JavaKeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android: AES-GCM-Schlüssel im AndroidKeyStore, Ciphertext (IV verschlüsselt mitgespeichert)
 * in app-privaten SharedPreferences. Vor Nutzung muss [init] mit einem Context aufgerufen werden.
 * Ohne Initialisierung wird sicher fehlgeschlagen (false/null), nie unverschlüsselt gespeichert.
 */
actual class KeyStore actual constructor() {
    private val alias = "wegweiser.session.key.v1"

    private fun prefs(): SharedPreferences? =
        appContext?.getSharedPreferences("wegweiser.session", Context.MODE_PRIVATE)

    private fun secretKey(): SecretKey {
        synchronized(lock) {
            val keyStore = JavaKeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            generator.init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(256)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                    .build()
            )
            return generator.generateKey()
        }
    }

    actual fun put(key: String, value: ByteArray): Boolean {
        val preferences = prefs() ?: return false
        return try {
            synchronized(lock) {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, secretKey())
                val iv = cipher.iv
                val encrypted = cipher.doFinal(value)
                val blob = ByteArray(1 + iv.size + encrypted.size)
                blob[0] = iv.size.toByte()
                iv.copyInto(blob, 1)
                encrypted.copyInto(blob, 1 + iv.size)
                val encoded = Base64.getEncoder().encodeToString(blob)
                preferences.edit().putString(key, encoded).commit()
            }
        } catch (_: Exception) {
            false
        }
    }

    actual fun get(key: String): ByteArray? {
        val preferences = prefs() ?: return null
        val encoded = preferences.getString(key, null) ?: return null
        return try {
            synchronized(lock) {
                val blob = Base64.getDecoder().decode(encoded)
                if (blob.size < 1 + 12) return null
                val ivLength = blob[0].toInt() and 0xff
                if (ivLength !in 1..blob.size - 1) return null
                val iv = blob.copyOfRange(1, 1 + ivLength)
                val encrypted = blob.copyOfRange(1 + ivLength, blob.size)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
                cipher.doFinal(encrypted)
            }
        } catch (_: Exception) {
            null
        }
    }

    actual fun remove(key: String): Boolean {
        val preferences = prefs() ?: return false
        return preferences.edit().remove(key).commit()
    }

    companion object {
        @Volatile private var appContext: Context? = null
        private val lock = Any()

        fun init(context: Context) {
            appContext = context.applicationContext
        }
    }
}
