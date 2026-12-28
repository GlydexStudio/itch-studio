package com.glydexstudio.itchstudio.data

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
 * Stores the itch.io API key encrypted with AES-GCM. The encryption key lives in the Android
 * Keystore and cannot be exported. Only the encrypted bytes are kept in app-private storage,
 * which is excluded from backups (allowBackup is false).
 */
object CredentialStore {

    private const val PREFS = "credential_store"
    private const val PREF_IV = "api_key_iv"
    private const val PREF_CIPHERTEXT = "api_key_ciphertext"
    private const val KEY_ALIAS = "itch_studio_api_key_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val TAG_BITS = 128

    /** Encrypts and stores the key. Throws if the write fails, so callers never report a false save. */
    fun save(context: Context, apiKey: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val ciphertext = cipher.doFinal(apiKey.toByteArray(Charsets.UTF_8))
        val written = prefs(context).edit()
            .putString(PREF_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString(PREF_CIPHERTEXT, Base64.encodeToString(ciphertext, Base64.NO_WRAP))
            .commit()
        check(written) { "The key could not be written to storage." }
    }

    /**
     * Returns the saved key, or null if none is saved. If the stored bytes cannot be decrypted
     * (for example after the Keystore was reset), the stored copy is removed and an
     * IllegalStateException explains that the key must be pasted again.
     */
    fun load(context: Context): String? {
        val prefs = prefs(context)
        val ivText = prefs.getString(PREF_IV, null) ?: return null
        val ciphertextText = prefs.getString(PREF_CIPHERTEXT, null) ?: return null
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val iv = Base64.decode(ivText, Base64.NO_WRAP)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_BITS, iv))
            val plain = cipher.doFinal(Base64.decode(ciphertextText, Base64.NO_WRAP))
            String(plain, Charsets.UTF_8)
        } catch (e: Exception) {
            clear(context)
            throw IllegalStateException("The saved key could not be read. Paste it again in Settings.")
        }
    }

    fun hasKey(context: Context): Boolean = prefs(context).contains(PREF_CIPHERTEXT)

    fun clear(context: Context) {
        prefs(context).edit().remove(PREF_IV).remove(PREF_CIPHERTEXT).commit()
    }

    /** Shows only the last four characters, for display. */
    fun hint(key: String): String = if (key.length > 8) key.takeLast(4) else "****"

    /** One sentence for the screen describing the saved key. Never includes the full key. */
    fun describe(context: Context): String {
        if (!hasKey(context)) return "No API key saved."
        return try {
            val key = load(context)
            if (key == null) "No API key saved." else "Saved, ends in ${hint(key)}."
        } catch (e: Exception) {
            e.message ?: "The saved key could not be read."
        }
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
