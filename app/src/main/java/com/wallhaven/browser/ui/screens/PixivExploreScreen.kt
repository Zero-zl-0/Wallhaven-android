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
import com.wallhaven.browser.ui.vm.PixivRank
import com.wallhaven.browser.ui.vm.PixivRankViewModel

/**
 * pixiv 分区：只用不需要登录的公开排行榜（日/周/月/新人/原创）。
 * 每个榜单最多 500 名，滑到底自动加载下一页。
 */
@Composable
fun PixivExploreScreen(
    library: LibraryViewModel,
    onSourceChange: (String) -> Unit,
    onOpenWallpaper: (Wallpaper) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val app = context.applicationContext as Application
    var rank by rememberSaveable { mutableStateOf(PixivRank.Daily) }
    val vm: PixivRankViewModel = viewModel(
        key = "pixiv-rank-${rank.name}",
        factory = PixivRankViewModel.factory(app, rank),
    )

    Column(modifier = modifier.fillMaxSize().statusBarsPadding()) {
        LargeTitleHeader(
            title = rank.title,
            subtitle = buildString {
                if (vm.total > 0) {
                    append("pixiv 榜单 · 已加载 ${vm.items.size} / ${vm.total} 名")
                } else {
                    append("pixiv.net 插画排行")
                }
                append(" · 仅全年龄")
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
            PixivRank.entries.forEach { entry ->
                PillChip(
                    text = entry.title,
                    selected = entry == rank,
                    onClick = { if (entry != rank) rank = entry },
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
            emptyText = "这个榜单暂时没有可显示的作品\npixiv.net 需要 VPN / 代理才能访问，检查网络后点右上角刷新",
        )
    }
}
