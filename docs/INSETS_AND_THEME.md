# 系统栏与手势导航适配（实测记录）

> 本项目是非官方第三方 Android 客户端，与 EdgeEver 上游无隶属关系。

测试设备：Android 17 (SDK 37) 手机，手势导航（`navigation_mode=2`），1280×2772 / 533dpi
验证日期：2026-11-28

## 结论先行

底部悬浮胶囊已正确避让手势小白条。实测各 inset 值（单位 dp）：

```
navigationBars = 20.11
systemBars     = 20.11
safeDrawing    = 20.11
safeGestures   = 20.11
safeContent    = 20.11
tappableElement = 0.0
```

即本机小白条高度约 40px。胶囊底边距屏幕底 ≈ 40px，与 inset 吻合。

## 手势条本身的颜色不可改（重要认知）

屏幕最底部那条浅灰色胶囊形横线，是 **Android 系统的手势导航条（home indicator）**，
由 SystemUI 绘制，应用既不能改它的颜色，也不应该去盖它。

"透明适配"的含义是：让**应用内容延伸到它后面**，而不是把它染成透明。
实测该区域像素（深色模式下）：

```
y=2771(距底1px)  左(71,72,77)  中(196,190,179)  右(77,71,66)
  → 中间亮色是手势条本身，左右暗色是已透出的页面背景
y=2723(距底49px) 左(81,87,94)  中(55,54,52)    右(107,96,80)
  → 已完全是页面内容
```

## 曾经犯的错：用实底遮罩去盖手势区

一开始我加了一层 `background = colorScheme.background` 的 40dp 色块盖住手势区，
结果反而形成一条明显的不透明色带 —— 因为它是"盖"而不是"透"。
正确做法是删掉遮罩，让根布局铺满全屏绘制背景，内容自然延伸到手势条后面。

## 采用的做法（依据官方文档）

参考：developer.android.com/develop/ui/compose/system/insets

```kotlin
// safeContent = safeDrawing ∪ safeGestures，同时防"视觉遮挡"和"手势冲突"
val safeBottom = WindowInsets.safeContent
    .asPaddingValues()
    .calculateBottomPadding()

// 1) 根布局铺满整个窗口并绘制主题背景（不额外加任何底部色块）
Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) { ... }

// 2) 悬浮胶囊：inset 避让必须加在 align 之后
GlassFloatingBar(
    modifier = Modifier
        .align(Alignment.BottomCenter)
        .padding(bottom = safeBottom + 8.dp),
)

// 3) 不要再加任何底部遮挡带。
//    ❌ 曾经写过：Box(Modifier.align(BottomCenter).fillMaxWidth()
//           .height(safeBottom + 8.dp).background(background))
//    它的本意是"挡住露出的列表文字"，但它是画在内容之上的不透明层，
//    实测正好覆盖 y=2678~2771 共 94px，形成一条把内容截断的实色带。
//    只要颜色和背景同色就"看不出来"是错的 —— 它挡住的是正文，不是让正文透过去。
//    正确做法：列表用 contentPadding 让最后一项能滚到胶囊之上，其余交给背景。
```

## 排查过程中踩的坑（都有实测依据）

### 1. 窗口背景不能用 transparent
`themes.xml` 里 `android:windowBackground` 若为 `@android:color/transparent`，
手势导航的小白条区域会露出系统默认黑底，形成一条与页面割裂的黑带。
改为跟随主题的不透明色（浅 `#FFF7F7FA` / 深 `#FF121214`），并在 `values-night` 里给深色值。

### 2. enableEdgeToEdge 要给显式透明 scrim
默认行为会在导航栏加一层 scrim。必须：

```kotlin
enableEdgeToEdge(
    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
    navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
)
window.isNavigationBarContrastEnforced = false
```

### 3. Scaffold 默认底色会盖掉页面背景
MIUix `Scaffold` 的 `containerColor` 默认是 `colorScheme.surface`（浅色下是纯白 255），
它会自己铺一层底盖住外层 Box 绘制的 `background`，导致详情页/登录页比列表页"更白"。
**用法：显式传 `containerColor = MiuixTheme.colorScheme.background`。**

另外，`Scaffold` 在存在 `topBar` / `bottomBar` 时不会自动给内容加对应方向的 inset
（Dokka 原文："Scaffold will take the insets into account from the top/bottom only if
the topBar/bottomBar are not present"）。所以：
- 有 bottomBar 的页面，bottomBar 自己要加 `navigationBarsPadding()`；
- 无 bottomBar 的页面（列表/搜索/设置）改用 `statusBarsPadding()` + 列表 `contentPadding`。

### 4. modifier 顺序
`.height(48.dp).navigationBarsPadding()` 是错的：padding 会吃掉固定高度，
background 实际画不出来。要 `.padding(...)` 在前、`.height(...)` 在后，
或直接给固定高度。

