package com.wallhaven.browser

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.wallhaven.browser.ui.WallhavenApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // 跟随系统深浅色自动切换状态栏/导航栏图标颜色
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            // 主题在 WallhavenApp 里套：设置页可以手动切「跟随系统 / 浅色 / 深色」
            WallhavenApp()
        }
    }
}
