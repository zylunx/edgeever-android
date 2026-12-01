# Miuix 界面骨架验收（本轮实测）

依据：[用户提供的界面与功能提示词](https://edgeever.tuuki.top/share/OzxDmwi4b_o3jd4F3PBaISq274hgM5onWQ18DdX0Zl8.md)。
UI 冲突一律以该提示词为准。UI 库：Miuix `0.9.5-rc03`（Maven Central 当前最新，无无后缀稳定版）。

## 实测环境

- 构建：本机 Debian chroot + Gradle 9.3.1 + AGP 9.1.0 + Kotlin 2.4.21，`-Pandroid.aapt2FromMavenOverride=/opt/aapt2wrap/aapt2`
- 设备：Xiaomi M332BF / Android 17 / 1280×2772，真实登录态、68 篇笔记
- 验证方式：安装 debug APK 后用无障碍树 + 截图逐页核对；每轮验证前 `dumpsys window` 确认前台是本应用

## 本轮修复的阻断问题

| 问题 | 现象 | 处理 |
| --- | --- | --- |
| Miuix 0.9.5 图标 API 迁移 | 全项目 `MiuixIcons.xxx` / `icon.extended` 无法解析，KSP 直接失败 | 统一走 `NoteIcons` + `rememberSymbolPainter(MiuixIcons.Symbol.xxx)` |
| Hilt `@EntryPoint` 导包错误 | `dagger.EntryPoint` 导致 `@InstallIn` 校验失败 | 改为 `dagger.hilt.EntryPoint` |
| 编辑器资源陈旧 | `assets/editor/editor.js` 是旧打包产物，缺 `setReadOnly`、`scrollToHeading`、mermaid | `npm i mermaid@11` 后重新 esbuild，覆盖 assets（JS 2.8 MB → 6.3 MB） |
| 冷启动被踢回登录页 | 实例地址输入为空时 `bootstrap()` 直接判未登录，完全不读本地凭据 | 新增 `CredentialStore.loadMostRecent()`，先恢复实例地址与用户名再校验 |
| 断网即登出 | 会话校验网络失败/5xx 一律 `NotAuthenticated` | 新增 `SessionState.Offline`，只有服务端明确 401 才 `Expired`；离线继续用本机镜像 |

## 页面与提示词对照

| 提示词 | 落地情况 |
| --- | --- |
| §3.1 首页 | 大号左对齐「笔记」标题、圆角搜索框、横滑筛选胶囊（全部/未分类/最近删除/笔记本）、双列瀑布流与单列列表切换、更多菜单（视图/排序/筛选/设置）、卡片长按操作面板（置顶/移动/标签/分享/删除） |
| §3.2 侧边抽屉 | 全部内容、未分类、最近删除、分隔线、层级笔记本，含计数与新建/重命名/删除/上下排序 |
| §3.3 编辑页 | 纯 Milkdown 所见即所得（已按用户要求移除 Markdown 源码模式）、标题、创建/修改时间 + 字数、空文档「开始书写或 创建思维笔记」、底部悬浮工具药丸（AI/语音/手绘/待办/附件/样式）、独立 AI 输入胶囊、大纲与专注模式 |
| §3.4 标签页 | 新增 `TagsScreen`：名称、颜色、关联数，新建/重命名/改色/删除，点击回首页按标签筛选；颜色为本机偏好（服务端标签无颜色字段） |
| §3.5 搜索页 | 本机全文检索 + 笔记本/标签/历史条件筛选 + 空结果引导 |
| §3.6 AI 面板 | BYOK 真实请求，选区或整篇，结果确认插入；未配置时引导去设置 |
| §3.7 设置页 | 小米笔记式分组列表：账号与同步 / 外观与排版 / 笔记管理 / 高级与关于；主题、字号、行距、布局、排序、AI BYOK、退出登录 |
| §3.8–3.9 附件与导出 | 本机附件（图片压缩、预览）、Markdown / 离线 HTML / PDF（系统打印）；受限项界面注明 |
| §3.10–3.11 | 表格、KaTeX 公式与化学式、Mermaid 流程图/时序图/思维图在笔记内渲染；画布自由排版等边界明确标注 |
| §4 底部悬浮条 | 首页药丸仅附件/语音/新建三项，等距、不贴边全宽、留安全区；二级页面不显示 |
| §5 间距字号 | 页面边距 16、列间距 12、卡片内边距 14、卡片间距 12；三级字号；列表底部预留药丸高度 |
| §6 状态反馈 | 加载 / 空 / 出错三态均为 Surface + 图标 + 说明 + 操作按钮 |

## 本轮截图复核发现并修掉的缺陷

1. 卡片文字贴边被圆角裁切（`11/29` 显示成 `1/29`）——Miuix `Card` 默认 `insideMargin = 0`，已显式给 14dp。
2. 首页提示条文字溢出裁切——改为统一 `NoteMessage`（3 行省略 + 关闭按钮）。
3. 底部玻璃药丸不可见——`GlassFloatingToolbar` 依赖 runtime shader，本机不渲染；改为 backdrop 模糊 + 半透明 surface + 轻投影的组合，任何设备都可见。
4. 编辑页工具药丸跑到屏幕顶部——被写在 Scaffold 外层作用域，已移入内容 Box 底部对齐。
5. 正文末段被悬浮条遮挡——`mobile.css` 的 ProseMirror 底部留白加到 160px。

## 已知边界（不伪装完成）

- 系统分享接收（§3.12）按用户要求本轮不做；链接解析需走服务端，协议未确认前不实现。
- 服务端附件上传、公开分享链接、Word/长图导出、API/MCP Token 管理、成员账号管理均需未确认的服务端协议或 Web 管理端，界面保留入口并明确说明。
- 多维表格、画布自由编排受移动端渲染库限制。
