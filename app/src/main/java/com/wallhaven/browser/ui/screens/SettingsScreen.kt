package com.wallhaven.browser.ui.screens

import android.widget.Toast
import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.imageLoader
import com.wallhaven.browser.data.LocalStore
import com.wallhaven.browser.data.SOURCE_PIXIV
import com.wallhaven.browser.data.THEME_DARK
import com.wallhaven.browser.data.THEME_LIGHT
import com.wallhaven.browser.data.THEME_SYSTEM
import com.wallhaven.browser.data.UpdateChecker
import com.wallhaven.browser.ui.components.GlassSegmented
import com.wallhaven.browser.ui.components.ImmersiveTopBar
import com.wallhaven.browser.ui.components.LargeTitleHeader
import com.wallhaven.browser.ui.components.ListDivider
import com.wallhaven.browser.ui.components.ListGroup
import com.wallhaven.browser.ui.components.ListRow
import com.wallhaven.browser.ui.components.LocalPreviewSettings
import com.wallhaven.browser.ui.components.SectionCaption
import com.wallhaven.browser.ui.components.UpdateDialog
import com.wallhaven.browser.ui.components.tabBarContentPadding
import com.wallhaven.browser.ui.theme.Pal
import com.wallhaven.browser.ui.vm.AccountViewModel
import com.wallhaven.browser.ui.vm.LibraryViewModel
import com.wallhaven.browser.ui.vm.PixivAccountViewModel
import com.wallhaven.browser.ui.vm.UpdateViewModel
import com.wallhaven.browser.util.ApkInstaller
import com.wallhaven.browser.util.AppLog
import com.wallhaven.browser.util.DeviceProfile
import com.wallhaven.browser.util.openUrl

/** 作者主页：App 内所有「找作者」的入口都用它。 */
private const val AUTHOR_GITHUB = "https://github.com/Zero-zl-0"

