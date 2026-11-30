package dev.edgeever.mobile.core.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 统一错误信封（API.md「通用约定 → 错误响应」，CONFIRMED）：
 * { "error": { "code": "...", "message": "...", "details": {...} } }
 */
@Serializable
data class ApiErrorEnvelope(
    val error: ApiErrorBody,
)

@Serializable
data class ApiErrorBody(
    val code: String,
    val message: String,
    val details: Map<String, String>? = null,
)

/**
 * 服务端错误码 → 客户端行为映射（ARCHITECTURE.md §4.4）。
 * 只登记 API.md 已确认的错误码；未确认的一律归入 UNKNOWN，不臆造语义。
 */
enum class ApiErrorKind {
    BAD_REQUEST,
    UNAUTHORIZED,
    MFA_REQUIRED,
    FORBIDDEN,
    SCOPE_MISSING,
    NOTEBOOK_ACCESS_DENIED,
    NOT_FOUND,
    REVISION_CONFLICT,
    CONTENT_CONFLICT,
    EDIT_SESSION_CONFLICT,
    EDIT_SESSION_REQUIRED,
    PAYLOAD_TOO_LARGE,
    RATE_LIMITED,
    SERVER_ERROR,
    AUTH_NOT_CONFIGURED,
    UNKNOWN,
}

data class ApiFailure(
    val kind: ApiErrorKind,
    val httpStatus: Int,
    val code: String,
    val message: String,
    val details: Map<String, String>? = null,
)

class ApiException(val failure: ApiFailure) : Exception("${failure.httpStatus} ${failure.code}: ${failure.message}")

object ApiErrorMapper {

    fun from(httpStatus: Int, code: String?, message: String?, details: Map<String, String>?): ApiFailure {
        val kind = when {
            code == "mfa_required" -> ApiErrorKind.MFA_REQUIRED
            code == "edit_session_required" -> ApiErrorKind.EDIT_SESSION_REQUIRED
            code == "revision_conflict" -> ApiErrorKind.REVISION_CONFLICT
            code == "content_conflict" -> ApiErrorKind.CONTENT_CONFLICT
            code == "edit_session_conflict" -> ApiErrorKind.EDIT_SESSION_CONFLICT
            code == "notebook_access_denied" -> ApiErrorKind.NOTEBOOK_ACCESS_DENIED
            code == "auth_not_configured" -> ApiErrorKind.AUTH_NOT_CONFIGURED
            code != null && code.startsWith("Missing required scope") -> ApiErrorKind.SCOPE_MISSING
            httpStatus == 400 -> ApiErrorKind.BAD_REQUEST
            httpStatus == 401 -> ApiErrorKind.UNAUTHORIZED
            httpStatus == 403 -> ApiErrorKind.FORBIDDEN
            httpStatus == 404 -> ApiErrorKind.NOT_FOUND
            httpStatus == 409 -> ApiErrorKind.REVISION_CONFLICT
            httpStatus == 413 -> ApiErrorKind.PAYLOAD_TOO_LARGE
            httpStatus == 428 -> ApiErrorKind.EDIT_SESSION_REQUIRED
            httpStatus == 429 -> ApiErrorKind.RATE_LIMITED
            httpStatus in 500..599 -> ApiErrorKind.SERVER_ERROR
            else -> ApiErrorKind.UNKNOWN
        }
        return ApiFailure(
            kind = kind,
            httpStatus = httpStatus,
            code = code ?: "unknown",
            message = message ?: "",
            details = details,
        )
    }

    /** 该错误是否值得自动重试（指数退避）；401/403/409/428 都不重试。 */
    fun isRetryable(failure: ApiFailure): Boolean = when (failure.kind) {
        ApiErrorKind.RATE_LIMITED, ApiErrorKind.SERVER_ERROR -> true
        else -> false
    }
}

/** 认证会话（API.md §1.1 / §1.3，CONFIRMED）。 */
@Serializable
data class AuthSessionResponse(
    val authRequired: Boolean = true,
    val authenticated: Boolean = false,
    val demoMode: Boolean = false,
    val user: AuthUser? = null,
    @SerialName("sessionToken") val sessionToken: String? = null,
    val mfaRebindRequired: Boolean = false,
)

@Serializable
data class AuthUser(
    val id: String,
    val username: String,
    val displayName: String? = null,
    val role: String = "member",
)

@Serializable
data class LoginRequest(
    val username: String,
    val password: String,
    val deviceId: String? = null,
    val locale: String? = null,
)
