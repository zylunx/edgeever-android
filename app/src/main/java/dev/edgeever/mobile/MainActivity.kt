package dev.edgeever.mobile

import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dagger.hilt.android.AndroidEntryPoint
import dev.edgeever.mobile.core.designsystem.EdgeEverTheme
import dev.edgeever.mobile.data.preferences.AppPreferences
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var preferences: AppPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 顺序是关键：enableEdgeToEdge() 内部会重写 decorView 的 systemUiVisibility 与
        // 系统栏颜色，因此必须「先」调用它，再施加 HyperOS 官方的沉浸式设置，
        // 否则会被覆盖（实测：先设 flag 后调 enableEdgeToEdge，底部仍是纯白条）。
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                lightScrim = Color.TRANSPARENT,
                darkScrim = Color.TRANSPARENT,
            ),
            navigationBarStyle = SystemBarStyle.auto(
                lightScrim = Color.TRANSPARENT,
                darkScrim = Color.TRANSPARENT,
            ),
        )

        // 依据小米澎湃OS 官方文档《全面屏手势提示线适配说明》
        // （dev.mi.com/xiaomihyperos/documentation/detail?pId=1629）
        //
        // "使用沉浸式虚拟键：app 的 content view 延伸到虚拟键区域，虚拟键的颜色透明。"
        // 文档方式 2 的完整组合：
        //   FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS
        //   + statusBarColor / navigationBarColor = TRANSPARENT
        //   + SYSTEM_UI_FLAG_LAYOUT_STABLE | LAYOUT_FULLSCREEN | LAYOUT_HIDE_NAVIGATION
        // 只设颜色或只加 TRANSLUCENT flag 都不够，content view 不会延伸进导航栏区域。
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        @Suppress("DEPRECATION")
        run {
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                )
        }

        // 关闭系统自动补的对比度 scrim（Android 10+），否则浅色页面会被垫一层白底
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }


        setContent {
            val appearance by preferences.state.collectAsStateWithLifecycle()
            val dark = when (appearance.themeMode) { "light" -> false; "dark" -> true; else -> null }
            EdgeEverTheme(darkMode = dark) {
                EdgeEverApp()
            }
        }
    }

}
