package dev.edgeever.mobile.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiErrorMapperTest {

    @Test
    fun `428 映射为需要 edit session`() {
        val failure = ApiErrorMapper.from(428, "edit_session_required", "需要编辑会话", null)
        assertEquals(ApiErrorKind.EDIT_SESSION_REQUIRED, failure.kind)
        assertFalse(ApiErrorMapper.isRetryable(failure))
    }

    @Test
    fun `409 区分三种冲突`() {
        assertEquals(
            ApiErrorKind.REVISION_CONFLICT,
            ApiErrorMapper.from(409, "revision_conflict", "", null).kind,
        )
        assertEquals(
            ApiErrorKind.CONTENT_CONFLICT,
            ApiErrorMapper.from(409, "content_conflict", "", null).kind,
        )
        assertEquals(
            ApiErrorKind.EDIT_SESSION_CONFLICT,
            ApiErrorMapper.from(409, "edit_session_conflict", "", null).kind,
        )
    }

    @Test
    fun `401 mfa_required 不能当成普通密码错误`() {
        val failure = ApiErrorMapper.from(401, "mfa_required", "TOTP", mapOf("challengeToken" to "x"))
        assertEquals(ApiErrorKind.MFA_REQUIRED, failure.kind)
        assertEquals("x", failure.details?.get("challengeToken"))
    }

    @Test
    fun `受限 Token 调同步得到 notebook_access_denied`() {
        val failure = ApiErrorMapper.from(403, "notebook_access_denied", "", null)
        assertEquals(ApiErrorKind.NOTEBOOK_ACCESS_DENIED, failure.kind)
    }

    @Test
    fun `只有限流与 5xx 可重试`() {
        assertTrue(ApiErrorMapper.isRetryable(ApiErrorMapper.from(429, null, "", null)))
        assertTrue(ApiErrorMapper.isRetryable(ApiErrorMapper.from(503, null, "", null)))
        assertFalse(ApiErrorMapper.isRetryable(ApiErrorMapper.from(401, null, "", null)))
        assertFalse(ApiErrorMapper.isRetryable(ApiErrorMapper.from(403, null, "", null)))
        assertFalse(ApiErrorMapper.isRetryable(ApiErrorMapper.from(404, null, "", null)))
    }

    @Test
    fun `未知状态码不臆造语义`() {
        assertEquals(ApiErrorKind.UNKNOWN, ApiErrorMapper.from(418, null, "", null).kind)
    }
}
