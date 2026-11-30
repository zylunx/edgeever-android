package dev.edgeever.mobile.core.network

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import dev.edgeever.mobile.core.network.dto.AuthSessionsResponseDto
import dev.edgeever.mobile.core.network.dto.AuthSessionResponse
import dev.edgeever.mobile.core.network.dto.ChangePasswordRequestDto
import dev.edgeever.mobile.core.network.dto.HealthResponse
import dev.edgeever.mobile.core.network.dto.LoginMfaRequestDto
import dev.edgeever.mobile.core.network.dto.LoginRequestDto
import dev.edgeever.mobile.core.network.dto.LoginResponseDto
import dev.edgeever.mobile.core.network.dto.OkResponse
import dev.edgeever.mobile.core.network.dto.TotpStatusDto

/**
 * 认证接口声明（API.md §1，全部 CONFIRMED）。
 *
 * 规则：这里只声明 API.md 已确认的接口。新增接口前先在 API_MAPPING.md 登记
 * （PROJECT_CONTEXT 规则 9）。
 *
 * 返回值统一用 Response<T>，便于在 Repository 层读取错误信封并区分 401/428/409。
 */
interface EdgeEverAuthApi {

    /** 健康检查（API.md §16.6）。未配认证或对象存储未就绪时返回 503。 */
    @GET("api/health")
    suspend fun health(): Response<HealthResponse>

    /** 查登录状态（API.md §1.3）。未登录也返回 200，只是 authenticated=false。 */
    @GET("api/v1/auth/session")
    suspend fun session(
        @Header("Authorization") authorization: String? = null,
    ): Response<AuthSessionResponse>

    /** 密码登录（API.md §1.1）。TOTP 开启时返回 401 mfa_required，不是普通密码错误。 */
    @POST("api/v1/auth/login")
    suspend fun login(
        @Body body: LoginRequestDto,
    ): Response<LoginResponseDto>

    /** 二次验证完成登录（API.md §1.2）。 */
    @POST("api/v1/auth/login/mfa")
    suspend fun loginMfa(
        @Body body: LoginMfaRequestDto,
    ): Response<LoginResponseDto>

    /** 退出登录（API.md §1.4）。 */
    @POST("api/v1/auth/logout")
    suspend fun logout(
        @Header("Authorization") authorization: String,
    ): Response<OkResponse>

    /** 改密码（API.md §1.5）。需交互式 session，API Token 不能调。 */
    @POST("api/v1/auth/change-password")
    suspend fun changePassword(
        @Header("Authorization") authorization: String,
        @Body body: ChangePasswordRequestDto,
    ): Response<OkResponse>

    /** 会话列表（API.md §1.6）。 */
    @GET("api/v1/auth/sessions")
    suspend fun sessions(
        @Header("Authorization") authorization: String,
    ): Response<AuthSessionsResponseDto>

    /** 撤销指定会话（API.md §1.6）。不能撤销当前会话。 */
    @POST("api/v1/auth/sessions/{sessionId}")
    suspend fun revokeSession(
        @Header("Authorization") authorization: String,
        @Path("sessionId") sessionId: String,
    ): Response<OkResponse>

    /** TOTP 状态（API.md §1.7）。 */
    @GET("api/v1/auth/totp")
    suspend fun totpStatus(
        @Header("Authorization") authorization: String,
    ): Response<TotpStatusDto>
}
