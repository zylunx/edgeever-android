package dev.edgeever.mobile.feature.memo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.AtomicFile
import android.util.Base64
import android.webkit.MimeTypeMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/** Editor-owned, account-isolated local files. No upload is implied by importing a file. */
class MemoLocalFiles(private val context: Context) {
    private val root = File(context.filesDir, "memo-editor").apply { mkdirs() }
    private val lock = Any()

    fun scope(accountId: String, memoId: String): String = MessageDigest.getInstance("SHA-256")
        .digest("$accountId\u0000$memoId".toByteArray()).joinToString("") { "%02x".format(it) }

    fun readTitleDraft(scope: String): String? = synchronized(lock) {
        runCatching { File(noteDirectory(scope), "title-draft.txt").takeIf(File::exists)?.readText() }.getOrNull()
    }

    fun writeTitleDraft(scope: String, title: String?) = synchronized(lock) {
        val file = File(noteDirectory(scope), "title-draft.txt")
        if (title == null) file.delete() else atomicWrite(file, title)
        Unit
    }

    fun history(scope: String): List<LocalMemoVersion> = synchronized(lock) {
        runCatching {
            val array = JSONArray(File(noteDirectory(scope), "history.json").takeIf(File::exists)?.readText() ?: "[]")
            (0 until array.length()).map { i ->
                val item = array.getJSONObject(i)
                LocalMemoVersion(item.getString("id"), item.optString("title"), item.getString("markdown"), item.getLong("createdAt"))
            }
        }.getOrDefault(emptyList())
    }

    fun checkpoint(scope: String, title: String, markdown: String) = synchronized(lock) {
        val old = history(scope)
        if (old.firstOrNull()?.let { it.markdown == markdown && it.title == title } == true) return@synchronized
        val versions = (listOf(LocalMemoVersion(UUID.randomUUID().toString(), title, markdown, System.currentTimeMillis())) + old).take(40)
        val json = JSONArray().apply { versions.forEach { version ->
            put(JSONObject().put("id", version.id).put("title", version.title).put("markdown", version.markdown).put("createdAt", version.createdAt))
        } }
        atomicWrite(File(noteDirectory(scope), "history.json"), json.toString())
    }

