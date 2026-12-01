package dev.edgeever.mobile.core.network

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import dev.edgeever.mobile.core.network.dto.BatchMoveRequestDto
import dev.edgeever.mobile.core.network.dto.BatchResultDto
import dev.edgeever.mobile.core.network.dto.EditSessionEnvelopeDto
import dev.edgeever.mobile.core.network.dto.MemoCreateRequestDto
import dev.edgeever.mobile.core.network.dto.MemoDetailEnvelopeDto
import dev.edgeever.mobile.core.network.dto.MemoListResponseDto
import dev.edgeever.mobile.core.network.dto.MemoUpdateRequestDto
import dev.edgeever.mobile.core.network.dto.NotebookEnvelopeDto
import dev.edgeever.mobile.core.network.dto.NotebookListResponseDto
import dev.edgeever.mobile.core.network.dto.NotebookUpdateRequestDto
import dev.edgeever.mobile.core.network.dto.OkResponse
import dev.edgeever.mobile.core.network.dto.TagListResponseDto

/**
 * 笔记 / 笔记本 / 标签接口声明（API.md §2、§3、§4）。
 *
 * 只声明已确认接口；新增前先在 API_MAPPING.md 登记（PROJECT_CONTEXT 规则 9）。
 */
interface EdgeEverMemoApi {

    /** 列表 / 搜索（API.md §2.1）。cursor 是不透明游标，只透传不解析。 */
    @GET("api/v1/memos")
    suspend fun listMemos(
        @Header("Authorization") authorization: String,
        @Query("notebookId") notebookId: String? = null,
        @Query("includeDescendants") includeDescendants: Int? = null,
        @Query("q") query: String? = null,
        @Query("tag") tag: String? = null,
        @Query("trash") trash: Int? = null,
        @Query("sort") sort: String? = null,
        @Query("filter") filter: String? = null,
        @Query("limit") limit: Int? = null,
        @Query("cursor") cursor: String? = null,
        @Query("includeTotal") includeTotal: Int? = null,
    ): Response<MemoListResponseDto>

    /** 新建（API.md §2.2）。 */
    @POST("api/v1/memos")
    suspend fun createMemo(
        @Header("Authorization") authorization: String,
        @Body body: MemoCreateRequestDto,
    ): Response<MemoDetailEnvelopeDto>

    /** 读一篇（API.md §2.3）。 */
    @GET("api/v1/memos/{id}")
    suspend fun getMemo(
        @Header("Authorization") authorization: String,
        @Path("id") id: String,
        @Query("includeDeleted") includeDeleted: Int? = null,
    ): Response<MemoDetailEnvelopeDto>

    /** 开编辑会话（API.md §2.4 第 1 步）。 */
    @POST("api/v1/memos/{id}/edit-sessions")
    suspend fun createEditSession(
        @Header("Authorization") authorization: String,
        @Path("id") id: String,
    ): Response<EditSessionEnvelopeDto>

    /** 更新（API.md §2.4 第 2 步）。 */
    @PATCH("api/v1/memos/{id}")
    suspend fun updateMemo(
        @Header("Authorization") authorization: String,
        @Path("id") id: String,
        @Body body: MemoUpdateRequestDto,
    ): Response<MemoDetailEnvelopeDto>

    /** 删除 / 彻底删除（API.md §2.6）。注意：permanent=1 要求先进回收站，已实测。 */
    @DELETE("api/v1/memos/{id}")
    suspend fun deleteMemo(
        @Header("Authorization") authorization: String,
        @Path("id") id: String,
        @Query("permanent") permanent: Int? = null,
    ): Response<OkResponse>

    /** 从回收站恢复（API.md §2.6）。 */
    @POST("api/v1/memos/{id}/restore")
    suspend fun restoreMemo(
        @Header("Authorization") authorization: String,
        @Path("id") id: String,
    ): Response<MemoDetailEnvelopeDto>

    /** 批量移动（API.md §2.6）。 */
    @POST("api/v1/memos/batch/move")
    suspend fun batchMove(
        @Header("Authorization") authorization: String,
        @Body body: BatchMoveRequestDto,
    ): Response<BatchResultDto>

    /** 笔记本列表（API.md §3）。 */
    @GET("api/v1/notebooks")
    suspend fun listNotebooks(
        @Header("Authorization") authorization: String,
    ): Response<NotebookListResponseDto>

    /** 新建笔记本（API.md §3）。 */
    @POST("api/v1/notebooks")
    suspend fun createNotebook(
        @Header("Authorization") authorization: String,
        @Body body: Map<String, String?>,
    ): Response<NotebookEnvelopeDto>

    /** Official notebook-routes.ts / shared/schemas.ts, commit f89a05c7. */
    @PATCH("api/v1/notebooks/{id}")
    suspend fun updateNotebook(
        @Header("Authorization") authorization: String,
        @Path("id") id: String,
        @Body body: NotebookUpdateRequestDto,
    ): Response<NotebookEnvelopeDto>

    /** Deletes an empty notebook; upstream rejects notebooks containing memos/children. */
    @DELETE("api/v1/notebooks/{id}")
    suspend fun deleteNotebook(
        @Header("Authorization") authorization: String,
        @Path("id") id: String,
    ): Response<OkResponse>

    /** 标签列表（API.md §4）。 */
    @GET("api/v1/tags")
    suspend fun listTags(
        @Header("Authorization") authorization: String,
    ): Response<TagListResponseDto>
}
