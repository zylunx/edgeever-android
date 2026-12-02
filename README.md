# EdgeEver for Android

非官方第三方 Android 客户端，用于连接你自己的 [EdgeEver](https://github.com/tianma-if/edgeever) 实例。

Kotlin · Jetpack Compose · [MIUix](https://github.com/compose-miuix-ui/miuix) · 离线可读

> **个人自用项目。** 这是我给自己写的客户端，与 [tianma-if/edgeever](https://github.com/tianma-if/edgeever) 无隶属关系。
>
> 代码公开只是为了方便有需要的人自行取用：你可以直接下载、构建、修改，随意使用。
> 但我不提供技术支持，也不保证跟进上游 API 变更，请自行评估风险。
> 服务端、Web 端的问题请提到上游仓库。

## 项目状态：暂停（2026-12）

**开发已暂停。** 我的模型 token 已经用完，无法继续推进剩余工作，后续什么时候恢复还不确定。

当前代码是可用状态：能登录、能同步、能读能写，可以直接构建使用。下面列出未完成的部分，方便以后（我自己或别人）接着做，也避免有人误以为这些已经实现。

### 编辑器与官方端的差距

官方安卓端和我们一样是「Markdown 为唯一真源 + 富文本视图」，但它的视图是 Tiptap 跑在 WebView 里，我们用的是 Milkdown/Crepe。差距集中在图片：

- **图片宽度不互通（最主要）**。官方用 `<img width="35%" data-image-align="center">` 这种 HTML 记录尺寸和对齐；Crepe 把缩放塞进 alt 后缀（`![说明|0.35](url)`）。结果是我们写的图到官方端丢宽度，官方端的图到我们这里显示成一串 HTML 源码文本。
- **对齐（左/中/右）未实现**。
- **官方手机端用「四档按钮」（35/50/72/100）而不是拖拽手柄**，触屏上更好点；我们目前只有 Crepe 自带的 resize handle，没在真机上验证过好不好用。
- **窄屏铺满策略**（≤640px 强制 width:100%，但不改存储值）没做。
- **未支持的节点类型**：`details` 折叠块、图片画廊（相邻图成组）、PDF/文件附件、斜杠命令菜单、选中文本气泡菜单、AI 动作。
- **格式按钮没有激活态**：`EditorSelection` 没回传当前 bold/italic/heading 等状态。

### 其他未完成

- 导出 HTML 时 `.milkdown` 作用域样式不生效（`MemoExportService.kt` 拼的 `<article>` 没有 `.milkdown` 祖先），加了图片尺寸后会更容易看出来。
- 文档集只写到 M3 之前，M4 增量同步之后的部分没做。

具体技术细节见 [docs/ROADMAP.md](docs/ROADMAP.md) 和 [docs/API_VERIFIED.md](docs/API_VERIFIED.md)。

## 功能

- 实例地址自定义、密码登录、TOTP 二次验证
- 双列卡片列表、笔记本侧栏、标签筛选、全文搜索
- Milkdown 所见即所得编辑器（本地资源，不联网）
- 正文更新走 edit session + 三元组乐观锁，冲突不静默覆盖
- 全量同步后整库落地，断网可读；草稿自动保存

## 构建

需要 Android 14+ 设备，以及一个可访问的 EdgeEver 实例。

```bash
git clone https://github.com/zylunx/edgeever-android.git
cd edgeever-android
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew :app:assembleDebug
```

产物在 `app/build/outputs/apk/debug/app-debug.apk`。

首次打开时填入实例地址（如 `https://notes.example.com`）并登录即可。

## 技术栈

| 层 | 选型 |
| --- | --- |
| UI | Jetpack Compose + [MIUix for Compose](https://github.com/compose-miuix-ui/miuix) `0.9.5-rc02` |
| 架构 | MVVM + Repository，Hilt |
| 网络 | Retrofit 3 + OkHttp 5 + kotlinx.serialization |
| 存储 | Room 2.8 |
| 编辑器 | [Milkdown](https://milkdown.dev/) (Crepe) 7.23，打包进 assets |
| 凭据 | Android Keystore + AES-GCM |
| 后台 | WorkManager |

## 测试

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug
```

插桩测试需连接设备后手动执行 `am instrument`。本项目不配置 CI。

## 文档

| 文档 | 内容 |
| --- | --- |
| [docs/ROADMAP.md](docs/ROADMAP.md) | 里程碑与进度 |
| [docs/API_VERIFIED.md](docs/API_VERIFIED.md) | 实测确认的 API 行为 |
| [docs/INSETS_AND_THEME.md](docs/INSETS_AND_THEME.md) | 系统栏与手势线适配 |
| [editor/README.md](editor/README.md) | 编辑器静态资源构建 |

## 许可

代码以 [MIT](LICENSE) 发布，第三方组件说明见 [NOTICE](NOTICE)。
