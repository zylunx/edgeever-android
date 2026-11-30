package dev.edgeever.mobile.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 与小米笔记对齐的配色（全部为真机实测值）。
 *
 * 采集方式：`screencap` 原始像素 + `com.miui.notes` 前台确认
 * （`dumpsys window | grep mCurrentFocus`），设备 1280×2772 / 533dpi。
 *
 * | 元素 | 浅色 | 深色 |
 * | --- | --- | --- |
 * | 页面背景 | `#F3F3F3` (243) | `#000000` (0) |
 * | 卡片 | `#FFFFFF` (255) | `#242424` (36) |
 * | 搜索框 | `#E5E5E5` (229) | `#242424` (36) |
 * | 未选中 chip | `#FFFFFF` (255) | `#4A4A4A` (74) |
 * | 选中 chip | `#58C9F6` (88,201,246) | 同色 |
 *
 * 关键观察：**深色模式的页面背景是纯黑**，而卡片是 36 —— 卡比背景亮，
 * 靠"亮"来区分层次。浅色正好相反：背景 243（灰）、卡片 255（白），
 * 靠"白"来浮起。两套都是"卡片比页面更亮"，方向一致。
 */
object NoteColors {

    /** 是否深色（MIUix 的 colorSchemeMode 在"跟随系统"时恒为 System，不能用它判断）。 */
    @Composable
    fun isDark(): Boolean = MiuixTheme.colorScheme.background.luminance() < 0.5f

    /** 页面背景：浅色灰、深色纯黑。 */
    @Composable
    fun pageBackground(): Color = if (isDark()) Color(0xFF000000) else Color(0xFFF3F3F3)

    /** 卡片：浅色纯白、深色 #242424。 */
    @Composable
    fun card(): Color = if (isDark()) Color(0xFF242424) else Color(0xFFFFFFFF)

    /** 搜索框 / 输入类控件底色。 */
    @Composable
    fun field(): Color = if (isDark()) Color(0xFF242424) else Color(0xFFE5E5E5)

    /** 未选中的文件夹 chip。 */
    @Composable
    fun chipUnselected(): Color = if (isDark()) Color(0xFF4A4A4A) else Color(0xFFFFFFFF)

    /** 选中的文件夹 chip（小米蓝，日夜同色）。 */
    fun chipSelected(): Color = Color(0xFF58C9F6)

    @Composable
    fun createIcon(): Color = if (isDark()) Color(0xFF8BCFFF) else Color(0xFF3155D8)

    /** 选中 chip 上的文字颜色。 */
    fun onChipSelected(): Color = Color(0xFF0B3A4A)
}
