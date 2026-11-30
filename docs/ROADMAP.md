# 路线图与里程碑

> 本项目是非官方第三方 Android 客户端，与 EdgeEver 上游无隶属关系。

最后更新：2026-11-28

## 里程碑总览

| 阶段 | 内容 | 状态 | 验收文档 |
| --- | --- | --- | --- |
| M0 | 工程基建（构建链、Room、Hilt、Keystore、lint） | ✅ 完成 | docs/M0_ACCEPTANCE.md |
| M1 | 实例连接与认证（四态判定、MFA、凭据加密） | ✅ 完成 | docs/M1_ACCEPTANCE.md |
| M2 | 在线笔记闭环（列表、详情、编辑、乐观锁、冲突） | ✅ 完成 | docs/M2_ACCEPTANCE.md |
| M3 | UI 骨架 + 离线阅读 + 草稿 + Milkdown 编辑器 | 🚧 进行中 | docs/M3_ACCEPTANCE.md |
| M4 | 增量同步与离线写入 | ⬜ 待做 | — |
| M5 | 资源、历史与模板 | ⬜ 待做 | — |
| M6 | 分享、备份、Token 管理 | ⬜ 待做 | — |
| M7 | AI 与高级能力 | ⬜ 待做 | — |

## UI 策略（用户 2026-11-28 提问后的决定）

分两批，避免"功能做完再返工结构"：

**第一批（M3，结构性改动，现在做）**
- 底部导航骨架（NavigationBar + 页面路由），替代当前的硬编码状态机
- 列表项改用 MIUix `BasicComponent` 标准行样式，替代自制 Card
- 统一设计 token（间距、字号、颜色）收口到 designsystem

**第二批（M5 之后，纯视觉打磨）**
- 图标精修、动效、空状态插图
- 深色模式细节、无障碍语义
- 大屏 / 折叠屏自适应布局

判断依据：第一批会重构页面结构，越晚改成本越高；第二批只改局部视觉，可以等功能稳定。

## M3 任务拆解

| # | 任务 | 状态 |
| --- | --- | --- |
| 3.1 | 底部导航骨架（笔记 / 搜索 / 设置） | ✅ 完成 |
| 3.2 | 列表项改 MIUix BasicComponent | ✅ 完成 |
| 3.3 | DraftEntity 草稿持久化 + 自动保存防抖 | ✅ 完成 |
| 3.4 | bootstrap 全量同步（分页 + 游标 + syncIdentity） | ✅ 完成 |
| 3.5 | 断网可读验证（代码已就绪，待登录后真机验证） | 🚧 部分 |
| 3.6 | Milkdown WebView 编辑器 | ✅ 完成（真机 WebView 验证通过） |

## M4 任务拆解（预告）

| # | 任务 |
| --- | --- |
| 4.1 | changes 增量同步 |
| 4.2 | PendingOperation 队列状态机 |
| 4.3 | WorkManager 后台同步 + 指数退避 |
| 4.4 | syncIdentity 重置处理 |
| 4.5 | 冲突中心 UI |

## 关键约束（来自项目文档）

- 正文更新必须走 edit session + 三元组乐观锁（已实测 428/409）
- 只写 contentMarkdown，绝不双写（实测双写会不一致）
- 同步游标与数据同事务提交
- 冲突不静默覆盖
- 凭据只经 Keystore 加密，不进日志 / Room / WebView

## 已验证的环境事实

见 `/workspace/BUILD_ENV.md`。要点：Gradle 9.3.1 + AGP 9.1.0 + Kotlin 2.4.20 +
MIUix 0.9.4 + compileSdk 37；aapt2 需 qemu 包装；Hilt 需手动提升 kotlin-metadata-jvm。

## 操作纪律（教训记录）

2026-11-28：验证编辑保存时误用用户真实笔记作测试对象，覆盖了正文（已用历史版本完整恢复）。
**此后所有写操作验证一律先自建临时笔记，用完删除，绝不碰用户真实数据。**
