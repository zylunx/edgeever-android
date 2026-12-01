package dev.edgeever.mobile.data.preferences

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.edgeever.mobile.core.security.CredentialCipher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import java.io.File
import javax.inject.Singleton

@Serializable
data class SavedFilter(
    val accountId: String,
    val query: String = "",
    val notebookId: String? = null,
    val tag: String? = null,
) {
    val label: String get() = listOfNotNull(query.takeIf(String::isNotBlank), tag?.let { "#$it" }, notebookId?.let { "笔记本筛选" }).joinToString(" · ").ifBlank { "全部笔记" }
}

@Serializable
data class AppPreferencesState(
    val themeMode: String = "system",
    val layout: String = "grid",
    val sort: String = "updated",
    val fontSize: Float = 17f,
    val lineHeight: Float = 1.65f,
    val outlineCollapsed: Boolean = false,
    val focusMode: Boolean = false,
    val aiEndpoint: String = "https://api.openai.com/v1",
    val aiModel: String = "",
    val filters: List<SavedFilter> = emptyList(),
    /** Account-scoped tag definitions, including empty tags. Values index semantic palette roles. */
    val tagColors: Map<String, Int> = emptyMap(),
)

/** Small UI preferences only; note bodies and pending operations live in Room. */
@Singleton
class AppPreferences @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cipher: CredentialCipher,
) {
    private val storage = context.getSharedPreferences("edgeever_appearance", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val mutable = MutableStateFlow(
        runCatching { json.decodeFromString<AppPreferencesState>(storage.getString("state", null) ?: "{}") }.getOrDefault(AppPreferencesState()),
    )
    val state: StateFlow<AppPreferencesState> = mutable.asStateFlow()

    @Synchronized
    fun update(transform: (AppPreferencesState) -> AppPreferencesState) {
        val next = transform(mutable.value).let { it.copy(fontSize = it.fontSize.coerceIn(14f, 24f), lineHeight = it.lineHeight.coerceIn(1.2f, 2.2f)) }
        storage.edit().putString("state", json.encodeToString(next)).apply()
        mutable.value = next
    }

    fun aiKey(): String = storage.getString("ai_key_encrypted", null)?.let { runCatching { cipher.decrypt(it) }.getOrNull() }.orEmpty()

    fun setAiKey(key: String) {
        if (key.isBlank()) storage.edit().remove("ai_key_encrypted").apply()
        else storage.edit().putString("ai_key_encrypted", cipher.encrypt(key.trim())).apply()
    }

    fun rememberFilter(filter: SavedFilter) = update { current ->
        current.copy(filters = (listOf(filter) + current.filters.filterNot { it == filter }).take(20))
    }

    fun tagKey(accountId: String, tag: String): String = "$accountId\u001f$tag"

    /** 本机附件目录，用于设置页统计用量（只读统计，不修改内容）。 */
    fun attachmentRoot(): String = File(context.filesDir, "memo-editor").path
}
