package com.gojo.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores the API key encrypted with an AES-256-GCM key that lives in the Android Keystore
 * (the key material never leaves secure hardware / the keystore process).
 * Only the ciphertext + IV are written to SharedPreferences. The key is never logged.
 */
class SecureKeyStore(context: Context) {

    private val prefs = context.getSharedPreferences("gojo_secure", Context.MODE_PRIVATE)

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    fun save(apiKey: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val ct = cipher.doFinal(apiKey.toByteArray(Charsets.UTF_8))
        prefs.edit()
            .putString(PREF_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString(PREF_CT, Base64.encodeToString(ct, Base64.NO_WRAP))
            .apply()
    }

    /** Returns the key, or null if none is stored or it can no longer be decrypted. */
    fun load(): String? = try {
        val iv = prefs.getString(PREF_IV, null)?.let { Base64.decode(it, Base64.NO_WRAP) }
        val ct = prefs.getString(PREF_CT, null)?.let { Base64.decode(it, Base64.NO_WRAP) }
        if (iv == null || ct == null) {
            null
        } else {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        }
    } catch (e: Exception) {
        null
    }

    fun clear() {
        prefs.edit().remove(PREF_IV).remove(PREF_CT).apply()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "gojo_api_key_aes"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val PREF_IV = "iv"
        const val PREF_CT = "ct"
    }
}
