# M3 验收报告 — UI 骨架 + 草稿持久化

> 本项目是非官方第三方 Android 客户端，与 EdgeEver 上游无隶属关系。

日期：2026-11-28（进行中）
对照：`docs/ROADMAP.md` M3 任务拆解、`ROADMAP.md` §5 M3 验收标准

## 一、已完成项

### 3.1 底部导航骨架 ✅

- MIUix `NavigationBar` + `NavigationBarItem`，三个标签：笔记 / 搜索 / 设置
- 打开笔记详情时隐藏底部栏，详情页自带返回
- 图标用 `miuix-icons` 的 `MiuixIcons.Notes / Search / Settings`
- 页面切换真机验证通过（三个标签逐一点击，内容正确切换）

结构变化：M2 的硬编码状态机（AuthScreen → NotesScreen → MemoDetailScreen）改为
AuthScreen → MainShell（标签页 + 详情覆盖）。仍用状态而非 Navigation Compose，
理由：页面少且需显式下传会话；等 M5 出现深层路由再迁移。

### 3.2 列表项改 MIUix BasicComponent ✅

- 自制 Card 行 → `BasicComponent`（title / summary / endActions）
- 置顶、删除改为 `IconButton` + 图标（`MiuixIcons.Pin / Unpin / Delete`）
- 行间加 `HorizontalDivider`
- 真机截图确认：标题、摘要、标签、revision 在同一行内正确排列，不再换行挤压

### 3.3 草稿持久化 ✅

- 新增 `DraftEntity`（accountId + memoId 复合主键，含 baseRevision / baseContentHash）
- 数据库 v1 → v2，写 `MIGRATION_1_2`，**不 destructive 重建**
- 自动保存防抖 1000ms（EDITOR.md §6 要求 800–1500ms）
- 进入笔记时若存在草稿，自动恢复到编辑态
- 保存成功后清理草稿；`cancelEdit` 保留草稿；`discardDraft` 明确放弃

**真机验证的关键结论**：编辑内容只写本地 drafts 表，
服务端 revision 仍为 0、contentMarkdown 仍为空 —— 草稿没有误上传。

## 二、测试

| 类型 | 数量 | 结果 |
| --- | --- | --- |
| JVM 单元测试 | 25 | 全部通过 |
| 真机插桩测试 | 10 | 全部通过 |

新增插桩测试：`MigrationTest.migrate_1_to_2_新增drafts表且保留旧数据`
（验证迁移后旧笔记数据完整 + 新表可读写 + schema identity hash 匹配）。

## 三、修的问题

1. **`Divider` 不存在**：MIUix 实际函数名是 `HorizontalDivider`，编译报错后修正。
2. **测试类重复**：改包名时旧 `MigrationTest.kt` 留在 `dev/edgeever/` 目录，
   与新 `dev/edgeever/mobile/MigrationTest.kt` 冲突（Redeclaration），删除旧的。
   `DatabaseAndSecurityTest.kt` 同样残留旧目录，一并归位。
3. **数据库升级必须带 Migration**：v2 加了 drafts 表，如果只靠
   `fallbackToDestructiveMigration` 会清空用户数据，已改为显式 Migration。

## 四、尚未完成（M3 剩余）

| # | 任务 | 说明 |
| --- | --- | --- |
| 3.4 | bootstrap 全量同步 | 首次全量拉取 + 分页 afterId + snapshotCursor + syncIdentity |
| 3.5 | 断网可读验证 | 关网络后已同步笔记仍可读 |
| 3.6 | Milkdown WebView 编辑器 | 可选，视进度 |

当前状态：本地镜像靠"列表 + 详情"逐个拉取，没有全量 bootstrap，
所以未打开过的笔记断网不可读 —— 这是 3.4 要解决的。

## 五、手势小白条适配修正（2026-11-29）

用户反馈"底部还是不透明不好看，希望底部变透明、正文能从小白条过去"。
经像素级复测，找到真实原因并修复：

### 根因

`MainShell` 底部有一块**应用自绘**的遮挡带：

```kotlin
Box(
    Modifier.align(Alignment.BottomCenter)
        .fillMaxWidth()
        .height(safeBottom + 8.dp)   // 20.11 + 8 ≈ 28.1dp ≈ 94px
        .background(MiuixTheme.colorScheme.background),
)
```

它画在内容**之上**，实测正好覆盖 y=2678~2771 共 94px，把列表卡片与正文截断，
视觉上就是"一条不透明的底"。之前误以为是系统补的 scrim 或 HyperOS 不支持透明，
方向错了。

### 修复

