package dev.edgeever.mobile.data.auth

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import okhttp3.MediaType.Companion.toMediaType
import dev.edgeever.mobile.core.network.ApiErrorMapper
import dev.edgeever.mobile.core.network.ApiException
import dev.edgeever.mobile.core.network.ApiFailure
import dev.edgeever.mobile.core.network.BaseUrlNormalizer
import dev.edgeever.mobile.core.network.EdgeEverAuthApi
import dev.edgeever.mobile.core.network.dto.ApiErrorResponseDto
import dev.edgeever.mobile.core.network.dto.AuthUserDto
import dev.edgeever.mobile.core.network.dto.HealthResponse
import dev.edgeever.mobile.core.network.dto.LoginMfaRequestDto
import dev.edgeever.mobile.core.network.dto.LoginRequestDto
import dev.edgeever.mobile.core.security.CredentialStore
import dev.edgeever.mobile.core.security.StoredCredential
import retrofit2.Response
import javax.inject.Inject
import javax.inject.Singleton

/** 登录结果，区分四种状态（ROADMAP M1 验收项）。 */
sealed interface LoginOutcome {
    data class Success(val credential: StoredCredential) : LoginOutcome
    data class MfaRequired(
        val challengeToken: String,
        val methods: List<String>,
        val expiresAt: String?,
    ) : LoginOutcome
    data class Failure(val failure: ApiFailure) : LoginOutcome
}

/** 会话状态（启动时判定）。 */
sealed interface SessionState {
    /** authRequired=false，实例无需认证 */
    data object OpenInstance : SessionState
    /** 未登录 */
    data object NotAuthenticated : SessionState
    /** 已登录 */
    data class Authenticated(val credential: StoredCredential) : SessionState
    /** 有本地凭据但服务端已失效 */
    data object Expired : SessionState
    /** 需要重新绑定 TOTP */
    data class MfaRebindRequired(val credential: StoredCredential) : SessionState
    /**
     * 有本地凭据但当前连不上实例（断网、超时、服务端 5xx）。
     *
     * 离线可读是硬要求：这种情况必须继续用本机镜像，而不是把用户踢回登录页。
     * 只有服务端明确 401 才算 [Expired]。
     */
    data class Offline(val credential: StoredCredential, val reason: String) : SessionState
}

/**
 * 认证仓库（ARCHITECTURE.md §5 AuthManager）。
 *
 * 规则遵守：
 *  - 不在 ViewModel 里直接发请求（规则 3）；
 *  - 凭据只经 CredentialStore 加密落盘（规则 8）；
 *  - 不臆造接口字段（规则 2），DTO 均对应 API.md 已确认结构。
 */
