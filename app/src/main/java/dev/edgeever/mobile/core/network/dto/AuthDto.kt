package dev.edgeever.mobile.core.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 认证相关 DTO。
 *
 * 事实来源：API.md §1（CONFIRMED，2026-11-28 在自建实例实测复核）。
 * 实测结论记录在 docs/API_VERIFIED.md。
 */

@Serializable
data class HealthResponse(
    val ok: Boolean,
    val name: String? = null,
    val tableSchemaVersion: Int? = null,
    val runtime: String? = null,
    val authMode: String? = null,
    val build: String? = null,
    val migration: String? = null,
    val objectStorageProvider: String? = null,
)

@Serializable
data class AuthSessionResponse(
    val authRequired: Boolean = true,
    val authenticated: Boolean = false,
    val demoMode: Boolean = false,
    val user: AuthUserDto? = null,
    val mfaRebindRequired: Boolean = false,
)

@Serializable
data class AuthUserDto(
    val id: String,
    val username: String,
    val displayName: String? = null,
    val role: String = "member",
)

@Serializable
data class LoginRequestDto(
    val username: String,
    val password: String,
    val deviceId: String? = null,
    val locale: String? = null,
)

@Serializable
data class LoginResponseDto(
    val authRequired: Boolean = true,
    val authenticated: Boolean = true,
    val demoMode: Boolean = false,
    val sessionToken: String? = null,
    val user: AuthUserDto? = null,
    val mfaRebindRequired: Boolean = false,
)

@Serializable
data class LoginMfaRequestDto(
    val challengeToken: String,
    val code: String? = null,
    val recoveryCode: String? = null,
    val deviceId: String? = null,
    val locale: String? = null,
)

/** 401 mfa_required 时 error.details 的结构（API.md §1.1）。 */
@Serializable
data class MfaChallengeDetailsDto(
    val challengeToken: String,
    val expiresAt: String? = null,
    val methods: List<String> = emptyList(),
)

/**
 * 会话条目。附录 B #4 原为"未核实"，2026-11-28 实测确认字段如下：
 * id / label / userAgent / ipAddress / ipCountry / ipRegion /
 * isCurrent / createdAt / lastSeenAt / expiresAt
 */
@Serializable
data class AuthSessionItemDto(
    val id: String,
    val label: String? = null,
    val userAgent: String? = null,
    val ipAddress: String? = null,
    val ipCountry: String? = null,
    val ipRegion: String? = null,
    val isCurrent: Boolean = false,
    val createdAt: String? = null,
    val lastSeenAt: String? = null,
    val expiresAt: String? = null,
)

@Serializable
data class AuthSessionsResponseDto(
    val sessions: List<AuthSessionItemDto> = emptyList(),
)

/** TOTP 状态。附录 B #5 部分字段实测确认（enabled/enabledAt/recoveryCodesRemaining/available/unavailableReason/rebindRequired）。 */
@Serializable
data class TotpStatusDto(
    val enabled: Boolean = false,
    val enabledAt: String? = null,
    val recoveryCodesRemaining: Int = 0,
    val available: Boolean = false,
    val unavailableReason: String? = null,
    val rebindRequired: Boolean = false,
)

@Serializable
data class OkResponse(val ok: Boolean = true)

@Serializable
data class ChangePasswordRequestDto(
    val currentPassword: String,
    val newPassword: String,
    val confirmPassword: String,
)

/** 统一包装：服务端成功响应都是 { "<key>": ... } 形式，不统一成 {data:...}。 */
@Serializable
data class MemoEnvelope<T>(val memo: T)

@Serializable
data class NotebookEnvelope<T>(val notebook: T)

@Serializable
data class SessionsEnvelope(val sessions: List<AuthSessionItemDto> = emptyList())

@Serializable
data class ApiErrorResponseDto(
    val error: ApiErrorBodyDto,
)

@Serializable
data class ApiErrorBodyDto(
    val code: String,
    val message: String = "",
    val details: kotlinx.serialization.json.JsonElement? = null,
)

@Serializable
data class AuthLoginEnvelope(
    val authRequired: Boolean = true,
    val authenticated: Boolean = true,
    val demoMode: Boolean = false,
    @SerialName("sessionToken") val sessionToken: String? = null,
    val user: AuthUserDto? = null,
)
