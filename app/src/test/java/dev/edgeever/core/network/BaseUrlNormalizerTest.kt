package dev.edgeever.mobile.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BaseUrlNormalizerTest {

    @Test
    fun `规范化去掉末尾斜杠`() {
        val result = BaseUrlNormalizer.normalize("https://notes.example.com/")
        assertTrue(result is BaseUrlNormalizer.Result.Ok)
        assertEquals("https://notes.example.com", (result as BaseUrlNormalizer.Result.Ok).normalized)
    }

    @Test
    fun `保留子路径且不产生双斜杠`() {
        val result = BaseUrlNormalizer.normalize("https://example.com/edgeever/") as BaseUrlNormalizer.Result.Ok
        assertEquals("https://example.com/edgeever", result.normalized)
        assertEquals(
            "https://example.com/edgeever/api/v1/auth/session",
            BaseUrlNormalizer.apiPath(result.normalized, "/api/v1/auth/session"),
        )
    }

    @Test
    fun `丢弃 query 与 fragment`() {
        val result = BaseUrlNormalizer.normalize("https://example.com/?a=1#x") as BaseUrlNormalizer.Result.Ok
        assertEquals("https://example.com", result.normalized)
    }

    @Test
    fun `正式环境拒绝明文 http`() {
        val result = BaseUrlNormalizer.normalize("http://example.com")
        assertTrue(result is BaseUrlNormalizer.Result.Invalid)
    }

    @Test
    fun `调试允许 http`() {
        val result = BaseUrlNormalizer.normalize("http://192.168.1.10:8787", requireHttps = false)
        assertTrue(result is BaseUrlNormalizer.Result.Ok)
        assertEquals("http://192.168.1.10:8787", (result as BaseUrlNormalizer.Result.Ok).normalized)
    }

    @Test
    fun `非法输入被拒绝`() {
        assertTrue(BaseUrlNormalizer.normalize("not a url") is BaseUrlNormalizer.Result.Invalid)
        assertTrue(BaseUrlNormalizer.normalize("") is BaseUrlNormalizer.Result.Invalid)
    }

    @Test
    fun `accountKey 区分实例与用户`() {
        val a = BaseUrlNormalizer.accountKey("https://a.com", "usr_1")
        val b = BaseUrlNormalizer.accountKey("https://b.com", "usr_1")
        val c = BaseUrlNormalizer.accountKey("https://a.com", "usr_2")
        assertEquals(false, a == b)
        assertEquals(false, a == c)
    }
}