    suspend fun importAttachment(scope: String, uri: Uri, compressImage: Boolean = true): LocalMemoAttachment = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        var name = "附件"
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                name = cursor.getString(0) ?: name
                if (!cursor.isNull(1)) require(cursor.getLong(1) <= MAX_ATTACHMENT_BYTES) { "本地附件限 25 MB，请先压缩后重试" }
            }
        }
        val originalMime = resolver.getType(uri) ?: "application/octet-stream"
        val input = resolver.openInputStream(uri) ?: error("无法读取所选附件")
        var bytes = input.use { stream ->
            val buffer = ByteArrayOutputStream()
            val chunk = ByteArray(16_384)
            var total = 0
            while (true) {
                val count = stream.read(chunk)
                if (count < 0) break
                total += count
                require(total <= MAX_ATTACHMENT_BYTES) { "本地附件限 25 MB，请先压缩后重试" }
                buffer.write(chunk, 0, count)
            }
            buffer.toByteArray()
        }
        var mime = originalMime
        val image = originalMime.startsWith("image/")
        if (image && compressImage && originalMime !in setOf("image/gif", "image/svg+xml")) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 2560 || bounds.outHeight / sample > 2560) sample *= 2
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            if (bitmap != null) {
                val output = ByteArrayOutputStream()
                val format = if (bitmap.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                bitmap.compress(format, if (bitmap.hasAlpha()) 100 else 85, output)
                val compressed = output.toByteArray()
                if (compressed.size < bytes.size) {
                    bytes = compressed
                    mime = if (bitmap.hasAlpha()) "image/png" else "image/jpeg"
                }
                bitmap.recycle()
            }
        }
        persistAttachment(scope, name, mime, bytes, image)
    }

    suspend fun saveDrawing(scope: String, png: ByteArray): LocalMemoAttachment = withContext(Dispatchers.IO) {
        persistAttachment(scope, "手绘-${System.currentTimeMillis()}.png", "image/png", png, true)
    }

    private fun persistAttachment(scope: String, name: String, mime: String, bytes: ByteArray, image: Boolean): LocalMemoAttachment {
        val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)?.takeIf { it.matches(Regex("[a-zA-Z0-9]{1,12}")) } ?: "bin"
        val id = "${UUID.randomUUID()}.$extension"
        val directory = File(noteDirectory(scope), "attachments").apply { mkdirs() }
        val file = File(directory, id)
        file.outputStream().use { it.write(bytes) }
        synchronized(lock) {
            val indexFile = File(directory, "index.json")
            val index = runCatching { JSONObject(indexFile.takeIf(File::exists)?.readText() ?: "{}") }.getOrDefault(JSONObject())
            index.put(id, JSONObject().put("name", name).put("mime", mime).put("size", bytes.size))
            atomicWrite(indexFile, index.toString())
        }
        return LocalMemoAttachment(name, "$LOCAL_ORIGIN/attachments/$scope/$id", mime, bytes.size.toLong(), image)
    }

    fun resolveAttachment(scope: String, requestedScope: String, id: String): Pair<File, String>? {
        if (scope != requestedScope || !validScope(scope) || !id.matches(Regex("[a-f0-9-]{36}\\.[a-zA-Z0-9]{1,12}"))) return null
        val directory = File(noteDirectory(scope), "attachments")
        val file = File(directory, id)
        if (!file.isFile) return null
        val mime = synchronized(lock) {
            runCatching { JSONObject(File(directory, "index.json").readText()).getJSONObject(id).getString("mime") }.getOrDefault("application/octet-stream")
        }
        // SVG may contain script/foreignObject and is treated as a download, never loaded in the trusted WebView origin.
        if (mime == "image/svg+xml" || mime == "text/html" || mime.contains("javascript")) return null
        return file to mime
    }

    fun portableContent(scope: String, content: String): String = LOCAL_ATTACHMENT_REGEX.replace(content) { match ->
        val resolved = resolveAttachment(scope, match.groupValues[1], match.groupValues[2]) ?: return@replace match.value
        "data:${resolved.second};base64,${Base64.encodeToString(resolved.first.readBytes(), Base64.NO_WRAP)}"
    }

    private fun noteDirectory(scope: String): File {
        require(validScope(scope)) { "无效笔记文件范围" }
        return File(root, scope).apply { mkdirs() }
    }

    private fun atomicWrite(file: File, text: String) {
        val atomic = AtomicFile(file)
        val stream = atomic.startWrite()
        try { stream.write(text.toByteArray()); atomic.finishWrite(stream) }
        catch (error: Throwable) { atomic.failWrite(stream); throw error }
    }

    private fun validScope(scope: String) = scope.matches(Regex("[a-f0-9]{64}"))

    companion object {
        const val LOCAL_ORIGIN = "https://editor.edgeever.local"
        private const val MAX_ATTACHMENT_BYTES = 25 * 1024 * 1024
        private val LOCAL_ATTACHMENT_REGEX = Regex("https://editor\\.edgeever\\.local/attachments/([a-f0-9]{64})/([a-f0-9-]{36}\\.[a-zA-Z0-9]{1,12})")
    }
}

data class LocalMemoVersion(val id: String, val title: String, val markdown: String, val createdAt: Long)
data class LocalMemoAttachment(val name: String, val url: String, val mime: String, val size: Long, val image: Boolean) {
    fun markdown(): String {
        val label = name.replace("[", "(").replace("]", ")").replace("\n", " ")
        return if (image && mime != "image/svg+xml") "\n![$label]($url)\n" else "\n[$label]($url)\n"
    }
}
