package dev.edgeever.mobile.feature.shell

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.safeContent
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.edgeever.mobile.core.designsystem.NoteIcon
import dev.edgeever.mobile.core.designsystem.NoteIcons
import dev.edgeever.mobile.feature.memo.MemoDetailScreen
import dev.edgeever.mobile.feature.notes.NotesScreen
import dev.edgeever.mobile.feature.settings.SettingsScreen
import top.yukonga.miuix.kmp.basic.IconButton

/**
 * 导航容器。
 *
 * 首页是笔记列表；分类与笔记本切换走侧边抽屉，不设文字 Tab 栏。
 * 二级页面（搜索、标签、设置、编辑）用返回栏，并隐藏首页悬浮操作条。
 */
private enum class MainPage { Notes, Search, Settings, Tags }

@Composable
fun MainShell(
    baseUrl: String,
    userId: String,
    username: String,
    onLogout: () -> Unit,
    verifying: Boolean = false,
    verifyError: String? = null,
    onRecheck: () -> Unit = {},
) {
    var page by rememberSaveable(baseUrl, userId) { mutableStateOf(MainPage.Notes) }
    var openMemoId by rememberSaveable(baseUrl, userId) { mutableStateOf<String?>(null) }
    var tagFilter by rememberSaveable(baseUrl, userId) { mutableStateOf<String?>(null) }
    val pageStates = rememberSaveableStateHolder()

    BackHandler(enabled = openMemoId != null || page != MainPage.Notes) {
        if (openMemoId != null) openMemoId = null else page = MainPage.Notes
    }

    val memoId = openMemoId
    if (memoId != null) {
        MemoDetailScreen(
            baseUrl = baseUrl,
            userId = userId,
            memoId = memoId,
            onBack = { openMemoId = null },
            onOpenSettings = { openMemoId = null; page = MainPage.Settings },
        )
        return
    }

    val safeBottom = WindowInsets.safeContent.asPaddingValues().calculateBottomPadding()
    val backToNotes = { page = MainPage.Notes }
    pageStates.SaveableStateProvider(page.name) {
        when (page) {
            MainPage.Notes -> NotesScreen(
                baseUrl = baseUrl,
                userId = userId,
                onOpenMemo = { openMemoId = it },
                onOpenSearch = { page = MainPage.Search },
                onOpenSettings = { page = MainPage.Settings },
                initialTag = tagFilter,
                verifying = verifying,
                verifyError = verifyError,
                onRecheck = onRecheck,
            )
            MainPage.Search -> SearchScreen(
                baseUrl = baseUrl,
                userId = userId,
                onOpenMemo = { openMemoId = it },
                bottomContentPadding = safeBottom + 12.dp,
                onBack = backToNotes,
                onOpenTags = { page = MainPage.Tags },
            )
            MainPage.Tags -> TagsScreen(
                baseUrl = baseUrl,
                userId = userId,
                onBack = backToNotes,
                onOpenTag = { tag -> tagFilter = tag; page = MainPage.Notes },
            )
            MainPage.Settings -> SettingsScreen(
                baseUrl = baseUrl,
                userId = userId,
                username = username,
                onLogout = onLogout,
                bottomContentPadding = safeBottom,
                onBack = backToNotes,
                onOpenTag = { tag -> tagFilter = tag.takeIf { it.isNotBlank() }; page = MainPage.Notes },
            )
        }
    }
}

@Composable
internal fun ShellBackAction(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        NoteIcon(NoteIcons.Back, "返回", Modifier.size(22.dp), size = 22.dp)
    }
}