@Composable
fun SettingsScreen(
    library: LibraryViewModel,
    account: AccountViewModel,
    pixivAccount: PixivAccountViewModel,
    source: String,
    themeMode: String,
    onThemeModeChange: (String) -> Unit,
    onOpenHistory: () -> Unit,
    onOpenLogs: () -> Unit,
    onOpenLogin: () -> Unit,
    onOpenPixivLogin: () -> Unit,
    onOpenDownloads: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var confirmLogout by remember { mutableStateOf(false) }
    var confirmPixivLogout by remember { mutableStateOf(false) }
    var showCredits by remember { mutableStateOf(false) }
    var showUpdate by remember { mutableStateOf(false) }

    val app = context.applicationContext as Application
    val updateVm: UpdateViewModel = viewModel(factory = UpdateViewModel.factory(app))

    // 从「允许安装未知应用」设置页回来时，自动继续安装
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) updateVm.refreshInstallPermission()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val configuration = LocalConfiguration.current
    val store = remember(context) { LocalStore(context) }
    val profile = remember(configuration.screenWidthDp, configuration.screenHeightDp) {
        val metrics = context.resources.displayMetrics
        DeviceProfile.fromPixels(metrics.widthPixels, metrics.heightPixels)
    }
    val scrollState = rememberScrollState()
    var topBarHeight by remember { mutableStateOf(0.dp) }
    var scrolled by remember { mutableStateOf(false) }
    LaunchedEffect(scrollState) {
        snapshotFlow { scrollState.value }.collect { scrolled = it > 6 }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(top = topBarHeight),
        ) {
            Spacer(Modifier.height(14.dp))

        SectionCaption("Wallhaven 账号")
        ListGroup(modifier = Modifier.padding(horizontal = 16.dp)) {
            if (account.loggedIn) {
                ListRow(
                    title = "已登录 wallhaven",
                    subtitle = if (account.cloudFavorites.isEmpty()) {
                        "登录有效 · 可把本地收藏同步上去"
                    } else {
                        "云端收藏 ${account.cloudFavorites.size} 张 · 可同步本地收藏"
                    },
                    value = if (account.username.isBlank()) "已登录" else "@${account.username}",
                    icon = Icons.Filled.Person,
                    iconTint = Pal.Green,
                )
                ListDivider(startPadding = 59.dp)
                ListRow(
                    title = "退出登录",
                    subtitle = "只清除本机会话，不影响网站上的收藏",
                    icon = Icons.Filled.PowerSettingsNew,
                    iconTint = Pal.Pink,
                    onClick = { confirmLogout = true },
                )
            } else {
                ListRow(
                    title = "登录 wallhaven 账号",
                    subtitle = "登录后可读取账号收藏，并把本地收藏同步上去",
                    icon = Icons.Filled.Person,
                    iconTint = Pal.Accent,
                    showChevron = true,
                    onClick = onOpenLogin,
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        SectionCaption("Pixiv 账号")
        ListGroup(modifier = Modifier.padding(horizontal = 16.dp)) {
            if (pixivAccount.loggedIn) {
                ListRow(
                    title = "已登录 pixiv",
                    subtitle = buildString {
                        if (pixivAccount.followingCount > 0 || pixivAccount.followerCount > 0) {
                            append("关注 ${pixivAccount.followingCount} · 粉丝 ${pixivAccount.followerCount} · ")
                        }
                        append("可看 R-18、关注新作、读写 P 站收藏")
                    },
                    value = if (pixivAccount.userName.isBlank()) {
                        "已登录"
                    } else {
                        "@${pixivAccount.userName}"
                    },
                    icon = Icons.Filled.Person,
                    iconTint = Pal.Purple,
                )
                ListDivider(startPadding = 59.dp)
                ListRow(
                    title = "刷新登录状态",
                    subtitle = "收藏 / R-18 不生效时点这里，把网页最新的 Cookie 同步回来并重新校验",
                    icon = Icons.Filled.Refresh,
                    iconTint = Pal.Accent,
                    onClick = {
                        pixivAccount.syncCookiesFromWebView()
                        pixivAccount.checkAgain()
                    },
                )
                ListDivider(startPadding = 59.dp)
                ListRow(
                    title = "退出 pixiv 登录",
                    subtitle = "只清除本机会话，不影响 pixiv 网站上的收藏和关注",
                    icon = Icons.Filled.PowerSettingsNew,
                    iconTint = Pal.Pink,
                    onClick = { confirmPixivLogout = true },
                )
            } else {
                ListRow(
                    title = "登录 pixiv 账号",
                    subtitle = "登录后可看 R-18、关注新作、读取和添加 P 站收藏",
                    icon = Icons.Filled.Person,
                    iconTint = Pal.Purple,
                    showChevron = true,
                    onClick = onOpenPixivLogin,
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        SectionCaption("图片源")
        ListGroup(modifier = Modifier.padding(horizontal = 16.dp)) {
            ListRow(
                title = "当前分区",
                subtitle = if (source == SOURCE_PIXIV) {
                    "榜单 / 搜索页显示 pixiv 的排行榜与搜索"
                } else {
                    "榜单 / 搜索页显示 wallhaven 的壁纸"
                },
                value = if (source == SOURCE_PIXIV) "Pixiv" else "Wallhaven",
                icon = Icons.Filled.Image,
                iconTint = Pal.Accent,
            )
            ListDivider(startPadding = 59.dp)
            InfoRow(
                icon = Icons.Filled.Wifi,
                tint = Pal.Green,
                title = "Wallhaven",
                body = "wallhaven.cc 公开 API v1：榜单、搜索、详情。需要手机网络能访问 wallhaven.cc。",
            )
            ListDivider()
            InfoRow(
                icon = Icons.Filled.Wifi,
                tint = Pal.Purple,
                title = "Pixiv",
                body = "pixiv.net 网页公共接口：日/周/月/新人/原创榜、标签搜索、多图作品逐个看、下载原图。登录后还能看 R-18（含 R-18 日/周榜）、关注新作、读写 P 站收藏；未登录只能看全年龄内容。需要手机网络能访问 pixiv.net。",
            )
            ListDivider()
            ListRow(
                title = "打开 pixiv.net 官网",
                icon = Icons.Filled.OpenInNew,
                iconTint = Pal.Purple,
                showChevron = true,
                onClick = { openUrl(context, "https://www.pixiv.net") },
            )
        }

        Spacer(Modifier.height(16.dp))
        SectionCaption("外观")
        ListGroup(modifier = Modifier.padding(horizontal = 16.dp)) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp)) {
                Text(
                    text = "深浅色",
                    style = MaterialTheme.typography.titleSmall,
                    color = Pal.Label,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = when (themeMode) {
                        THEME_LIGHT -> "固定浅色，不跟随系统"
                        THEME_DARK -> "固定深色，不跟随系统"
                        else -> "跟着系统的深浅色自动切换"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = Pal.LabelTertiary,
                )
                Spacer(Modifier.height(10.dp))
                GlassSegmented(
                    options = listOf("跟随系统", "浅色", "深色"),
                    selectedIndex = when (themeMode) {
                        THEME_LIGHT -> 1
                        THEME_DARK -> 2
                        else -> 0
                    },
                    onSelect = { index ->
                        onThemeModeChange(
                            when (index) {
                                1 -> THEME_LIGHT
                                2 -> THEME_DARK
                                else -> THEME_SYSTEM
                            },
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    height = 36.dp,
                    fontSize = 12.5.sp,
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        SectionCaption("显示")
        ListGroup(modifier = Modifier.padding(horizontal = 16.dp)) {
            ListRow(
                title = "本机屏幕比例",
                subtitle = if (store.matchDeviceRatio) {
                    if (profile.isPortrait) "首页优先展示竖屏壁纸（更贴合手机屏幕）" else "首页优先展示横屏壁纸"
                } else {
                    "适配已关闭，首页显示全部比例"
                },
                value = profile.label,
                icon = Icons.Filled.Smartphone,
                iconTint = Pal.Green,
            )
            ListDivider(startPadding = 59.dp)
            val previewSettings = LocalPreviewSettings.current
            val fullPreview = previewSettings?.fullPreview ?: true
            ListRow(
                title = "卡片显示完整壁纸",
                subtitle = if (fullPreview) {
                    "按壁纸原比例显示（竖图不会被裁，但预览清晰度略低）"
                } else {
                    "用 16:9 缩略图填满卡片（更清晰，但竖图会被裁切）"
                },
                icon = Icons.Filled.AspectRatio,
                iconTint = Pal.Purple,
                trailing = {
                    Switch(
                        checked = fullPreview,
                        onCheckedChange = { previewSettings?.updateFullPreview(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = Pal.Accent,
                            uncheckedThumbColor = Color(0xFF8E8E93),
                            uncheckedTrackColor = Pal.SwitchTrack,
                        ),
                    )
                },
            )
        }

        Spacer(Modifier.height(16.dp))
        SectionCaption("图库")
        ListGroup(modifier = Modifier.padding(horizontal = 16.dp)) {
            ListRow(
                title = "浏览历史",
                value = "${library.history.size} 条",
                icon = Icons.Filled.History,
                iconTint = Pal.Orange,
                showChevron = true,
                onClick = onOpenHistory,
            )
            ListDivider(startPadding = 59.dp)
            ListRow(
                title = "已下载图片",
                subtitle = "相册 / Pictures / Wallhaven 与 Pictures / Pixiv，可查看和删除",
                icon = Icons.Filled.Image,
                iconTint = Pal.Accent,
                showChevron = true,
                onClick = onOpenDownloads,
            )
            ListDivider(startPadding = 59.dp)
            ListRow(
                title = "清空收藏",
                value = "${library.favorites.size} 张",
                icon = Icons.Filled.DeleteForever,
                iconTint = Pal.Pink,
                onClick = { library.clearFavorites() },
            )
            ListDivider(startPadding = 59.dp)
            ListRow(
                title = "清空浏览历史",
                value = "${library.history.size} 条",
                icon = Icons.Filled.DeleteForever,
                iconTint = Pal.Pink,
                onClick = { library.clearHistory() },
            )
        }

        Spacer(Modifier.height(16.dp))
        SectionCaption("存储与网络")
        ListGroup(modifier = Modifier.padding(horizontal = 16.dp)) {
            ListRow(
                title = "下载保存位置",
                subtitle = "相册 / Pictures / Wallhaven（墙纸）、Pictures / Pixiv（插画）",
                icon = Icons.Filled.Folder,
                iconTint = Pal.Accent,
            )
            ListDivider(startPadding = 59.dp)
            ListRow(
                title = "清理图片缓存",
                subtitle = "释放占用的存储空间",
                icon = Icons.Filled.Image,
                iconTint = Pal.Green,
                onClick = {
                    context.imageLoader.memoryCache?.clear()
                    context.imageLoader.diskCache?.clear()
                    Toast.makeText(context, "图片缓存已清理", Toast.LENGTH_SHORT).show()
                },
            )
            ListDivider(startPadding = 59.dp)
            ListRow(
                title = "打开 wallhaven.cc 官网",
                icon = Icons.Filled.OpenInNew,
                iconTint = Pal.Purple,
                showChevron = true,
                onClick = { openUrl(context, "https://wallhaven.cc") },
            )
        }

        Spacer(Modifier.height(16.dp))
        SectionCaption("诊断")
        ListGroup(modifier = Modifier.padding(horizontal = 16.dp)) {
            ListRow(
                title = "运行日志",
                subtitle = "记录网络请求、下载和错误，反馈问题用",
                value = "${AppLog.entries.size} 条",
                icon = Icons.Filled.BugReport,
                iconTint = Pal.Purple,
                showChevron = true,
                onClick = onOpenLogs,
            )
            ListDivider(startPadding = 59.dp)
            ListRow(
                title = "复制诊断信息",
                subtitle = "版本、系统、设备、屏幕尺寸",
                icon = Icons.Filled.ContentCopy,
                iconTint = Pal.Accent,
                onClick = {
                    clipboard.setText(AnnotatedString(AppLog.diagnostic(context)))
                    Toast.makeText(context, "诊断信息已复制", Toast.LENGTH_SHORT).show()
                },
            )
        }

        Spacer(Modifier.height(16.dp))
        SectionCaption("关于作者")
        ListGroup(modifier = Modifier.padding(horizontal = 16.dp)) {
            ListRow(
                title = "作者",
                subtitle = "独立开发者 · 业余时间写的第三方客户端",
                value = "Zero-zl-0",
                icon = Icons.Filled.Person,
                iconTint = Pal.Green,
            )
            ListDivider(startPadding = 59.dp)
            ListRow(
                title = "GitHub 主页",
                subtitle = "github.com/Zero-zl-0",
                icon = Icons.Filled.Code,
                iconTint = Pal.Purple,
                showChevron = true,
                onClick = { openUrl(context, AUTHOR_GITHUB) },
            )
            ListDivider(startPadding = 59.dp)
            InfoRow(
                icon = Icons.Filled.BugReport,
                tint = Pal.Orange,
                title = "遇到问题怎么反馈",
                body = "点上面的 GitHub 主页找到作者，把问题描述加上「运行日志」里的诊断信息一起发过去，定位会快很多。功能建议同样欢迎。",
            )
        }

        Spacer(Modifier.height(16.dp))
        SectionCaption("关于")
        ListGroup(modifier = Modifier.padding(horizontal = 16.dp)) {
            InfoRow(
                icon = Icons.Filled.Wifi,
                tint = Pal.Accent,
                title = "网络",
                body = "本 App 直连 wallhaven.cc 与 pixiv.net 的公开接口，不经过任何中转服务器。如果一直提示连不上，请先在手机上打开 VPN 或代理，再点页面右上角的刷新按钮。",
            )
            ListDivider()
            InfoRow(
                icon = Icons.Filled.Info,
                tint = Pal.LabelSecondary,
                title = "内容与版权",
                body = "个人使用的第三方客户端，与 wallhaven.cc、pixiv 官方无关。图片版权归原作者，下载后请仅作个人欣赏 / 桌面使用，不要商用或二次传播。",
            )
            ListDivider()
            InfoRow(
                icon = Icons.Filled.Info,
                tint = Pal.LabelSecondary,
                title = "版本",
                body = "Wallhaven & Pixiv 图片浏览器 v${updateVm.currentVersion}\n作者：Zero-zl-0（github.com/Zero-zl-0）\n数据来源：wallhaven.cc API v1、pixiv.net 公开接口\n收藏与历史保存在本机，卸载即删除。",
            )
            ListDivider()
            ListRow(
                title = "检查更新",
                subtitle = "当前 v${updateVm.currentVersion} · 从 GitHub 获取最新版",
                icon = Icons.Filled.Refresh,
                iconTint = Pal.Accent,
                showChevron = true,
                onClick = {
                    showUpdate = true
                    updateVm.check()
                },
            )
            ListDivider()
            ListRow(
                title = "开源组件与致谢",
                subtitle = "Kotlin、Compose、OkHttp、Coil、Haze 等",
                icon = Icons.Filled.Code,
                iconTint = Pal.Accent,
                showChevron = true,
                onClick = { showCredits = true },
            )
        }

        Spacer(Modifier.height(22.dp))
        Text(
            text = "Made by Zero-zl-0 · 非官方客户端 · 仅供个人使用",
            style = MaterialTheme.typography.labelSmall,
            color = Pal.LabelTertiary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(tabBarContentPadding()))
        }

        ImmersiveTopBar(
            scrolled = scrolled,
            onHeightChange = { topBarHeight = it },
        ) {
            LargeTitleHeader(
                title = "设置",
                subtitle = "所有数据都留在本机，不收集、不上传",
                compact = scrolled,
            )
            Spacer(Modifier.height(8.dp))
        }
    }

    if (showUpdate) {
        UpdateDialog(
            state = updateVm.state,
            currentVersion = updateVm.currentVersion,
            needsInstallPermission = updateVm.needsInstallPermission,
            onDownload = { updateVm.download() },
            onInstall = { updateVm.installNow() },
            onOpenRelease = { url -> openUrl(context, url) },
            onOpenGithub = { openUrl(context, UpdateChecker.REPO_URL + "/releases") },
            onOpenSettings = { ApkInstaller.openInstallPermissionSettings(context) },
            onRetry = { updateVm.check() },
            onDismiss = {
                showUpdate = false
                updateVm.reset()
            },
        )
    }

    if (showCredits) {
        AlertDialog(
            onDismissRequest = { showCredits = false },
            containerColor = Pal.SurfaceAlt,
            titleContentColor = Pal.Label,
            textContentColor = Pal.LabelSecondary,
            title = { Text("开源组件与致谢") },
            text = {
                Text(
                    text = "界面与逻辑：Kotlin + Jetpack Compose\n" +
                        "网络：OkHttp 4\n" +
                        "图片：Coil 2\n" +
                        "JSON：kotlinx.serialization\n" +
                        "毛玻璃：Haze\n\n" +
                        "数据来源：wallhaven.cc 公开 API v1、pixiv.net 公开接口。\n" +
                        "图片与标签版权归原作者，本 App 仅作个人浏览使用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = Pal.LabelSecondary,
                )
            },
            confirmButton = {
                TextButton(onClick = { showCredits = false }) {
                    Text("知道了", color = Pal.Accent, fontWeight = FontWeight.SemiBold)
                }
            },
        )
    }

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            containerColor = Pal.SurfaceAlt,
            titleContentColor = Pal.Label,
            textContentColor = Pal.LabelSecondary,
            title = { Text("退出登录？") },
            text = { Text("会清除本机保存的会话和 API key，网站上的收藏不受影响。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmLogout = false
                        account.logout()
                    },
                ) {
                    Text("退出", color = Pal.Pink, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmLogout = false }) {
                    Text("取消", color = Pal.LabelSecondary)
                }
            },
        )
    }

    if (confirmPixivLogout) {
        AlertDialog(
            onDismissRequest = { confirmPixivLogout = false },
            containerColor = Pal.SurfaceAlt,
            titleContentColor = Pal.Label,
            textContentColor = Pal.LabelSecondary,
            title = { Text("退出 pixiv 登录？") },
            text = { Text("会清除本机保存的 pixiv 会话 Cookie，网站上的收藏和关注都不受影响。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmPixivLogout = false
                        pixivAccount.logout()
                    },
                ) {
                    Text("退出", color = Pal.Pink, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmPixivLogout = false }) {
                    Text("取消", color = Pal.LabelSecondary)
                }
            },
        )
    }
}

@Composable
private fun InfoRow(icon: ImageVector, tint: Color, title: String, body: String) {
    Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp)) {
        androidx.compose.foundation.layout.Box(
            modifier = Modifier
                .size(30.dp)
                .padding(top = 1.dp),
            contentAlignment = Alignment.TopStart,
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        }
        androidx.compose.foundation.layout.Spacer(Modifier.width(12.dp))
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = Pal.Label,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = Pal.LabelSecondary,
                lineHeight = 19.sp,
            )
        }
    }
}
