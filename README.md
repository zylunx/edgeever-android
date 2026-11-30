# EdgeEver for Android

非官方第三方 Android 客户端，用于连接你自己的 [EdgeEver](https://github.com/tianma-if/edgeever) 实例。

Kotlin · Jetpack Compose · [MIUix](https://github.com/compose-miuix-ui/miuix) · 离线可读

> **个人自用项目。** 这是我给自己写的客户端，与 [tianma-if/edgeever](https://github.com/tianma-if/edgeever) 无隶属关系。
>
> 代码公开只是为了方便有需要的人自行取用：你可以直接下载、构建、修改，随意使用。
> 但我不提供技术支持，也不保证跟进上游 API 变更，请自行评估风险。
> 服务端、Web 端的问题请提到上游仓库。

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
