package dev.edgeever.mobile.core.security

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import dev.edgeever.mobile.core.network.BaseUrlNormalizer

/**
 * 凭据仓库（SECURITY.md §2.1）。
 *
 * 存储方案：
 *  - 明文只在内存中短暂存在；
 *  - 落盘前用 [CredentialCipher]（Android Keystore + AES-GCM）加密；
 *  - 密文写入应用私有目录 `files/credentials/<accountKeyHash>.enc`，不进 DataStore、
 *    不进 Room、不进日志（规则 8）。
 *  - 每个 AccountKey（normalizedBaseUrl + userId）独立一份，实现多实例隔离。
 */
@Serializable
data class StoredCredential(
    val baseUrl: String,
    val userId: String,
    val username: String,
    val displayName: String? = null,
    val role: String = "member",
    /** 交互式 session token（登录得到）或 API Token（用户手动填） */
    val token: String,
    val tokenKind: String = TOKEN_KIND_SESSION,
    val mfaRebindRequired: Boolean = false,
    val savedAt: Long = 0L,
) {
    companion object {
        const val TOKEN_KIND_SESSION = "session"
        const val TOKEN_KIND_API = "api"
    }
}

/** 凭据存储抽象，便于单测替换（JVM 单测没有 Android Keystore）。 */
interface CredentialStore {
    suspend fun save(credential: StoredCredential)
    suspend fun load(baseUrl: String, userId: String): StoredCredential?
    suspend fun loadForBaseUrl(baseUrl: String): StoredCredential?
    /** 冷启动时没有实例地址输入，也要能找回上一次登录的账号。 */
    suspend fun loadMostRecent(): StoredCredential?
    suspend fun delete(baseUrl: String, userId: String)
    suspend fun deleteAll()
    fun accountKeyOf(baseUrl: String, userId: String): String
}

@Singleton
class KeystoreCredentialStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cipher: CredentialCipher,
    private val json: Json,
) : CredentialStore {

    private val dir: File by lazy {
        File(context.filesDir, "credentials").apply { mkdirs() }
    }

    private fun fileFor(accountKey: String): File {
        val safe = accountKey.hashCode().toUInt().toString(16)
        return File(dir, "$safe.enc")
    }

    override suspend fun save(credential: StoredCredential) = withContext(Dispatchers.IO) {
        val payload = json.encodeToString(StoredCredential.serializer(), credential)
        val encrypted = cipher.encrypt(payload)
        fileFor(accountKeyOf(credential.baseUrl, credential.userId))
            .writeText(encrypted, Charsets.UTF_8)
    }

    override suspend fun load(baseUrl: String, userId: String): StoredCredential? = withContext(Dispatchers.IO) {
        val file = fileFor(accountKeyOf(baseUrl, userId))
        if (!file.exists()) return@withContext null
        runCatching {
            val plain = cipher.decrypt(file.readText(Charsets.UTF_8))
            json.decodeFromString(StoredCredential.serializer(), plain)
        }.getOrNull()
    }

    override suspend fun loadForBaseUrl(baseUrl: String): StoredCredential? = withContext(Dispatchers.IO) {
        // 单实例场景下按 baseUrl 找回最近一次登录的账号
        dir.listFiles()
            ?.mapNotNull { file ->
                runCatching {
                    val plain = cipher.decrypt(file.readText(Charsets.UTF_8))
                    json.decodeFromString(StoredCredential.serializer(), plain)
                }.getOrNull()
            }
            ?.filter { it.baseUrl == baseUrl }
            ?.maxByOrNull { it.savedAt }
    }

    override suspend fun loadMostRecent(): StoredCredential? = withContext(Dispatchers.IO) {
        dir.listFiles()
            ?.mapNotNull { file ->
                runCatching {
                    val plain = cipher.decrypt(file.readText(Charsets.UTF_8))
                    json.decodeFromString(StoredCredential.serializer(), plain)
                }.getOrNull()
            }
            ?.maxByOrNull { it.savedAt }
    }

    override suspend fun delete(baseUrl: String, userId: String) = withContext(Dispatchers.IO) {
        fileFor(accountKeyOf(baseUrl, userId)).delete()
        Unit
    }

    override suspend fun deleteAll() = withContext(Dispatchers.IO) {
        dir.listFiles()?.forEach { it.delete() }
        Unit
    }

    override fun accountKeyOf(baseUrl: String, userId: String): String =
        BaseUrlNormalizer.accountKey(baseUrl, userId)
}