| 文件 | 改动 |
| --- | --- |
| `MainShell.kt` | 删除底部遮挡带 Box；`FLOATING_BAR_INSET` 120→88dp 并在调用处叠加 `safeBottom`；清理无用 import |
| `MemoDetailScreen.kt` | `Scaffold(containerColor = colorScheme.background)`；bottomBar 的 Row 加 `navigationBarsPadding()` |
| `AuthScreen.kt` | `Scaffold(containerColor = colorScheme.background)` |

关键认知：**MIUix `Scaffold` 的 `containerColor` 默认是 `surface`（浅色下纯白），
会盖掉外层 Box 绘制的 `background`**。必须显式统一，否则详情页/登录页与列表页底色不一致。

### 实测验证（白天 + 黑夜，全部页面）

先确认 `dumpsys window | grep mCurrentFocus` 为 `dev.edgeever.mobile/...MainActivity`
（避免再次被 Eta 自身界面误导），再 `screencap` 取原始像素：

| 页面 | 模式 | 底部表现 |
| --- | --- | --- |
| 笔记列表 | 浅色 | y=2680~2700 为卡片色 231/232，y=2770~2771 为文字抗锯齿值 201~224（正文穿到最底行） |
| 笔记列表 | 深色 | y=2660~2700 为背景 45~47，y=2730~2771 出现 207~226 的文字亮值 |
| 笔记详情 | 浅色 | 按钮避让在 y≈2650 以上，按钮下方到屏幕底为纯 `background` |
| 笔记详情 | 深色 | 同上，正文区延伸到手势区 |
| 搜索页 | 深色 | 列表文字自然穿过手势区 |
| 设置页 | 浅色 | 底栏下方到屏幕底为页面背景色，无色带 |

`AntiMistakeTouchView`（`com.miui.home`，底部 33px，alpha 0.7）是 MIUI 桌面防误触蒙层，
跟随明暗显示黑白，应用无法改色，属系统行为。

## 六、测试（本轮）

| 类型 | 数量 | 结果 |
| --- | --- | --- |
| JVM 单元测试 | 25 | 全部通过 |
| 真机插桩测试 | 10 | 全部通过（`am instrument` 手动执行，见下） |
| lint | 0 error | 通过 |

**构建环境插曲**：本轮 `assembleDebug` 一度失败，原因是 `/workspace/atb/a2/aapt2`
（qemu 包装的目标二进制）被清掉，只剩 wrapper 脚本。重新从 `atb/aapt2.jar`
解出 `aapt2` 到 `atb/a2/` 后恢复。另外新增了 `local.properties`（`sdk.dir=/opt/android-sdk`）。

**插桩测试执行方式**：本机 Gradle 的 `connectedDebugAndroidTest` 报
`Could not create ADB Bridge`，改为手动安装两个 APK 后执行：

```sh
pm install -r -t app-debug.apk
pm install -r -t app-debug-androidTest.apk
am instrument -w -r dev.edgeever.mobile.test/androidx.test.runner.AndroidJUnitRunner
# → OK (10 tests)
```

## 六之二、3.4 bootstrap 全量同步 ✅

### 为什么必须做

列表接口 `GET /api/v1/memos` 只返回 MemoSummary，**不含 contentMarkdown**。
在 3.4 之前，只有"打开过详情页"的笔记才有正文，没点开过的笔记断网就是空白。

### 实现（`data/sync/BootstrapSyncer.kt`）

```
1. GET /api/v1/notebooks               → 写 notebooks 表
2. GET /api/v1/memos?limit=50&cursor=  → 分页拉全部摘要，只写摘要列
   （跟随 nextCursor 直到为 null，安全上限 200 页防死循环）
3. 清理服务端已不存在的本地记录（保留 syncState=DIRTY 的本地编辑）
4. 对 contentCachedAt IS NULL 的笔记逐篇 GET /api/v1/memos/{id} 补正文
5. 全部成功后写 sync_state：bootstrapCompleted=true
```

关键设计：
- **只写摘要列**：复用已有的 `updateSummaryOnly`，避免把详情页刚拉到的正文覆盖成空
  （这是 M2 修过的真实缺陷，bootstrap 必须同样遵守）。
- **逐篇补正文**：这是"断网可读"的前提；单篇失败只记 warning 不中断，
  下次进首页会因为 `contentCachedAt` 仍为 NULL 而重试。
- **幂等**：`AtomicBoolean` 保证同一时刻只有一次 bootstrap；
  已完成且未 force 时只补缺正文的笔记。
