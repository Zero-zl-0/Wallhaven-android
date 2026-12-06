package com.wallhaven.browser.ui.screens

import android.app.Application
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.wallhaven.browser.data.SOURCE_PIXIV
import com.wallhaven.browser.data.Wallpaper
import com.wallhaven.browser.ui.components.FeedGrid
import com.wallhaven.browser.ui.components.GlassIconButton
import com.wallhaven.browser.ui.components.LargeTitleHeader
import com.wallhaven.browser.ui.components.PillChip
import com.wallhaven.browser.ui.components.SourceSwitch
import com.wallhaven.browser.ui.components.tabBarContentPadding
import com.wallhaven.browser.ui.vm.LibraryViewModel
import com.wallhaven.browser.ui.vm.PixivAccountViewModel
import com.wallhaven.browser.ui.vm.PixivRank
import com.wallhaven.browser.ui.vm.PixivRankViewModel

/**
 * pixiv 分区：不登录也能看日/周/月/新人/原创榜；
 * 登录后多出「关注」和 R-18 日/周榜。
 */
@Composable
fun PixivExploreScreen(
    library: LibraryViewModel,
    pixivAccount: PixivAccountViewModel,
    onSourceChange: (String) -> Unit,
    onOpenPixivLogin: () -> Unit,
    onOpenWallpaper: (Wallpaper) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val app = context.applicationContext as Application
    val loggedIn = pixivAccount.loggedIn
    var rank by rememberSaveable { mutableStateOf(PixivRank.Daily) }
    LaunchedEffect(loggedIn) {
        // 退出登录后，停留在需要登录的榜单上会一直报错，自动回到日榜
        if (!loggedIn && rank.requiresLogin) rank = PixivRank.Daily
    }
    val vm: PixivRankViewModel = viewModel(
        key = "pixiv-rank-${rank.name}",
        factory = PixivRankViewModel.factory(app, rank),
    )

    Column(modifier = modifier.fillMaxSize().statusBarsPadding()) {
        LargeTitleHeader(
            title = rank.title,
            subtitle = buildString {
                when {
                    rank == PixivRank.Following ->
                        append("关注画师的新作 · 已加载 ${vm.items.size} 张")
                    vm.total > 0 -> append("pixiv 榜单 · 已加载 ${vm.items.size} / ${vm.total} 名")
                    else -> append("pixiv.net 插画排行")
                }
                when {
                    rank == PixivRank.Following -> Unit
                    rank.r18 -> append(" · R-18")
                    loggedIn -> append(
                        " · 已登录" + pixivAccount.userName.takeIf { it.isNotBlank() }?.let { " @$it" }.orEmpty(),
                    )
                    else -> append(" · 仅全年龄")
                }
            },
            actions = {
                GlassIconButton(
                    icon = Icons.Filled.Refresh,
                    contentDescription = "刷新",
                    onClick = { vm.refresh() },
                )
            },
        )
        Spacer(Modifier.height(12.dp))
        SourceSwitch(
            source = SOURCE_PIXIV,
            onSourceChange = onSourceChange,
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PixivRank.entries
                .filter { loggedIn || !it.requiresLogin }
                .forEach { entry ->
                    PillChip(
                        text = entry.title,
                        selected = entry == rank,
                        onClick = { if (entry != rank) rank = entry },
                    )
                }
            if (!loggedIn) {
                PillChip(
                    text = "登录 pixiv 看关注 / R-18",
                    selected = false,
                    onClick = onOpenPixivLogin,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        FeedGrid(
            items = vm.items,
            isLoading = vm.isLoading,
            error = vm.error,
            favoriteIds = library.favoriteIds,
            onItemClick = { onOpenWallpaper(it) },
            onToggleFavorite = { library.toggleFavorite(it) },
            onRetry = { vm.retry() },
            onLoadMore = { vm.loadMore() },
            contentBottomPadding = tabBarContentPadding(),
            modifier = Modifier.weight(1f),
            initialIndex = vm.savedScrollIndex,
            initialOffset = vm.savedScrollOffset,
            onScrollChanged = { index, offset -> vm.rememberScroll(index, offset) },
            emptyText = when {
                rank == PixivRank.Following ->
                    "关注列表暂时没有新作\n去 pixiv 关注一些画师，再回来点右上角刷新"
                rank.r18 ->
                    "这个 R-18 榜单暂时没有内容\n确认 pixiv 账号设置里允许显示 R-18，并检查网络 / 代理"
                else ->
                    "这个榜单暂时没有可显示的作品\npixiv.net 需要 VPN / 代理才能访问，检查网络后点右上角刷新"
            },
        )
    }
}
