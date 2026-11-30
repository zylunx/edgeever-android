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
import dev.edgeever.mobile.feature.memo.MemoDetailScreen
import dev.edgeever.mobile.feature.notes.NotesScreen
import dev.edgeever.mobile.feature.settings.SettingsScreen
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back

private enum class MainPage { Notes, Search, Settings }

@Composable
fun MainShell(baseUrl: String, userId: String, username: String, onLogout: () -> Unit) {
    var page by rememberSaveable(baseUrl, userId) { mutableStateOf(MainPage.Notes) }
    var openMemoId by rememberSaveable(baseUrl, userId) { mutableStateOf<String?>(null) }
    val pageStates = rememberSaveableStateHolder()
    BackHandler(enabled = openMemoId != null || page != MainPage.Notes) {
        if (openMemoId != null) openMemoId = null else page = MainPage.Notes
    }

    val memoId = openMemoId
    if (memoId != null) {
        MemoDetailScreen(baseUrl, userId, memoId, onBack = { openMemoId = null })
        return
    }

    val safeBottom = WindowInsets.safeContent.asPaddingValues().calculateBottomPadding()
    val back = { page = MainPage.Notes }
    pageStates.SaveableStateProvider(page.name) {
        when (page) {
            MainPage.Notes -> NotesScreen(
                baseUrl = baseUrl,
                userId = userId,
                onOpenMemo = { openMemoId = it },
                onOpenSearch = { page = MainPage.Search },
                onOpenSettings = { page = MainPage.Settings },
            )
            MainPage.Search -> SearchScreen(baseUrl, userId, { openMemoId = it }, safeBottom + 12.dp, back)
            MainPage.Settings -> SettingsScreen(baseUrl, username, onLogout, safeBottom, back)
        }
    }
}

@Composable
internal fun ShellBackAction(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(MiuixIcons.Back, "返回", Modifier.size(24.dp))
    }
}