### 5. 玻璃模糊的两个前提
- `drawBackdrop` 的 `blur(radius)` 参数是**像素**，不是 dp，不能传 `dp.toPx()`；
- 需要 API 33+（RuntimeShader）。低版本退回不透明表面。

## 深色模式的坑

`MiuixTheme.colorSchemeMode` 返回的是**配置模式**（System/Light/Dark），
用户选"跟随系统"时它恒为 `System`，**无法据此判断当前实际明暗**。
正确做法是用背景色亮度：

```kotlin
val isDark = MiuixTheme.colorScheme.background.luminance() < 0.5f
```

深色下玻璃底色不能用 `surface`（暗色下接近纯黑，叠上去仍是黑条），
要用白色低透明度提亮：

```kotlin
val glassTint = if (isDark) Color.White.copy(alpha = 0.09f)
                else Color.White.copy(alpha = 0.60f)
```


---

# 补充：HyperOS 手势提示线（小白条）适配 — 官方方案与实测

## 官方依据

小米澎湃OS 开发者平台《全面屏手势提示线适配说明》
（https://dev.mi.com/xiaomihyperos/documentation/detail?pId=1629）

核心原则：

> "手势提示线"（也就是虚拟键）的背景颜色和页面整体的背景颜色保持一致。

官方给出两种适配方式，"使用沉浸式虚拟键"是让内容延伸到虚拟键区域、虚拟键透明：

```java
// 方式 2（本机实测有效）
window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
window.setStatusBarColor(Color.TRANSPARENT);
window.setNavigationBarColor(Color.TRANSPARENT);
window.getDecorView().setSystemUiVisibility(
    View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN |
    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
);
```

文档特别强调：

> 注意不要单独把颜色设置成透明，如果要设置成透明的话，参考上面的沉浸式虚拟键，配合其他 flag 使用。

## 本项目的实现（MainActivity.kt）

**顺序是关键**：`enableEdgeToEdge()` 内部会重写 `systemUiVisibility` 与系统栏颜色，
必须先调它，再施加上述设置，否则会被覆盖。

```kotlin
enableEdgeToEdge(...)                       // 先

window.addFlags(FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
window.statusBarColor = Color.TRANSPARENT
window.navigationBarColor = Color.TRANSPARENT
window.decorView.systemUiVisibility = (     // 后，才不被覆盖
    SYSTEM_UI_FLAG_LAYOUT_STABLE or
    SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
    SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    )
if (SDK_INT >= Q) {
    window.isNavigationBarContrastEnforced = false
    window.isStatusBarContrastEnforced = false
}
```

## 实测结果（HyperOS，手势导航）

### 修复前的错误数据（2026-11-29 复测）

```
y=2678~2771 共 94px 全为 (255,255,255) 纯白
→ 来自 MainShell 里 height = safeBottom(20.11dp) + 8dp ≈ 28.1dp × 3.33 ≈ 94px 的遮挡带
```

这不是系统补的 scrim，而是应用自己画的 Box —— 这才是"底部一条不透明色带"的真正原因。

### 修复后（2026-11-29）

浅色模式，列表页底部逐行像素（x 方向采样 16 点）：

```
y=2680  全行 231~232   ← 卡片 surfaceContainerHighest，正文/卡片已延伸到此处
y=2700  全行 231~232   ← 同上
y=2730  出现 32/33/178 等暗值 ← 卡片内文字
y=2770  201~220 混合   ← 文字抗锯齿，正文穿到距底 2px
y=2771  209~224 混合   ← 最底一行仍是正文，不是纯色带
```

深色模式列表页：

```
y=2660~2700  45~47    ← 页面背景 background
y=2730~2760  出现 221/226/207 等亮值 ← 正文文字
y=2771  147~156      ← 正文文字仍在最底行
```

详情页（浅色）：底部按钮加 `navigationBarsPadding()` 后按钮位于 y≈2650 以上，
按钮下方到屏幕底边是纯 `background` 色，正文区域不受影响。

**结论：底部已无应用自绘的不透明带，正文可正常穿过手势条区域。**

## 排查中的重要教训

之前多轮排查得出的"底部是白色不透明条"结论是**错的**，原因是：
截图时前台被 Eta 自身界面占据（`mCurrentFocus=io.github.mangi.eta`），
测到的白色是 Eta 的界面，不是本应用。

**教训：每次像素验证前必须先确认 `dumpsys window | grep mCurrentFocus`
是本应用包名**，否则结论无效。

另：设备上曾同时存在 `org.edgeever.mobile`（旧包名残留），已卸载。

## 已知的系统级覆盖层

`dumpsys window` 中可见 MIUI 桌面的系统覆盖窗口：

```
Window{a29f3b7 u0 AntiMistakeTouchView}
package=com.miui.home  ty=SYSTEM_OVERLAY  alpha=0.7
frame=[0,2739 - 1280,2772]   (底部 33px)
```

这是防误触蒙层，跟随系统明暗显示黑白，属系统行为，应用无法改色。
实测它只覆盖最底部 33px，不影响正文可读性。
