package dev.edgeever.mobile.core.network

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 实例 Base URL 规范化（ARCHITECTURE.md §4.1、SECURITY.md §3.1）。
 *
 * 规则：只允许 http/https；正式环境默认要求 https；规范化末尾斜杠；
 * 不允许把路径拼成双斜杠；每个实例独立保存凭据与同步状态。
 */
object BaseUrlNormalizer {

    sealed interface Result {
        data class Ok(val normalized: String) : Result
        data class Invalid(val reason: String) : Result
    }

    fun normalize(raw: String, requireHttps: Boolean = true): Result {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return Result.Invalid("Base URL 不能为空")

        val url: HttpUrl = trimmed.toHttpUrlOrNull()
            ?: return Result.Invalid("不是合法的 URL：$trimmed")

        if (url.scheme != "http" && url.scheme != "https") {
            return Result.Invalid("只支持 http/https，当前为 ${url.scheme}")
        }
        if (requireHttps && url.scheme != "https") {
            return Result.Invalid("正式环境要求 HTTPS")
        }

        // 丢弃 query / fragment，只保留 scheme://host[:port][/path]
        val builder = url.newBuilder()
            .query(null)
            .fragment(null)

        val normalized = builder.build().toString().trimEnd('/')
        return Result.Ok(normalized)
    }

    /** API 根路径拼接，保证不会出现双斜杠。 */
    fun apiPath(baseUrl: String, path: String): String {
        val base = baseUrl.trimEnd('/')
        val suffix = path.trimStart('/')
        return "$base/$suffix"
    }

    /** AccountKey = normalizedBaseUrl + userId（SECURITY.md §3.1）。 */
    fun accountKey(normalizedBaseUrl: String, userId: String): String =
        "$normalizedBaseUrl|$userId"
}
