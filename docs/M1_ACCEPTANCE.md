# M1 验收报告 — 实例连接与认证

> 本项目是非官方第三方 Android 客户端，与 EdgeEver 上游无隶属关系。

日期：2026-11-28
对照：`ROADMAP.md` §3 M1 验收标准

## 验收清单

| 验收项 | 状态 | 证据 |
| --- | --- | --- |
| 支持自定义实例 | ✅ | Base URL 可编辑，`BaseUrlNormalizer` 规范化 + 7 个单测；默认值 ``<your-instance>`` |
| 区分免登录状态 | ✅ | `authRequired=false` → `SessionState.OpenInstance`，单测覆盖 |
| 区分未登录状态 | ✅ | 无凭据 → `NotAuthenticated`，单测覆盖 |
| 区分已登录状态 | ✅ | 凭据有效 → `Authenticated(credential)`，真机实测 + 单测 |
| 区分 MFA 状态 | ✅ | 401 `mfa_required` → `MfaRequired(challengeToken, methods)`，单测覆盖；UI 有独立验证码/恢复码页 |
| 日志不包含密码和 token | ✅ | OkHttp 日志级别 BASIC（不打印 body/header）；`LogRedactor` 提供脱敏；凭据密文验证无明文 |
| 健康检查 | ✅ | `GET /api/health` 实测连通，UI 正确显示实例名、authMode 与 build 短哈希 |
| Session 检查 | ✅ | 启动时调 `/api/v1/auth/session`，不信任本地 token 存在性 |
| 密码登录 | ✅ | 真机实测成功，显示账号、昵称、角色、实例 |
| TOTP 二次验证 | ✅（代码+单测） | 无 MFA 账号可测；MFA 分支由 MockWebServer 单测覆盖，真实 TOTP 未测（会改动账号状态） |
| Keystore + AES-GCM 保存 token | ✅ | 密文 336 字节 Base64 落 `files/credentials/*.enc`，实测无明文 |
| 退出登录 | ✅ | 真机实测：本地凭据删除 + 服务端会话撤销（撤销后旧 token 立即失效） |
| 重启恢复登录态 | ✅ | `force-stop` 后重启直接显示已登录 |

## 真机端到端实测记录

1. 冷启动 → 健康检查通过 → 显示实例信息 → 进入登录页（未登录状态）
2. 输入账号密码 → 点击登录 → 显示「登录中…」→ 进入「已登录」
3. 已登录页显示：账号、昵称、角色、实例 URL
4. 检查落盘：`/data/user/0/dev.edgeever.mobile/files/credentials/c246a827.enc`，336 字节
5. 明文检索：密码、sessionToken、用户名 均未出现（grep 无命中）
6. `force-stop` + 重启 → 直接恢复已登录（Keystore 解密 + 服务端 session 校验都通过）
7. 点击退出登录 → 回到登录页；本地凭据目录清空；服务端该会话被撤销

## 测试统计

| 类型 | 数量 | 结果 |
| --- | --- | --- |
| JVM 单元测试 | 25 | 全部通过 |
| 真机插桩测试 | 9 | 全部通过（M0 遗留项） |

新增单元测试覆盖：四种会话状态判定、登录成功/失败、MFA 必需/成功/失败/恢复码重绑、
健康检查解析与 503、错误信封解析。

## 实现过程中修正的真实缺陷

**`error.details` 的 JSON 类型假设错误。**
初版 `parseError` 用 `jsonPrimitive.content` 读取所有 details 值，
但 `mfa_required` 的 `methods` 是数组 `["totp","recovery_code"]`，会抛异常，
导致 MFA 场景被误判为普通失败。
已改为按 `JsonElement` 类型分支：Primitive 取 content，JsonArray 用逗号拼接，其他保留原文。
由单元测试 `TOTP开启_401返回mfa_required必须走MFA` 捕获。

## 文档与实现的一致性

- 所有 DTO 字段均来自 API.md 已确认结构，无臆造。
- 实测发现的字段细节（如 `lastSeenAt` 而非 `lastActiveAt`）记录在 `docs/API_VERIFIED.md`。
- 附录 B 中 M1 相关的 #3（部分）、#4、#5（部分）、#13 已转 CONFIRMED。

## M1 遗留

1. **TOTP 全流程未实测**：setup/verify/confirm/recovery-codes/disable 会改动账号安全状态，
   未擅自操作。建议用独立测试实例验证。
2. **登录限流阈值未测**：避免触发锁定。
3. **多实例切换未测**：架构已支持（AccountKey = baseUrl + userId），但没有第二个实例可验证。
4. **UI 仅做功能验证**：尚未按 UI_DESIGN.md 的 MIUix 规范细化（M1 不要求）。
5. **无导航框架接入**：当前 MainActivity 直接渲染 AuthScreen，M2 引入 Navigation Compose。
