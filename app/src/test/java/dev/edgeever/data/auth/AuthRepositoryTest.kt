package dev.edgeever.mobile.data.auth

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import dev.edgeever.mobile.core.network.ApiErrorKind
import dev.edgeever.mobile.core.security.CredentialStore
import dev.edgeever.mobile.core.security.StoredCredential

/**
 * AuthRepository 的 MockWebServer 测试。
 *
 * 覆盖 ROADMAP M1 验收项「能正确区分免登录、未登录、已登录、MFA 四种状态」，
 * 以及 API.md 已确认的错误语义（401 mfa_required、428 等）。
 *
 * 说明：这里用 FakeCredentialStore 代替真机 Keystore，因为 JVM 单测没有 Android Keystore；
 * 真机 Keystore 路径由 androidTest 的 DatabaseAndSecurityTest 覆盖。
 */
class AuthRepositoryTest {

    private lateinit var server: MockWebServer
    private lateinit var repo: AuthRepository
    private lateinit var store: FakeCredentialStore
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = false }

    private val baseUrl get() = server.url("/").toString().trimEnd('/')

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        store = FakeCredentialStore()
        repo = AuthRepository(OkHttpClient(), json, store)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun enqueue(code: Int, body: String) {
        server.enqueue(
            MockResponse()
                .setResponseCode(code)
                .setHeader("Content-Type", "application/json")
                .setBody(body)
        )
    }

    // ---------- 四种状态 ----------

    @Test
    fun `免登录实例_authRequired为false`() = runTest {
        enqueue(200, """{"authRequired":false,"authenticated":false,"demoMode":false,"user":null}""")
        val state = repo.checkSession(baseUrl)
        assertEquals(SessionState.OpenInstance, state)
    }

    @Test
    fun `未登录_无本地凭据`() = runTest {
        enqueue(200, """{"authRequired":true,"authenticated":false,"demoMode":false,"user":null}""")
        val state = repo.checkSession(baseUrl)
        assertEquals(SessionState.NotAuthenticated, state)
    }

    @Test
    fun `已登录_本地凭据有效`() = runTest {
        store.save(
            StoredCredential(
                baseUrl = baseUrl, userId = "usr_demo", username = "demo-user",
                token = "sess_abc", savedAt = 1L,
            )
        )
        // 第一次：匿名探测
        enqueue(200, """{"authRequired":true,"authenticated":false,"demoMode":false,"user":null}""")
        // 第二次：带 token
        enqueue(
            200,
            """{"authRequired":true,"authenticated":true,"demoMode":false,
               "user":{"id":"usr_demo","username":"demo-user","displayName":"Tester","role":"admin"}}"""
        )
        val state = repo.checkSession(baseUrl)
        assertTrue(state is SessionState.Authenticated)
        val cred = (state as SessionState.Authenticated).credential
        assertEquals("demo-user", cred.username)
        assertEquals("admin", cred.role)
        assertEquals("Tester", cred.displayName)
    }

    @Test
    fun `凭据失效_返回Expired`() = runTest {
        store.save(
            StoredCredential(
                baseUrl = baseUrl, userId = "usr_demo", username = "demo-user",
                token = "expired", savedAt = 1L,
            )
        )
        enqueue(200, """{"authRequired":true,"authenticated":false,"demoMode":false,"user":null}""")
        enqueue(401, """{"error":{"code":"unauthorized","message":"Authentication required."}}""")
        val state = repo.checkSession(baseUrl)
        assertEquals(SessionState.Expired, state)
    }

    // ---------- 登录 ----------

    @Test
    fun `密码登录成功_保存凭据`() = runTest {
        enqueue(
            200,
            """{"authRequired":true,"authenticated":true,"demoMode":false,
               "sessionToken":"sess_new",
               "user":{"id":"usr_demo","username":"demo-user","displayName":"demo-user","role":"admin"}}"""
        )
        val outcome = repo.login(baseUrl, "demo-user", "pw", "android-test-device-0001")
        assertTrue(outcome is LoginOutcome.Success)
        val cred = (outcome as LoginOutcome.Success).credential
        assertEquals("sess_new", cred.token)
        assertEquals(StoredCredential.TOKEN_KIND_SESSION, cred.tokenKind)
        assertNotNull(store.saved)
    }

    @Test
    fun `登录失败_401不是MFA`() = runTest {
        enqueue(401, """{"error":{"code":"unauthorized","message":"Username or password is incorrect."}}""")
        val outcome = repo.login(baseUrl, "demo-user", "bad", "android-test-device-0001")
        assertTrue(outcome is LoginOutcome.Failure)
        assertEquals(ApiErrorKind.UNAUTHORIZED, (outcome as LoginOutcome.Failure).failure.kind)
        assertNull(store.saved)
    }

    @Test
    fun `TOTP开启_401返回mfa_required必须走MFA`() = runTest {
        enqueue(
            401,
            """{"error":{"code":"mfa_required","message":"This account uses two-factor authentication.",
               "details":{"challengeToken":"chal_123","expiresAt":"2026-11-28T00:00:00.000Z",
               "methods":["totp","recovery_code"]}}}"""
        )
        val outcome = repo.login(baseUrl, "demo-user", "pw", "android-test-device-0001")
        assertTrue("必须是 MfaRequired，不能当成密码错误", outcome is LoginOutcome.MfaRequired)
        val mfa = outcome as LoginOutcome.MfaRequired
        assertEquals("chal_123", mfa.challengeToken)
        assertTrue(mfa.methods.contains("totp"))
        assertNull("未完成 MFA 不应保存凭据", store.saved)
    }

    @Test
    fun `MFA验证成功`() = runTest {
        enqueue(
            200,
            """{"authRequired":true,"authenticated":true,"demoMode":false,
               "sessionToken":"sess_mfa",
               "user":{"id":"usr_demo","username":"demo-user","displayName":"demo-user","role":"admin"}}"""
        )
        val outcome = repo.loginMfa(baseUrl, "chal_123", code = "123456", deviceId = "android-test-device-0001")
        assertTrue(outcome is LoginOutcome.Success)
        assertEquals("sess_mfa", (outcome as LoginOutcome.Success).credential.token)
    }

    @Test
    fun `MFA验证码错误`() = runTest {
        enqueue(401, """{"error":{"code":"invalid_totp_code","message":"Invalid code"}}""")
        val outcome = repo.loginMfa(baseUrl, "chal_123", code = "000000", deviceId = "android-test-device-0001")
        assertTrue(outcome is LoginOutcome.Failure)
        assertEquals(ApiErrorKind.UNAUTHORIZED, (outcome as LoginOutcome.Failure).failure.kind)
    }

    @Test
    fun `恢复码登录后标记需要重绑`() = runTest {
        enqueue(
            200,
            """{"authRequired":true,"authenticated":true,"demoMode":false,
               "sessionToken":"sess_rc","mfaRebindRequired":true,
               "user":{"id":"usr_demo","username":"demo-user","role":"admin"}}"""
        )
        val outcome = repo.loginMfa(
            baseUrl, "chal_123", recoveryCode = "ABCD-EFGH", deviceId = "android-test-device-0001"
        )
        assertTrue(outcome is LoginOutcome.Success)
        assertTrue((outcome as LoginOutcome.Success).credential.mfaRebindRequired)
    }

    // ---------- 健康检查 ----------

    @Test
    fun `健康检查解析`() = runTest {
        enqueue(
            200,
            """{"ok":true,"name":"edgeever","authMode":"required","build":"1a2b3c4d",
               "runtime":"cloudflare-workers","tableSchemaVersion":2}"""
        )
        val h = repo.health(baseUrl).getOrThrow()
        assertEquals("required", h.authMode)
        assertEquals("edgeever", h.name)
    }

    @Test
    fun `健康检查503按失败处理`() = runTest {
        enqueue(503, """{"error":{"code":"object_storage_not_ready","message":"not ready"}}""")
        val r = repo.health(baseUrl)
        assertTrue(r.isFailure)
    }

    /** 不依赖 Android Keystore 的内存实现，只为验证仓库逻辑。 */
    private class FakeCredentialStore : CredentialStore {
        var saved: StoredCredential? = null
        private val mem = mutableMapOf<String, StoredCredential>()

        override fun accountKeyOf(baseUrl: String, userId: String): String = "$baseUrl|$userId"

        override suspend fun save(credential: StoredCredential) {
            saved = credential
            mem["${credential.baseUrl}|${credential.userId}"] = credential
        }

        override suspend fun load(baseUrl: String, userId: String): StoredCredential? =
            mem["$baseUrl|$userId"]

        override suspend fun loadForBaseUrl(baseUrl: String): StoredCredential? =
            mem.values.filter { it.baseUrl == baseUrl }.maxByOrNull { it.savedAt }

        override suspend fun delete(baseUrl: String, userId: String) {
            mem.remove("$baseUrl|$userId")
            if (saved?.baseUrl == baseUrl && saved?.userId == userId) saved = null
        }

        override suspend fun deleteAll() {
            mem.clear()
            saved = null
        }
    }
}
