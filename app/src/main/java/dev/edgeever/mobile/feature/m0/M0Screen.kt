package dev.edgeever.mobile.feature.m0

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.edgeever.mobile.core.designsystem.EdgeEverSpacing
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar

/**
 * M0 门禁验证页：只用来证明工程基建可用，不含业务 API。
 * 验收项见 ROADMAP.md §2。
 */
@Composable
fun M0Screen() {
    var clickCount by remember { mutableStateOf(0) }

    Scaffold(topBar = { TopAppBar(title = "EdgeEver M0") }) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(EdgeEverSpacing.m.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(EdgeEverSpacing.m.dp),
        ) {
            Card {
                Column(Modifier.padding(EdgeEverSpacing.m.dp)) {
                    Text("MIUix 0.9.4 渲染正常")
                    Spacer(Modifier.height(EdgeEverSpacing.s.dp))
                    Text("Kotlin 2.4.20 / Compose 2025.10.00 / AGP 9.1.0")
                }
            }

            Card {
                Column(Modifier.padding(EdgeEverSpacing.m.dp)) {
                    Text("交互验证")
                    Spacer(Modifier.height(EdgeEverSpacing.s.dp))
                    Button(onClick = { clickCount++ }) {
                        Text("点击计数：$clickCount")
                    }
                }
            }
        }
    }
}