- **不伪造游标**：M3 还没有增量接口，`cursor` 写 0，等 M4 接 changes 时
  再写服务端 snapshotCursor，绝不用本地时间冒充。

### 数据库变更（v2 → v3）

`memos` 新增 `contentCachedAt TEXT`，含义是"正文已从详情接口拉到过"。
迁移 `MIGRATION_2_3` 用 `ALTER TABLE ADD COLUMN`，老数据置 NULL 由 bootstrap 重新补齐。

### 测试

| 类型 | 数量 | 结果 |
| --- | --- | --- |
| JVM 单测（新增 BootstrapSyncerTest） | 3 | 通过 |
| 插桩迁移测试（新增 v2→v3） | 3 | 通过（`am instrument` 实跑） |

三个单测分别锁住：
1. `分页跟随nextCursor_拉完所有摘要并逐篇补正文` —— 断言第 2 页请求带 `cursor=c2`、
   两篇正文都补齐、`bootstrapCompleted` 被写入；
2. `列表刷新绝不覆盖已缓存的正文` —— 断言摘要更新但正文与 contentHash 原样保留；
3. `未登录时返回失败且不写同步状态` —— 断言不会写脏状态。

### 未完成

**3.5 断网可读尚未在真机端到端验证**：验证过程中我清除了应用数据以测试首装路径，
当前处于未登录状态，无法拉取真实数据。代码路径已由单测覆盖，
真机验证需要用户重新登录后进行一次同步，再断网打开笔记确认。

## 六之三、3.6 Milkdown（Crepe）编辑器 ✅

### 打包方式

Milkdown 是 JS 库，必须先把编辑器打成静态资源再放进 `assets/`：

```
/workspace/milkdown-build/          # 独立的构建工程，不进 Android 仓库
  package.json                      # @milkdown/crepe 7.23.1 + esbuild
  src/main.js                       # 桥接代码
  dist/{main.js,main.css,fonts/}    # 产物
        ↓ 复制
app/src/main/assets/editor/         # editor.js / editor.css / fonts/ / index.html
```

产物约 4.0 MB（含 KaTeX 字体）。`index.html` 只引用本地资源。

### 安全约束（SECURITY.md §2）

| 项 | 设置 |
| --- | --- |
| 网络 | `blockNetworkLoads = true`、`blockNetworkImage = true`，`shouldInterceptRequest` 只放行 `file://`/`about:`/`data:` |
| 导航 | `shouldOverrideUrlLoading` 一律返回 true（禁止跳转） |
| 内容访问 | `allowContentAccess = false`、`domStorageEnabled = false`、`databaseEnabled = false` |
| JS 桥 | 只暴露一个 `EdgeEverBridge.postMessage(String)`，无反射、无文件 API |
| 凭据 | WebView 只拿到 Markdown 文本，**拿不到 token**；正文与凭据完全隔离 |

### 双向协议

- JS → 原生：`{"type":"ready"}` / `{"type":"change","markdown":"..."}`
- 原生 → JS：`window.EditorBridge.setContent(markdown)`
- **回环抑制**：`applyContent` 期间置 `suppress=true`，避免"推内容进去"被当成用户编辑回传
  （否则会覆盖草稿、触发无意义自动保存）。

### 数据流保持不变

编辑器输出的仍是 **Markdown**，直接进 `draft`，保存路径完全没变：
只写 `contentMarkdown`，绝不双写 `contentJson`（实测双写会导致两份不一致）。

### 真机验证（`MarkdownEditorTest`，2 个用例全过）

这两个测试直接打在 WebView 的 JS 引擎上，不依赖登录态：

| 用例 | 断言 |
| --- | --- |
| `milkdown_能加载并完成初始化` | assets 能加载；60s 内收到 `ready` 回调；`EditorBridge.isReady()` 为 true |
| `setContent_后能读回markdown` | 推入 `# 标题\n\n正文段落` 后，`getMarkdown()` 能读回标题与正文 |

这一步排除了 EDITOR.md 里最大的未知项："Milkdown 能不能在 Android WebView 里跑起来"——
答案是能，且无需联网。

### 未做

- 图片上传（M5 资源模块）
- 编辑器内工具栏的中文化
- 只读模式复用编辑器（当前详情页仍用原生 Text 渲染）

## 七、操作纪律执行情况

本轮所有写操作验证都先自建临时笔记（`ETA_DRAFT_TEST`），完成后
移入回收站 + 彻底删除，确认 `ETA_` 前缀匹配为 0。

中途一次误点：想点临时笔记却点到了用户的一篇真实笔记，
**只做了查看，未编辑、未保存**，随即返回。该笔记内容未受影响。
