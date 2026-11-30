# API 实测记录（VERIFY → CONFIRMED）

> 本项目是非官方第三方 Android 客户端，与 EdgeEver 上游无隶属关系。

对 ``<your-instance>`` 的实测，用于把 API.md 附录 B 的"未核实"项转成已确认事实。
实测日期：2026-11-28。在自建实例上验证，实例版本 2.33.0，authMode=required。

> 规则：只记录实测观察到的行为。未测的保持 VERIFY，不推断。

## 已确认项

### 附录 B #4 — `GET /api/v1/auth/sessions` 字段结构

**CONFIRMED。** 响应 `{ "sessions": [...] }`，每项字段为：

```
id, label, userAgent, ipAddress, ipCountry, ipRegion,
isCurrent, createdAt, lastSeenAt, expiresAt
```

注意：API.md 原文写"含设备、IP、最后活跃时间"，实测确认字段名是 `lastSeenAt`（不是 `lastActiveAt`），
且 `label` 可为 null。`isCurrent` 用于标识当前会话。

### 附录 B #5 — TOTP 状态接口

**部分 CONFIRMED。** `GET /api/v1/auth/totp` 响应：

```json
{
  "enabled": false,
  "enabledAt": null,
  "recoveryCodesRemaining": 0,
  "available": true,
  "unavailableReason": null,
  "rebindRequired": false
}
```

setup / verify / confirm / recovery-codes / disable 的具体字段仍未测（需要真实绑定 TOTP，
会在用户账号上留下状态，未擅自操作）。

### 附录 B #3 — 登录限流

**部分确认。** 单次错误密码返回：

```json
HTTP 401
{"error":{"code":"unauthorized","message":"Username or password is incorrect."}}
```

即普通密码错误用的是 `code=unauthorized`，与"未认证访问"同码。
限流阈值未测（避免触发锁定影响正常使用）。

### 附录 B #13 — `GET /api/release`

**CONFIRMED。** 返回 `{ "version": "2.33.0", "changes": { "en-US": [...], ... } }`（版本号随实例而定）。

### 附录 B #16 — 纯 Markdown 笔记的 contentJson

**未测**（需要先有笔记数据，属 M2 范围）。

## 与 API.md 一致、实测无差异的部分

- `GET /api/health`：`ok, name, tableSchemaVersion, runtime, authMode, build, migration, storage, objectStorageProvider`
- `GET /api/v1/auth/session`：未登录返回 200 + `authenticated:false`；带 Bearer 返回用户信息
- `POST /api/v1/auth/login`：成功返回 `authRequired/authenticated/demoMode/sessionToken/user`
- `POST /api/v1/auth/logout`：撤销 session，旧 token 立即失效（实测：撤销后旧 token 立即返回 401）
- `GET /api/v1/notebooks`：字段与 API.md 附录 A 的 `Notebook` 类型一致

## 实现中因此发现并修正的问题

`mfa_required` 的 `error.details.methods` 是 JSON **数组**（`["totp","recovery_code"]`），
不是字符串。初版实现按 `jsonPrimitive` 读取会抛异常，导致 MFA 场景无法识别。
已改为按 JsonElement 类型分支处理（数组用逗号拼接）。该问题由单元测试发现。

## M2 补充实测（EDITOR.md §5 五项验证）

### #1 新建只提交 contentMarkdown
**CONFIRMED 可行。** `POST /api/v1/memos` 只带 contentMarkdown，返回 201，
服务端自动生成 contentJson（Tiptap doc 结构）与 contentText。

### #2 获取时两个字段是否都返回
**CONFIRMED 都返回。** `MemoDetail` 含 contentMarkdown、contentJson、contentText、contentHash。

### #3 同时传 Markdown 与 Json 时以哪个为准（关键）
**CONFIRMED：不做互转，各存各的。**
实测：传 `contentMarkdown="# 来自MARKDOWN..."` + `contentJson`(内容为"来自JSON")，
结果：
- `contentMarkdown` = 来自MARKDOWN 的内容
- `contentJson` = 来自JSON 的内容
- `contentText` = 来自JSON 的内容（跟随 JSON，不是 Markdown）

→ **双份会不一致**。客户端必须只写一个字段。本客户端一律只写 contentMarkdown。

### #4 只传 Markdown 更新时 JSON 是否重算
**CONFIRMED 会重算。** 只传 contentMarkdown 时，contentJson 与 contentText 都更新为新内容，
两者一致。这是唯一安全且自洽的写入方式。

### #5 纯 Markdown 笔记的 contentJson 是 null 还是空 doc
**CONFIRMED：都不是。** 是 `{"type":"doc","content":[{"type":"paragraph"}]}`。
API.md 附录 B #16 可关闭。

### 额外发现：只传 contentJson 新建
contentMarkdown 返回**空字符串**（不是 null），且不会从 JSON 反向生成 Markdown。
纯 JSON 笔记在 Markdown 编辑器里会显示为空。

## edit session 与冲突的实测补充

- 不带 edit session 改正文 → **428 `edit_session_required`**
  message: "A bound edit session is required to save note content."
- 只改标题（不传正文）→ **200，不需要 edit session**，revision 仍 +1
- 过期 revision → **409 `revision_conflict`**
  details: `{"expectedRevision":99,"currentRevision":3}`
- `DELETE /memos/:id?permanent=1` 必须先移入回收站，否则
  `404 not_found: Memo not found in trash`
- 历史版本恢复：`POST /memos/:id/revisions/:revisionId/restore` → 200，revision +1