@Singleton
class AuthRepository @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val json: Json,
    private val credentialStore: CredentialStore,
) {

    private val apiCache = mutableMapOf<String, EdgeEverAuthApi>()

    private fun apiFor(baseUrl: String): EdgeEverAuthApi = apiCache.getOrPut(baseUrl) {
        Retrofit.Builder()
            .baseUrl("${baseUrl.trimEnd('/')}/")
            .client(okHttpClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(EdgeEverAuthApi::class.java)
    }

    private fun bearer(token: String) = "Bearer $token"

    /** 健康检查。503 表示未配认证或存储未就绪，按失败处理。 */
    suspend fun health(baseUrl: String): Result<HealthResponse> = runCatching {
        val resp = apiFor(baseUrl).health()
        if (resp.isSuccessful) resp.body() ?: error("empty body")
        else throw parseError(resp)
    }

    /** 冷启动时用于恢复实例地址与用户名；只读本机加密凭据，不发起网络请求。 */
    suspend fun rememberedCredential(): StoredCredential? = credentialStore.loadMostRecent()

    /** 查会话状态；不信任本地 token 存在与否，必须问服务端（ARCHITECTURE §4.2）。 */
    suspend fun checkSession(baseUrl: String): SessionState {
        val stored = credentialStore.loadForBaseUrl(baseUrl)

        val anonymous = runCatching { apiFor(baseUrl).session(null) }.getOrNull()
        if (anonymous != null && anonymous.isSuccessful) {
            val body = anonymous.body()
            if (body != null && !body.authRequired) return SessionState.OpenInstance
        }

        if (stored == null) return SessionState.NotAuthenticated

        val authorized = runCatching { apiFor(baseUrl).session(bearer(stored.token)) }.getOrNull()
            ?: return SessionState.Offline(stored, "无法连接实例，正在使用本机缓存")

        if (!authorized.isSuccessful) {
            val failure = parseError(authorized).failure
            return when {
                failure.kind == dev.edgeever.mobile.core.network.ApiErrorKind.UNAUTHORIZED -> SessionState.Expired
                // 5xx / 429 等是服务端暂时不可用，不是登录失效，继续离线可用。
                failure.httpStatus == 0 || failure.httpStatus >= 500 || failure.httpStatus == 429 ->
                    SessionState.Offline(stored, "实例暂时不可用（HTTP ${failure.httpStatus}），正在使用本机缓存")
                else -> SessionState.NotAuthenticated
            }
        }

        val body = authorized.body() ?: return SessionState.Offline(stored, "实例返回空响应，正在使用本机缓存")
        if (!body.authenticated) return SessionState.Expired

        val refreshed = stored.copy(
            displayName = body.user?.displayName ?: stored.displayName,
            role = body.user?.role ?: stored.role,
            mfaRebindRequired = body.mfaRebindRequired,
        )
        return if (body.mfaRebindRequired) SessionState.MfaRebindRequired(refreshed)
        else SessionState.Authenticated(refreshed)
    }

    /** 密码登录（API.md §1.1）。 */
    suspend fun login(
        baseUrl: String,
        username: String,
        password: String,
        deviceId: String,
        locale: String = "zh-CN",
    ): LoginOutcome {
        val resp = runCatching {
            apiFor(baseUrl).login(LoginRequestDto(username, password, deviceId, locale))
        }.getOrElse { e ->
            return LoginOutcome.Failure(
                ApiFailure(
                    kind = dev.edgeever.mobile.core.network.ApiErrorKind.UNKNOWN,
                    httpStatus = 0,
                    code = "network_error",
                    message = e.message ?: "网络错误",
                )
            )
        }

        if (resp.isSuccessful) {
            val body = resp.body() ?: return LoginOutcome.Failure(unknownFailure())
            val token = body.sessionToken ?: return LoginOutcome.Failure(unknownFailure())
            val user = body.user ?: return LoginOutcome.Failure(unknownFailure())
            val credential = buildCredential(baseUrl, user, token, body.mfaRebindRequired)
            credentialStore.save(credential)
            return LoginOutcome.Success(credential)
        }

        val failure = parseError(resp).failure
        if (failure.kind == dev.edgeever.mobile.core.network.ApiErrorKind.MFA_REQUIRED) {
            val details = failure.details ?: emptyMap()
            val challenge = details["challengeToken"]
            if (challenge.isNullOrEmpty()) return LoginOutcome.Failure(failure)
            return LoginOutcome.MfaRequired(
                challengeToken = challenge,
                methods = details["methods"]?.split(',')?.map { it.trim() } ?: listOf("totp"),
                expiresAt = details["expiresAt"],
            )
        }
        return LoginOutcome.Failure(failure)
    }

    /** 二次验证完成登录（API.md §1.2）。 */
    suspend fun loginMfa(
        baseUrl: String,
        challengeToken: String,
        code: String? = null,
        recoveryCode: String? = null,
        deviceId: String,
        locale: String = "zh-CN",
    ): LoginOutcome {
        val resp = runCatching {
            apiFor(baseUrl).loginMfa(
                LoginMfaRequestDto(challengeToken, code, recoveryCode, deviceId, locale)
            )
        }.getOrElse { e ->
            return LoginOutcome.Failure(
                ApiFailure(
                    kind = dev.edgeever.mobile.core.network.ApiErrorKind.UNKNOWN,
                    httpStatus = 0,
                    code = "network_error",
                    message = e.message ?: "网络错误",
                )
            )
        }

        if (resp.isSuccessful) {
            val body = resp.body() ?: return LoginOutcome.Failure(unknownFailure())
            val token = body.sessionToken ?: return LoginOutcome.Failure(unknownFailure())
            val user = body.user ?: return LoginOutcome.Failure(unknownFailure())
            val credential = buildCredential(baseUrl, user, token, body.mfaRebindRequired)
            credentialStore.save(credential)
            return LoginOutcome.Success(credential)
        }
        return LoginOutcome.Failure(parseError(resp).failure)
    }

    /** 退出登录（API.md §1.4）：先撤销服务端 session，再清本地凭据。 */
    suspend fun logout(baseUrl: String, userId: String, keepLocalData: Boolean = true): Result<Unit> =
        runCatching {
            val stored = credentialStore.load(baseUrl, userId)
            if (stored != null) {
                runCatching { apiFor(baseUrl).logout(bearer(stored.token)) }
            }
            if (keepLocalData) credentialStore.delete(baseUrl, userId)
            else credentialStore.delete(baseUrl, userId)
            Unit
        }

    suspend fun sessions(baseUrl: String, token: String) = runCatching {
        val resp = apiFor(baseUrl).sessions(bearer(token))
        if (resp.isSuccessful) resp.body()?.sessions ?: emptyList()
        else throw parseError(resp)
    }

    suspend fun totpStatus(baseUrl: String, token: String) = runCatching {
        val resp = apiFor(baseUrl).totpStatus(bearer(token))
        if (resp.isSuccessful) resp.body() ?: error("empty body")
        else throw parseError(resp)
    }

    private fun buildCredential(
        baseUrl: String,
        user: AuthUserDto,
        token: String,
        mfaRebind: Boolean,
    ) = StoredCredential(
        baseUrl = baseUrl,
        userId = user.id,
        username = user.username,
        displayName = user.displayName,
        role = user.role,
        token = token,
        tokenKind = StoredCredential.TOKEN_KIND_SESSION,
        mfaRebindRequired = mfaRebind,
        savedAt = System.currentTimeMillis(),
    )

    private fun unknownFailure() = ApiFailure(
        kind = dev.edgeever.mobile.core.network.ApiErrorKind.UNKNOWN,
        httpStatus = 0,
        code = "empty_body",
        message = "服务端返回空响应体",
    )

    /** 解析统一错误信封；解析失败时按状态码归类，不臆造 code。 */
    private fun parseError(resp: Response<*>): ApiException {
        val raw = runCatching { resp.errorBody()?.string() }.getOrNull()
        var code: String? = null
        var message: String? = null
        var details: Map<String, String>? = null

        if (!raw.isNullOrBlank()) {
            runCatching {
                val dto = json.decodeFromString(ApiErrorResponseDto.serializer(), raw)
                code = dto.error.code
                message = dto.error.message
                // details 里既可能有字符串，也可能有数组（如 mfa_required 的 methods），
                // 统一展开：字符串取内容，数组按逗号拼接，对象保留原文。
                details = dto.error.details?.jsonObject?.mapValues { (_, v) ->
                    when (v) {
                        is JsonPrimitive -> v.content
                        is JsonArray -> v.mapNotNull { (it as? JsonPrimitive)?.content }.joinToString(",")
                        else -> v.toString()
                    }
                }
            }
        }

        return ApiException(ApiErrorMapper.from(resp.code(), code, message, details))
    }
}
