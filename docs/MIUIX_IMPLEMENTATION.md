# Miuix 移动端实现与验收

依据：[用户提供的界面与功能提示词](https://edgeever.tuuki.top/share/OzxDmwi4b_o3jd4F3PBaISq274hgM5onWQ18DdX0Zl8.md)。本次 UI 冲突以该提示词为准，沿用 Kotlin / Jetpack Compose / Room / Retrofit / Milkdown。

## 页面结构与跳转

```mermaid
flowchart TD
    Login[实例与登录 / 2FA] --> Home[默认首页：笔记]
    Home --> Drawer[目录抽屉 / 大屏侧栏]
    Home --> Search[全文搜索 / 历史过滤条件]
    Home --> Editor[离线 Milkdown 编辑页]
    Home --> Settings[分组设置页]
    Home --> Templates[模板库]
    Drawer --> Home
    Drawer --> Notebooks[笔记本管理 / 排序]
    Drawer --> Trash[最近删除 / 恢复]
    Drawer --> Tags[标签管理]
    Tags --> Home
    Search --> Editor
    Templates --> Editor
    Settings --> Appearance[主题 / 字号 / 行距 / 布局 / 排序]
    Settings --> AIConfig[BYOK 配置]
    Settings --> Trash
    Settings --> Backup[备份 / 迁移 / 服务端管理]
    Editor --> AI[AI 面板：选区或整篇]
    Editor --> Attachments[本地附件 / 图片 / 预览]
    Editor --> Share[底部分享与导出面板]
    Editor --> History[本地版本历史 / 回溯]
    SystemShare[系统分享：文字 / 链接 / 图片] --> Import[预览并确认]
    Import --> Editor
```

首页底部只有附件、语音、新建三个图标操作，不作为 Tab 导航；二级页面隐藏首页操作条。编辑页工具条按 AI、语音、手绘、待办、附件、文字样式排列，并与 AI 输入胶囊分开。

## 依赖依据

2026-12-01 核对 Maven Central 的 `miuix-ui-android/maven-metadata.xml`，并按用户后续指定使用 **0.9.5 系列**，锁定当前源中最新可用的 **0.9.5-rc03**。源中尚无无后缀的 `0.9.5`，因此明确保留实际版本后缀。

- 官方元数据：https://repo.maven.apache.org/maven2/top/yukonga/miuix/kmp/miuix-ui-android/maven-metadata.xml
- 官方源码：Maven Central 同版 sources.jar。
- 同版使用 `miuix-ui`、`miuix-icons-symbol`、`miuix-blur`、`miuix-glass` / `miuix-material`。rc03 已移除旧 `miuix-icons`，图标迁移到 `MiuixIcons.Symbol`。
- 配色由 `ThemeController` 的 `keyColor` / `ThemePaletteStyle` 生成，页面使用主题语义色。唯一暖黄种子集中在主题中；深色的选中容器采用更低明度。
- 稳定版未提供抽屉/瀑布流等全部应用结构；只在缺失部分使用 Compose Foundation 布局和动画组合，按钮、文本、输入、弹层等优先使用 Miuix，不使用 Material 控件替代。

## 功能对照与验收原则

| 提示词来源 | 验收点 |
| --- | --- |
| §3.1 / §4 | 大标题、搜索、横滑过滤、双列/列表、排序、更多菜单、批选、三按钮悬浮条与安全区 |
| §3.2 | 全部 / 未分类 / 最近删除 / 层级笔记本、计数、新建重命名删除与上下排序 |
| §3.3 | 离线 Milkdown、原生 JS 桥、双向内容/选区/格式命令、标题、时间字数、工具条、AI、大纲、专注 |
| §3.4–3.5 | 标签增删改色重命名及筛选跳转、离线全文检索、笔记本/标签组合与历史条件 |
| §3.6 | BYOK 真实请求、选区/整篇、结果确认插入；未配置时跳设置 |
| §3.7 | 账号同步、外观排版、笔记管理、备份及服务端管理的分组行 |
| §3.8–3.9 | 本地持久附件、图片压缩与预览、系统分享/导出；远端上传和分享管理只接已确认协议 |
| §3.10–3.11 | 移动端能力内实现表格/可视化编辑与渲染；完整画布和服务端管理明确标注边界 |
| §3.12 | 外部分享的预览确认、创建草稿与附件本地关联 |
| §5–6 | 主题、间距、安全区、宽屏、空/错/加载状态、操作反馈、Repository 分层 |

本地数据与服务端镜像分离；待同步操作先持久化，冲突保留本地内容。不得把网络失败显示成保存成功，不得臆造未验证的 API，不得把本地历史/本地附件说成服务端历史/已上传附件。复杂功能的实际限制在界面和本文末尾列出。

## 构建与验证

在完成代码后记录实测命令、结果和设备/环境限制；未执行的设备操作不标记通过。
