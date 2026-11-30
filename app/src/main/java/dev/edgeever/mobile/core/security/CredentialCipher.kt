package dev.edgeever.mobile.core.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 凭据加密存储（SECURITY.md §2.1、TECH_STACK.md §3）。
 *
 * 方案：Android Keystore 生成 AES-256 密钥 + AES-GCM 加密，密文以 Base64 落到应用私有文件。
 * 不使用 EncryptedSharedPreferences（官方已 deprecated）。
 *
 * 约束：本类只负责"加密 / 解密字节"，不决定存放位置；调用方负责把密文写到私有目录。
 */
@Singleton
class CredentialCipher @Inject constructor() {

    private val keyStore: KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun getOrCreateKey(): SecretKey {
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    /** 返回 Base64(iv || ciphertext)，可直接写入私有文件。 */
    fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + encrypted.size)
        iv.copyInto(combined, 0)
        encrypted.copyInto(combined, iv.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    fun decrypt(encoded: String): String {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        require(combined.size > IV_SIZE) { "ciphertext too short" }
        val iv = combined.copyOfRange(0, IV_SIZE)
        val ciphertext = combined.copyOfRange(IV_SIZE, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_BITS, iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "edgeever_credential_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
        const val TAG_BITS = 128
    }
}

/**
 * 日志脱敏（SECURITY.md §2.3）。
 * 任何写入日志的 token / 密码 / Authorization 头都必须先经过这里。
 */
object LogRedactor {
    private val sensitiveKeys = listOf("token", "password", "authorization", "secret", "apiKey", "apikey")

    fun redact(value: String?): String {
        if (value.isNullOrEmpty()) return ""
        return if (value.length <= 8) "***" else "${value.take(4)}***${value.takeLast(2)}"
    }

    fun redactMap(map: Map<String, Any?>): Map<String, Any?> = map.mapValues { (key, value) ->
        if (sensitiveKeys.any { key.lowercase().contains(it) }) "***" else value
    }

    fun redactHeader(name: String, value: String): String =
        if (sensitiveKeys.any { name.lowercase().contains(it) }) "***" else value
}
