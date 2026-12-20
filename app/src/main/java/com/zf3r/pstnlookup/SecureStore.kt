package com.zf3r.pstnlookup

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Local settings + device credentials.
 * The device secret is encrypted with an AES-GCM key held in the Android Keystore,
 * so the stored value is useless outside this app on this device.
 */
class SecureStore(context: Context) {

    private val prefs = context.getSharedPreferences("pstn_prefs", Context.MODE_PRIVATE)

    var baseUrl: String
        get() = prefs.getString("base_url", DEFAULT_BASE_URL) ?: DEFAULT_BASE_URL
        set(v) = prefs.edit().putString("base_url", normalizeBase(v)).apply()

    var apiPath: String
        get() = prefs.getString("api_path", DEFAULT_API_PATH) ?: DEFAULT_API_PATH
        set(v) = prefs.edit().putString("api_path", v.trim()).apply()

    /** none | pending | approved */
    var state: String
        get() = prefs.getString("state", "none") ?: "none"
        set(v) = prefs.edit().putString("state", v).apply()

    var userName: String
        get() = prefs.getString("user_name", "") ?: ""
        set(v) = prefs.edit().putString("user_name", v).apply()

    val deviceId: String?
        get() = prefs.getString("device_id", null)

    fun secret(): String? {
        val enc = prefs.getString("secret_enc", null) ?: return null
        return try {
            val raw = Base64.decode(enc, Base64.NO_WRAP)
            val iv = raw.copyOfRange(0, 12)
            val ct = raw.copyOfRange(12, raw.size)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            String(c.doFinal(ct), Charsets.UTF_8)
        } catch (e: Exception) {
            null
        }
    }

    /** Creates a fresh device id + secret and stores them. Returns (deviceId, secret). */
    fun newCredentials(): Pair<String, String> {
        val id = UUID.randomUUID().toString()
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val secret = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val ct = c.doFinal(secret.toByteArray(Charsets.UTF_8))
        val blob = Base64.encodeToString(c.iv + ct, Base64.NO_WRAP)
        prefs.edit().putString("device_id", id).putString("secret_enc", blob).apply()
        return id to secret
    }

    /** Forget this device (keeps server URL settings). */
    fun clearDevice() {
        prefs.edit().remove("device_id").remove("secret_enc").putString("state", "none").remove("user_name").apply()
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    companion object {
        private const val ALIAS = "pstn_device_secret"
        const val DEFAULT_BASE_URL = "https://busmd.zf3r.com"
        const val DEFAULT_API_PATH = "/api"

        /**
         * Accepts what people paste: "busmd.zf3r.com", "https://busmd.zf3r.com/",
         * or a full page address such as "https://busmd.zf3r.com/pstn_lookup.php".
         * Returns scheme + host (+ any folder), without a trailing slash or file name.
         */
        fun normalizeBase(raw: String): String {
            var s = raw.trim()
            if (s.isEmpty()) return DEFAULT_BASE_URL
            if (!s.contains("://")) s = "https://$s"
            s = s.trimEnd('/')
            val hostStart = s.indexOf("://") + 3
            val lastSlash = s.lastIndexOf('/')
            if (s.endsWith(".php", ignoreCase = true) && lastSlash >= hostStart) {
                s = s.substring(0, lastSlash)
            }
            return s.trimEnd('/')
        }
    }
}
