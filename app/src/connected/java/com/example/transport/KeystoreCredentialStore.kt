package com.example.transport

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
import org.json.JSONObject

data class StoredDeviceCredentials(
  val relayOrigin: String,
  val deviceId: String,
  val deviceToken: String,
  val expiresAtIso: String,
)

/**
 * Encrypts paired device credentials using an Android Keystore AES-256-GCM key
 * with a fresh 12-byte random IV per write. Backup rules exclude this preference file.
 */
class KeystoreCredentialStore(context: Context) {
  private val prefs =
    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  @Synchronized
  fun save(credentials: StoredDeviceCredentials) {
    val json = JSONObject()
      .put("relayOrigin", credentials.relayOrigin)
      .put("deviceId", credentials.deviceId)
      .put("deviceToken", credentials.deviceToken)
      .put("expiresAtIso", credentials.expiresAtIso)
      .toString()

    val cipher = Cipher.getInstance(TRANSFORMATION)
    cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
    val iv = cipher.iv
    val ciphertext = cipher.doFinal(json.toByteArray(StandardCharsets.UTF_8))

    prefs.edit()
      .putString(KEY_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
      .putString(KEY_CIPHERTEXT, Base64.encodeToString(ciphertext, Base64.NO_WRAP))
      .apply()
  }

  @Synchronized
  fun load(): StoredDeviceCredentials? {
    val ivB64 = prefs.getString(KEY_IV, null) ?: return null
    val ctB64 = prefs.getString(KEY_CIPHERTEXT, null) ?: return null
    return try {
      val iv = Base64.decode(ivB64, Base64.NO_WRAP)
      val ciphertext = Base64.decode(ctB64, Base64.NO_WRAP)
      val key = getExistingSecretKey() ?: return null
      val cipher = Cipher.getInstance(TRANSFORMATION)
      cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
      val plaintext = String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
      val obj = JSONObject(plaintext)
      val origin = obj.optString("relayOrigin", "")
      val deviceId = obj.optString("deviceId", "")
      val token = obj.optString("deviceToken", "")
      val expiresAt = obj.optString("expiresAtIso", "")
      if (origin.isBlank() || deviceId.isBlank() || token.isBlank()) {
        null
      } else {
        StoredDeviceCredentials(origin, deviceId, token, expiresAt)
      }
    } catch (_: Exception) {
      clear()
      null
    }
  }

  @Synchronized
  fun clear() {
    prefs.edit().clear().commit()
    runCatching {
      val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
      if (ks.containsAlias(KEY_ALIAS)) {
        ks.deleteEntry(KEY_ALIAS)
      }
    }
  }

  private fun getExistingSecretKey(): SecretKey? {
    val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    val entry = ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
    return entry?.secretKey
  }

  private fun getOrCreateSecretKey(): SecretKey {
    getExistingSecretKey()?.let { return it }
    val keyGenerator =
      KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
    val spec = KeyGenParameterSpec.Builder(
      KEY_ALIAS,
      KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
    )
      .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
      .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
      .setKeySize(256)
      .setRandomizedEncryptionRequired(true)
      .build()
    keyGenerator.init(spec)
    return keyGenerator.generateKey()
  }

  companion object {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "revabridge_relay_cred_v2"
    private const val PREFS_NAME = "revabridge_secure_prefs"
    private const val KEY_IV = "cred_iv"
    private const val KEY_CIPHERTEXT = "cred_ct"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
  }
}
