<div align="center">

# EdgeEver for Android

**一个非官方的第三方 Android 客户端，用来连接你自己的 [EdgeEver](https://github.com/zylunx/edgeever) 实例。**

Kotlin · Jetpack Compose · MIUix · 本地优先 · 离线可读

![Platform](https://img.shields.io/badge/Android-14%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white)
![Compose](https://img.shields.io/badge/Jetpack%20Compose-BOM%202026.11-4285F4)
![License](https://img.shields.io/badge/License-MIT-blue)

</div>

---

> [!IMPORTANT]
> **本项目是第三方客户端，不是 EdgeEver 官方项目。**
>
> - 与 EdgeEver 上游（[zylunx/edgeever](https://github.com/zylunx/edgeever)）**没有隶属关系**，也未获其背书。
> - 仓库里**不含服务端代码、不含任何笔记数据**。你需要自己部署或已有一个 EdgeEver 实例。
> - 服务端 / Web 端的问题请提到上游仓库；本仓库只处理 Android 客户端的问题。
> - "EdgeEver" 名称仅用于说明互操作对象。

---

## 它是什么

EdgeEver 官方 Android 客户端基于 React Native + Expo。这个项目从零写了一个原生客户端，
目标是在手机上把"看笔记、改笔记"做到顺手：

| | 官方 RN 客户端 | 本项目 |
| --- | --- | --- |
| 技术栈 | React Native + Expo | Kotlin + Jetpack Compose + MIUix |
| 编辑器 | 通用 WebView 编辑器 | Milkdown (Crepe) 所见即所得，纯本地资源 |
| 离线 | 依赖网络 | Room 本地镜像 + 全量同步，断网可读 |
| 视觉 | 通用 Material | 对齐 MIUI/HyperOS 与小米笔记的观感 |

## 功能

- **实例与认证** — 自定义实例地址、密码登录、TOTP 二次验证、Keystore + AES-GCM 加密凭据
- **笔记浏览** — 双列瀑布流卡片、笔记本分类侧栏、标签筛选、全文搜索
- **编辑** — Milkdown 所见即所得编辑器，Markdown 往返无损
- **并发安全** — 正文更新走 edit session + 三元组乐观锁（`editSessionId` / `expectedRevision` / `expectedContentHash`），冲突不静默覆盖
- **离线** — 首次同步后整库落地，正文逐篇缓存，断网仍可打开阅读
- **草稿** — 编辑中自动落库（防抖 1s），进程被杀后可恢复
- **系统适配** — 全面屏手势提示线透明、深浅色主题、edge-to-edge

## 截图

> 截图放在 `docs/screenshots/`，命名建议 `notes-light.png`、`notes-dark.png`、`drawer.png`、`editor.png`。

<!-- 放好截图后取消注释
<p align="center">
  <img src="docs/screenshots/notes-light.png" width="24%" />
  <img src="docs/screenshots/notes-dark.png"  width="24%" />
  <img src="docs/screenshots/drawer.png"      width="24%" />
  <img src="docs/screenshots/editor.png"      width="24%" />
</p>
-->

## 快速开始

### 你需要

- Android 14（API 34）及以上的设备
- 一个可访问的 EdgeEver 实例（自建，版本 ≥ 2.33）

### 构建

```bash
git clone https://github.com/zylunx/edgeever-android.git
cd edgeever-android
./gradlew :app:assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

首次构建需要 `local.properties` 指向 Android SDK：

```properties
sdk.dir=/path/to/android-sdk
```

### 首次使用

1. 打开应用，填入实例地址（例如 `https://notes.example.com`）
2. 用该实例的账号登录；若开启 TOTP，会要求输入动态码
3. 等待首页完成首次同步（顶部会显示"同步中 x/y"）
4. 之后断网也能打开已同步的笔记

## 技术栈

| 层 | 选型 |
| --- | --- |
| UI | Jetpack Compose + [MIUix for Compose](https://github.com/compose-miuix-ui/miuix) `0.9.5-rc02` |
| 架构 | MVVM + Repository，Hilt 注入 |
| 网络 | Retrofit 3 + OkHttp 5 + kotlinx.serialization |
| 存储 | Room 2.8（本地镜像、草稿、同步状态）+ DataStore |
| 编辑器 | Milkdown / Crepe 7.23 打包成静态资源，WebView 加载 |
| 凭据 | Android Keystore + AES-GCM（不使用 EncryptedSharedPreferences） |
| 后台 | WorkManager |

### 工程结构

```
app/src/main/java/dev/edgeever/mobile/
├── core/
│   ├── database/     Room 实体、DAO、迁移、事务
│   ├── designsystem/ 主题、配色 token、玻璃组件
│   ├── network/      API 声明、DTO、错误映射、BaseUrl 规范化
│   └── security/     Keystore 加密与凭据存储
├── data/
│   ├── auth/         会话判定、登录、MFA
│   ├── memo/         笔记仓库（乐观锁、冲突处理）
│   └── sync/         全量同步（分页 + 正文补齐）
└── feature/
    ├── auth/         登录 / MFA
    ├── notes/        列表、分类侧栏、标签
    ├── memo/         详情、Milkdown 编辑器
    ├── shell/        导航骨架、搜索
    └── settings/     账号与关于
```

## 设计原则

1. **不臆造 API** — 只用已实测确认的接口与字段，结论记录在 [`docs/API_VERIFIED.md`](docs/API_VERIFIED.md)
2. **只写一个正文源** — 正文只提交 `contentMarkdown`，服务端负责生成 JSON；双写会导致两份不一致
3. **冲突不静默覆盖** — 409 时保留本地草稿，交给用户选择
4. **凭据不出安全区** — token 只存在 Keystore 加密文件中，不进日志、不进 Room、不进 WebView
5. **同步与游标同事务** — 数据写入和同步状态在同一事务提交

## 文档

| 文档 | 内容 |
| --- | --- |
| [`docs/ROADMAP.md`](docs/ROADMAP.md) | 里程碑与任务拆解 |
| [`docs/API_VERIFIED.md`](docs/API_VERIFIED.md) | 实测确认的 API 行为 |
| [`docs/INSETS_AND_THEME.md`](docs/INSETS_AND_THEME.md) | 全面屏手势线、系统栏、深色模式适配 |
| [`docs/M0_ACCEPTANCE.md`](docs/M0_ACCEPTANCE.md) | 工程基建验收 |
| [`docs/M1_ACCEPTANCE.md`](docs/M1_ACCEPTANCE.md) | 认证验收 |
| [`docs/M2_ACCEPTANCE.md`](docs/M2_ACCEPTANCE.md) | 笔记闭环验收 |
| [`docs/M3_ACCEPTANCE.md`](docs/M3_ACCEPTANCE.md) | UI 骨架、离线、编辑器验收 |
| [`editor/README.md`](editor/README.md) | 编辑器静态资源的构建方式 |

## 测试

```bash
./gradlew :app:testDebugUnitTest      # JVM 单元测试
./gradlew :app:lintDebug              # lint
```

插桩测试需要在已连接的设备上手动执行：

```bash
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w dev.edgeever.mobile.test/androidx.test.runner.AndroidJUnitRunner
```

> 本项目**没有配置 CI**：构建与测试都在本地完成。

## 路线图

- [x] M0 工程基建
- [x] M1 实例连接与认证
- [x] M2 在线笔记闭环
- [ ] M3 UI 骨架 · 离线阅读 · 草稿 · 编辑器（进行中）
- [ ] M4 增量同步与离线写入
- [ ] M5 资源、历史与模板
- [ ] M6 分享、备份、Token 管理
- [ ] M7 AI 能力

详见 [`docs/ROADMAP.md`](docs/ROADMAP.md)。

## 贡献

欢迎 issue 与 PR。提交前请确认 `./gradlew :app:testDebugUnitTest :app:lintDebug` 通过，
且不要把实例地址、token 或笔记内容带进仓库。

## 许可

代码以 [MIT](LICENSE) 发布。
第三方组件与商标说明见 [NOTICE](NOTICE)。

---

<div align="center">

**非官方项目** · 上游服务端：[zylunx/edgeever](https://github.com/zylunx/edgeever)

</div>
