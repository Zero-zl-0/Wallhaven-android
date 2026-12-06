package com.wallhaven.browser.ui.screens

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.wallhaven.browser.data.SOURCE_PIXIV
import com.wallhaven.browser.data.Wallpaper
import com.wallhaven.browser.ui.components.FeedGrid
import com.wallhaven.browser.ui.components.LargeTitleHeader
import com.wallhaven.browser.ui.components.PillChip
import com.wallhaven.browser.ui.components.SearchField
import com.wallhaven.browser.ui.components.SourceSwitch
import com.wallhaven.browser.ui.components.tabBarContentPadding
import com.wallhaven.browser.ui.theme.Pal
import com.wallhaven.browser.ui.vm.LibraryViewModel
import com.wallhaven.browser.ui.vm.PixivAccountViewModel
import com.wallhaven.browser.ui.vm.PixivSearchViewModel

private val pixivOrderOptions = listOf(
    "date_d" to "最新",
    "popular_d" to "热门",
)

/**
 * pixiv 搜索：关键词或标签都行，结果里会带出 pixiv 的关联标签，点一下接着搜。
 * 未登录只能读到全年龄作品（pixiv 的限制级内容需要登录，本 App 暂不支持）。
 */
@Composable
fun PixivSearchScreen(
    library: LibraryViewModel,
    pixivAccount: PixivAccountViewModel,
    onSourceChange: (String) -> Unit,
    onOpenPixivLogin: () -> Unit,
    onOpenWallpaper: (Wallpaper) -> Unit,
    modifier: Modifier = Modifier,
    initialQuery: String = "",
) {
    val context = LocalContext.current
    val app = context.applicationContext as Application
    val loggedIn = pixivAccount.loggedIn
    val vm: PixivSearchViewModel = viewModel(
        key = "pixiv-search",
        factory = PixivSearchViewModel.factory(app),
    )
    val focusManager = LocalFocusManager.current
    var text by rememberSaveable { mutableStateOf(vm.query) }
    var initialQueryApplied by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(loggedIn) {
        // 退出登录后自动关掉 R-18，避免一直报「需要登录」
        if (!loggedIn && vm.r18) vm.updateR18(false)
    }

    LaunchedEffect(initialQuery) {
        // 只处理一次：从详情页返回 / 来回切来源时不要重复提交，否则列表会被清空
        if (initialQuery.isNotBlank() && !initialQueryApplied) {
            initialQueryApplied = true
            text = initialQuery
            if (vm.query != initialQuery) vm.submit(initialQuery)
        }
    }

    Column(modifier = modifier.fillMaxSize().statusBarsPadding()) {
        LargeTitleHeader(
            title = "搜索",
            subtitle = if (vm.total > 0) {
                "pixiv 找到 ${vm.total} 件作品"
            } else {
                "pixiv 的标签 / 关键词，仅全年龄"
            },
        )
        Spacer(Modifier.height(12.dp))
        SourceSwitch(source = SOURCE_PIXIV, onSourceChange = onSourceChange)
        Spacer(Modifier.height(10.dp))
        SearchField(
            value = text,
            onValueChange = { newValue ->
                val hadQuery = text.isNotBlank()
                text = newValue
                if (hadQuery && newValue.isBlank() && vm.query.isNotBlank()) {
                    focusManager.clearFocus()
                    vm.submit("")
                }
            },
            onSearch = {
                focusManager.clearFocus()
                vm.submit(text)
            },
            placeholder = "搜索 pixiv 标签，例如 初音ミク",
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
        )
        Spacer(Modifier.height(10.dp))

        if (vm.searchHistory.isNotEmpty() && text.isBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "最近",
                    style = MaterialTheme.typography.labelSmall,
                    color = Pal.LabelTertiary,
                )
                vm.searchHistory.take(8).forEach { keyword ->
                    PillChip(
                        text = keyword,
                        selected = false,
                        onClick = {
                            text = keyword
                            focusManager.clearFocus()
                            vm.submit(keyword)
                        },
                        leadingIcon = Icons.Filled.History,
                    )
                }
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(Pal.ChipBackground)
                        .clickable { vm.clearSearchHistory() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "清空搜索历史",
                        tint = Pal.LabelSecondary,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            pixivOrderOptions.forEach { (key, label) ->
                PillChip(
                    text = label,
                    selected = vm.order == key,
                    onClick = { vm.updateOrder(key) },
                )
            }
            if (loggedIn) {
                PillChip(
                    text = "R-18",
                    selected = vm.r18,
                    onClick = { vm.updateR18(!vm.r18) },
                )
            } else {
                PillChip(
                    text = "登录看 R-18",
                    selected = false,
                    onClick = onOpenPixivLogin,
                )
            }
            Text(
                text = "标签全匹配",
                style = MaterialTheme.typography.labelSmall,
                color = Pal.LabelTertiary,
            )
        }

        if (vm.relatedTags.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "关联标签",
                    style = MaterialTheme.typography.labelSmall,
                    color = Pal.LabelTertiary,
                )
                vm.relatedTags.take(10).forEach { (tag, display) ->
                    PillChip(
                        text = "#$display",
                        selected = false,
                        onClick = {
                            text = tag
                            focusManager.clearFocus()
                            vm.submit(tag)
                        },
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))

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
            emptyText = if (vm.query.isBlank()) {
                "输入关键词或标签开始搜索\n例如 初音ミク、ブルーアーカイブ、風景"
            } else {
                "没有搜到「${vm.query}」的作品\n换个关键词，或检查网络（pixiv.net 需要 VPN / 代理）"
            },
        )
    }
}
