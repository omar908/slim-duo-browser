package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class MyAnimeListTokenStore(context: Context) {
    private val preferences = context.getSharedPreferences("myanimelist_tracker", Context.MODE_PRIVATE)

    fun read(): MyAnimeListTokens? {
        val value = preferences.getString("tokens", null) ?: return null
        return try {
            val (iv, ciphertext) = value.split('.', limit = 2)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, decode(iv)))
            val data = JSONObject(cipher.doFinal(decode(ciphertext)).toString(Charsets.UTF_8))
            MyAnimeListTokens(data.getString("access"), data.getString("refresh"))
        } catch (_: Exception) {
            clear()
            throw MyAnimeListApi.Failure("The saved MyAnimeList connection could not be opened. Connect again.")
        }
    }

    fun write(tokens: MyAnimeListTokens) {
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val data = JSONObject().put("access", tokens.access).put("refresh", tokens.refresh)
            val ciphertext = cipher.doFinal(data.toString().toByteArray(Charsets.UTF_8))
            check(preferences.edit().putString("tokens", "${encode(cipher.iv)}.${encode(ciphertext)}").commit())
        } catch (_: Exception) {
            throw MyAnimeListApi.Failure("Could not save the MyAnimeList connection on this device.")
        }
    }

    fun clear() {
        if (!preferences.edit().remove("tokens").commit()) {
            throw MyAnimeListApi.Failure("Could not clear the saved MyAnimeList connection.")
        }
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build())
            generateKey()
        }
    }

    private fun encode(value: ByteArray): String = Base64.encodeToString(value, Base64.NO_WRAP)
    private fun decode(value: String): ByteArray = Base64.decode(value, Base64.NO_WRAP)

    private companion object {
        const val ALIAS = "slimbrowser_myanimelist"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
