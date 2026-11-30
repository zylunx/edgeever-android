# M0 验收报告

> 本项目是非官方第三方 Android 客户端，与 EdgeEver 上游无隶属关系。

日期：2026-11-28
项目：`/workspace/edgeever-android`
对照：`ROADMAP.md` §2 M0 验收标准、`TECH_STACK.md` §2 兼容性门禁

## 一、门禁 A：兼容版本组合实测

实测通过的版本组合（全部经真实编译 + 真机运行验证）：

| 组件 | 版本 | 依据 |
| --- | --- | --- |
| Gradle | 9.3.1 | AGP 9.1.0 要求 ≥9.3.1；9.6.0 在本机 chroot 下无法启动 |
| AGP | 9.1.0 | 9.5.3 要求 Gradle ≥9.6.0 |
| Kotlin | 2.4.20 | MIUix 0.9.4 的传递依赖 |
| KSP | 2.3.14 | 与 Kotlin 2.4.20 兼容（KSP 已与 Kotlin 版本号解耦） |
| Compose BOM | 2025.10.00 | |
| MIUix | 0.9.4 | `top.yukonga.miuix.kmp:miuix-ui-android` |
| Room | 2.8.5 | + KSP 注解处理 |
| Hilt | 2.60.1 | + KSP 注解处理 |
| compileSdk | 37 | MIUix 0.9.4 依赖链强制要求 |
| minSdk / targetSdk | 26 / 36 | |
| JDK | 25（编译目标 17） | 本机仅有 JDK 25 |

### 门禁 A 发现的 5 个实际问题及解法

1. **aapt2 只有 x86_64 二进制**
   aarch64 上直接执行会 SIGBUS。解法：qemu-user-static 包装 + AGP 的
   `-Pandroid.aapt2FromMavenOverride` 参数。详见 `/workspace/BUILD_ENV.md`。

2. **AGP 9 起内置 Kotlin 支持，禁止再 apply `org.jetbrains.kotlin.android`**
   报错原文："The 'org.jetbrains.kotlin.android' plugin is no longer required
   for Kotlin support since AGP 9.0."。解法：只保留 `com.android.application`
   + `org.jetbrains.kotlin.plugin.compose`。

3. **JDK toolchain 不可用**
   本机只有 JDK 25，`jvmToolchain(17)` 会因找不到 JDK17 而失败。
   解法：`kotlin.compilerOptions.jvmTarget = JVM_17` + `compileOptions` 17。

4. **SDK Platform 37 目录名不匹配**
   AGP 自动安装为 `platforms/android-37.0`，AGP 查找的是 `android-37`。
   解法：复制目录 + 把 `source.properties` 的 `AndroidVersion.ApiLevel` 改为 37。

5. **Hilt 的 metadata 解析器读不懂 Kotlin 2.4**（TECH_STACK 点名要实测的项）
   报错："Provided Metadata instance has version 2.4.0, while maximum supported
   version is 2.3.0"。Hilt 2.60.1 自带 kotlin-metadata-jvm 2.3.21，仍不足。
   解法：在 ksp classpath 上显式提升 metadata 库版本：
   ```kotlin
   ksp("org.jetbrains.kotlin:kotlin-metadata-jvm:2.4.21")
   ```

## 二、M0 验收清单

| 验收项（ROADMAP §2） | 状态 | 证据 |
| --- | --- | --- |
| Debug APK 能安装运行 | ✅ | `pm install` Success；`topResumedActivity=dev.edgeever.mobile/.MainActivity` |
| MIUix 页面正常显示 | ✅ | Scaffold / TopAppBar / Card / Button 截图确认；暗色模式跟随系统 |
| Room Migration Test 通过 | ✅ | 真机 `am instrument` 9 tests OK，含 3 个 Migration 用例 |
| Version Catalog 集中管理 | ✅ | `gradle/libs.versions.toml`，无任何模块自行引版本 |
| 模块骨架与依赖方向 | ✅ | core.{database,network,security,designsystem,di} + feature.m0 |
| Keystore 加密存储抽象 | ✅ | `CredentialCipher`，AES-256-GCM，真机加解密测试通过 |
| Room 数据库与 Migration 骨架 | ✅ | 4 张表，schema 导出到 `app/schemas/`，version 1 |
| 网络层骨架（不猜接口） | ✅ | `ApiErrorMapper` / `BaseUrlNormalizer`，只登记 API.md 已确认的错误码 |
| lint 配置 | ✅ | `lintDebug` BUILD SUCCESSFUL，0 error |

## 三、测试统计

| 类型 | 数量 | 结果 |
| --- | --- | --- |
| JVM 单元测试 | 13 | 全部通过 |
| 真机插桩测试 | 9 | 全部通过 |
| lint | — | 0 error，若干 NewerVersionAvailable 警告 |

单元测试覆盖：BaseUrl 规范化（7 例）、API 错误码映射（6 例）。
插桩测试覆盖：Room 读写、账户隔离、事务原子提交、事务回滚、Keystore 加解密（含 IV 随机性）、
Migration 助手可用性、schema identity hash 校验。

## 四、已按文档执行的约束

- 未臆造任何 API 路径或字段（规则 2）：网络层只做了错误信封与 BaseUrl，无业务接口声明。
- 正文未接业务（规则 5）：edit session 逻辑留待 M2。
- 游标与数据同事务（规则 6）：`SyncTransactionDao.applyChangesAtomically` 已实现并有回滚测试。
- 凭据不进日志（规则 8）：`LogRedactor` + OkHttp 日志级别限制为 BASIC。
- 版本集中管理（规则 12）：全部在 libs.versions.toml。

## 五、M0 未完成 / 遗留

1. **多模块拆分**：ARCHITECTURE.md §2.2 明确"初期可先把 domain/data/feature 作为
   app 内 package，稳定后再拆 Gradle 模块"，当前按单模块 + package 分层，符合该策略。
2. **domain / data 层**：M0 只要求骨架，未建 Repository 接口；M1 引入认证时一并建立。
3. **未配置 CI**：本机没有 GitHub Actions 环境，workflow 未启用（按项目要求不启用自动编译）。
4. **targetSdk 36 而非 37**：lint 提示可升，但升 targetSdk 属于行为变更，
   应在 M1 前单独验证（尤其 edge-to-edge 与通知权限）。
