package com.jntm233.solver.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** DeepSeek API Key 仅以 Android Keystore AES-GCM 密文保存本机，不保存明文。 */
class CredentialsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("solver_credentials", Context.MODE_PRIVATE)

    fun saveAiApiKey(apiKey: String) {
        val value = apiKey.trim()
        if (value.isEmpty()) {
            prefs.edit().remove(KEY_AI_API_KEY).apply()
            return
        }
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey())
            val data = cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8))
            prefs.edit().putString(KEY_AI_API_KEY, Base64.encodeToString(data, Base64.NO_WRAP)).apply()
        } catch (_: Exception) {
            // 加密失败不保存明文
        }
    }

    fun loadAiApiKey(): String {
        val encoded = prefs.getString(KEY_AI_API_KEY, null) ?: return ""
        return try {
            val data = Base64.decode(encoded, Base64.NO_WRAP)
            if (data.size < 13) return ""
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, data.copyOfRange(0, 12)))
            String(cipher.doFinal(data.copyOfRange(12, data.size)), Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }

    fun clearAiApiKey() {
        prefs.edit().remove(KEY_AI_API_KEY).apply()
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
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

    companion object {
        private const val KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "solver_ai_key_v1"
        private const val PREFS = "solver_credentials"
        private const val KEY_AI_API_KEY = "ai_api_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
