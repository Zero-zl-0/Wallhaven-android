package com.wallhaven.browser.ui.screens

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.wallhaven.browser.data.LocalStore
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
import com.wallhaven.browser.ui.vm.FeedKind
import com.wallhaven.browser.ui.vm.FeedViewModel
import com.wallhaven.browser.ui.vm.LibraryViewModel
import com.wallhaven.browser.ui.vm.PixivAccountViewModel
import com.wallhaven.browser.util.DeviceProfile

@Composable
fun ExploreScreen(
    library: LibraryViewModel,
    pixivAccount: PixivAccountViewModel,
    source: String,
    onSourceChange: (String) -> Unit,
    onOpenPixivLogin: () -> Unit,
    onOpenWallpaper: (Wallpaper) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (source == SOURCE_PIXIV) {
        PixivExploreScreen(
            library = library,
            pixivAccount = pixivAccount,
            onSourceChange = onSourceChange,
            onOpenPixivLogin = onOpenPixivLogin,
            onOpenWallpaper = onOpenWallpaper,
            modifier = modifier,
        )
        return
    }
    val context = LocalContext.current
    val app = context.applicationContext as Application
    val configuration = LocalConfiguration.current
    val profile = remember(configuration.screenWidthDp, configuration.screenHeightDp) {
        val metrics = context.resources.displayMetrics
        DeviceProfile.fromPixels(metrics.widthPixels, metrics.heightPixels)
    }
    val store = remember(app) { LocalStore(app) }
    var kind by rememberSaveable { mutableStateOf(FeedKind.Top) }

    val vm: FeedViewModel = viewModel(
        key = "feed-${kind.name}-${if (profile.isPortrait) "p" else "l"}",
        factory = FeedViewModel.factory(
            app = app,
            kind = kind,
            deviceAspect = profile.aspect,
            matchDeviceInitially = store.matchDeviceRatio,
            store = store,
        ),
    )

    // 顶部标题条的高度要量出来：卡片从它下面开始排，往上滚时再钻到它下面透出来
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
            emptyText = "这个榜单据暂时没有适配 ${profile.label} 的壁纸\n点上面的「全部比例」看看全部内容",
        )

        ImmersiveTopBar(
            scrolled = scrolled,
            onHeightChange = { topBarHeight = it },
        ) {
            LargeTitleHeader(
                title = kind.title,
                compact = scrolled,
                subtitle = buildString {
                    if (vm.total > 0) {
                        append("已加载 ${vm.items.size} / ${vm.total}")
                    } else {
                        append("wallhaven.cc")
                    }
                    if (vm.matchDevice) append(" · 适配中")
                },
                actions = {
                    SourceSegmented(
                        source = source,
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
                PillChip(
                    text = if (vm.matchDevice) "适配本机 ${profile.label}" else "全部比例",
                    selected = vm.matchDevice,
                    onClick = { vm.toggleMatchDevice() },
                    leadingIcon = Icons.Filled.Smartphone,
                    solid = scrolled,
                )
                FeedKind.entries.forEach { entry ->
                    PillChip(
                        text = entry.title,
                        selected = entry == kind,
                        onClick = { kind = entry },
                        solid = scrolled,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
