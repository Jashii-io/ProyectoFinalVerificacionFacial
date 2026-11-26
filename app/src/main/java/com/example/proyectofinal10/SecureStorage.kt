
package com.example.proyectofinal10

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class SecureStorage(context: Context) {

    private val preferences = context.getSharedPreferences(
        "SecureFaceRecognition",
        Context.MODE_PRIVATE
    )

    private val keyAlias = "FaceRecognitionKey"
    private val transformation = "AES/GCM/NoPadding"

    // Obtener la clave o crearla si todavía no existe
    private fun getSecretKey(): SecretKey {

        val keyStore = KeyStore.getInstance("AndroidKeyStore")
        keyStore.load(null)

        val existingKey = keyStore.getKey(keyAlias, null)

        if (existingKey != null) {
            return existingKey as SecretKey
        }

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            "AndroidKeyStore"
        )

        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or
                    KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(
                KeyProperties.ENCRYPTION_PADDING_NONE
            )
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()

        keyGenerator.init(spec)

        return keyGenerator.generateKey()
    }

    // Cifrar texto
    fun encrypt(value: String): String {

        val cipher = Cipher.getInstance(transformation)

        cipher.init(
            Cipher.ENCRYPT_MODE,
            getSecretKey()
        )

        val encrypted = cipher.doFinal(
            value.toByteArray(Charsets.UTF_8)
        )

        val iv = cipher.iv

        val combined = ByteBuffer.allocate(
            iv.size + encrypted.size
        )
            .put(iv)
            .put(encrypted)
            .array()

        return Base64.encodeToString(
            combined,
            Base64.NO_WRAP
        )
    }

    // Descifrar texto
    fun decrypt(value: String): String {

        val combined = Base64.decode(
            value,
            Base64.NO_WRAP
        )

        val buffer = ByteBuffer.wrap(combined)

        val iv = ByteArray(12)
        buffer.get(iv)

        val encrypted = ByteArray(buffer.remaining())
        buffer.get(encrypted)

        val cipher = Cipher.getInstance(transformation)

        cipher.init(
            Cipher.DECRYPT_MODE,
            getSecretKey(),
            GCMParameterSpec(128, iv)
        )

        val decrypted = cipher.doFinal(encrypted)

        return String(
            decrypted,
            Charsets.UTF_8
        )
    }

    // Guardar información cifrada
    fun save(key: String, value: String): Boolean {

        return try {
            val encrypted = encrypt(value)

            preferences.edit()
                .putString(key, encrypted)
                .commit()

        } catch (e: Exception) {
            false
        }
    }

    // Recuperar información descifrada
    fun get(key: String): String? {

        return try {
            val encrypted = preferences.getString(key, null)

            if (encrypted == null) {
                null
            } else {
                decrypt(encrypted)
            }

        } catch (e: Exception) {
            null
        }
    }

    // Eliminar información
    fun remove(key: String) {
        preferences.edit()
            .remove(key)
            .apply()
    }
}
