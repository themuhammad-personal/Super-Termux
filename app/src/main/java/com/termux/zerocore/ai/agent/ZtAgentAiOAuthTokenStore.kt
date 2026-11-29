package com.termux.zerocore.ai.agent

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores short-lived OAuth access tokens encrypted with an Android Keystore AES-GCM key.
 *
 * Tokens are deliberately kept out of ZTUserBean/Gson preferences and are never logged.
 */
object ZtAgentAiOAuthTokenStore {
    private const val PREFS_NAME = "zt_agent_ai_oauth_secure"
    private const val CIPHER_KEY = "vertex_access_token_cipher"
    private const val IV_KEY = "vertex_access_token_iv"
    private const val EXPIRY_KEY = "vertex_access_token_expiry"
    private const val KEY_ALIAS = "zt_agent_ai_vertex_oauth_aes"
    private const val TOKEN_EXPIRY_SKEW_MS = 60_000L
    private const val GCM_TAG_LENGTH_BITS = 128

    fun save(context: Context, token: String, expiresInSeconds: Long) {
        require(token.isNotBlank()) { "OAuth access token is empty" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(token.toByteArray(StandardCharsets.UTF_8))
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(CIPHER_KEY, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString(IV_KEY, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putLong(
                EXPIRY_KEY,
                System.currentTimeMillis() + expiresInSeconds.coerceIn(60L, 86_400L) * 1000L
            )
            .apply()
    }

    fun getValidAccessToken(context: Context): String? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val expiresAt = prefs.getLong(EXPIRY_KEY, 0L)
        if (expiresAt <= System.currentTimeMillis() + TOKEN_EXPIRY_SKEW_MS) {
            clear(context)
            return null
        }
        val cipherText = prefs.getString(CIPHER_KEY, null) ?: run {
            clear(context)
            return null
        }
        val ivText = prefs.getString(IV_KEY, null) ?: run {
            clear(context)
            return null
        }
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val iv = Base64.decode(ivText, Base64.NO_WRAP)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            String(cipher.doFinal(Base64.decode(cipherText, Base64.NO_WRAP)), StandardCharsets.UTF_8)
                .takeIf { it.isNotBlank() }
                ?: run {
                    clear(context)
                    null
                }
        } catch (_: Exception) {
            clear(context)
            null
        }
    }

    fun hasValidAccessToken(context: Context): Boolean = getValidAccessToken(context) != null

    fun clear(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(CIPHER_KEY)
            .remove(IV_KEY)
            .remove(EXPIRY_KEY)
            .apply()
        try {
            val keyStore = KeyStore.getInstance("AndroidKeyStore")
            keyStore.load(null)
            if (keyStore.containsAlias(KEY_ALIAS)) keyStore.deleteEntry(KEY_ALIAS)
        } catch (_: Exception) {
            // Local encrypted preference data is cleared even if Keystore cleanup is unavailable.
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore")
        keyStore.load(null)
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}
