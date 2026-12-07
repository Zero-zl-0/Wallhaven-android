package com.wallhaven.browser.ui.screens

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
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
import com.wallhaven.browser.ui.components.ChipRow
import com.wallhaven.browser.ui.components.FeedGrid
import com.wallhaven.browser.ui.components.GlassIconButton
import com.wallhaven.browser.ui.components.ImmersiveTopBar
import com.wallhaven.browser.ui.components.LargeTitleHeader
import com.wallhaven.browser.ui.components.PillChip
import com.wallhaven.browser.ui.components.SourceSegmented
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

    var topBarHeight by remember { mutableStateOf(0.dp) }
    var scrolled by remember { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxSize()) {
        FeedGrid(
            items = vm.items,
            isLoading = vm.isLoading,
            error = vm.error,
            favoriteIds = library.favoriteIds,
            onItemClick = { onOpenWallpaper(it) },
            onToggleFavorite = { library.toggleFavorite(it) },
            onRetry = { vm.retry() },
            onLoadMore = { vm.loadMore() },
            contentTopPadding = topBarHeight + 6.dp,
            contentBottomPadding = tabBarContentPadding(),
            modifier = Modifier.fillMaxSize(),
            initialIndex = vm.savedScrollIndex,
            initialOffset = vm.savedScrollOffset,
            onScrollChanged = { index, offset -> vm.rememberScroll(index, offset) },
            onScrolledChange = { scrolled = it },
            emptyText = when {
                rank == PixivRank.Following ->
                    "关注列表暂时没有新作\n去 pixiv 关注一些画师，再回来点右上角刷新"
                rank.r18 ->
                    "这个 R-18 榜单暂时没有内容\n确认 pixiv 账号设置里允许显示 R-18，并检查网络 / 代理"
                else ->
                    "这个榜单暂时没有可显示的作品\npixiv.net 需要 VPN / 代理才能访问，检查网络后点右上角刷新"
            },
        )

        ImmersiveTopBar(
            scrolled = scrolled,
            onHeightChange = { topBarHeight = it },
        ) {
            LargeTitleHeader(
                title = rank.title,
                compact = scrolled,
                subtitle = buildString {
                    when {
                        rank == PixivRank.Following ->
                            append("关注画师的新作 · 已加载 ${vm.items.size}")
                        vm.total > 0 -> append("已加载 ${vm.items.size} / ${vm.total}")
                        else -> append("pixiv.net 插画排行")
                    }
                    when {
                        rank == PixivRank.Following -> Unit
                        rank.r18 -> append(" · R-18")
                        loggedIn -> append(" · 已登录")
                        else -> append(" · 仅全年龄")
                    }
                },
                actions = {
                    SourceSegmented(
                        source = SOURCE_PIXIV,
                        onSourceChange = onSourceChange,
                        solid = scrolled,
                    )
                    GlassIconButton(
                        icon = Icons.Filled.Refresh,
                        contentDescription = "刷新",
                        onClick = { vm.refresh() },
                        size = 38.dp,
                    )
                },
            )
            Spacer(Modifier.height(10.dp))
            ChipRow {
                PixivRank.entries
                    .filter { loggedIn || !it.requiresLogin }
                    .forEach { entry ->
                        PillChip(
                            text = entry.title,
                            selected = entry == rank,
                            onClick = { if (entry != rank) rank = entry },
                            solid = scrolled,
                        )
                    }
                if (!loggedIn) {
                    PillChip(
                        text = "登录 pixiv 看关注 / R-18",
                        selected = false,
                        onClick = onOpenPixivLogin,
                        solid = scrolled,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
