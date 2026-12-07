package com.wallhaven.browser.ui.screens

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.wallhaven.browser.data.SOURCE_PIXIV
import com.wallhaven.browser.data.Wallpaper
import com.wallhaven.browser.ui.components.ChipRow
import com.wallhaven.browser.ui.components.FeedGrid
import com.wallhaven.browser.ui.components.GlassSegmented
import com.wallhaven.browser.ui.components.ImmersiveTopBar
import com.wallhaven.browser.ui.components.LargeTitleHeader
import com.wallhaven.browser.ui.components.PillChip
import com.wallhaven.browser.ui.components.SearchField
import com.wallhaven.browser.ui.components.ScrollToTopButton
import com.wallhaven.browser.ui.components.SourceSegmented
import com.wallhaven.browser.ui.components.tabBarContentPadding
import com.wallhaven.browser.ui.theme.Pal
import com.wallhaven.browser.ui.vm.LibraryViewModel
import com.wallhaven.browser.ui.vm.PixivAccountViewModel
import com.wallhaven.browser.ui.vm.PixivSearchViewModel
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private val pixivSearchModes = listOf("keyword", "artworkId", "userId")
private val pixivSearchModeLabels = listOf("关键词", "作品 ID", "作者 ID")
private val pixivCategoryOptions = listOf("all" to "全部", "illust" to "插画", "manga" to "漫画")
private val pixivOrderOptions = listOf("date_d" to "最新", "popular_d" to "热门")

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
            if (vm.query != initialQuery || vm.searchMode != "keyword") vm.submit(initialQuery, "keyword")
        }
    }

    var topBarHeight by remember { mutableStateOf(0.dp) }
    var scrolled by remember { mutableStateOf(false) }
    // 只滚了一点点先不弹「回到顶部」，滚过半屏左右再出现，免得手一滑它就冒出来
    var deepScrolled by remember { mutableStateOf(false) }
    var gridState by remember { mutableStateOf<LazyStaggeredGridState?>(null) }
    val scope = rememberCoroutineScope()

    // 搜索框和下面那排按钮跟着结果卡片一起滚走，滚下去后右下角会出现「回到顶部」
    val searchHeader: @Composable () -> Unit = {
        Column(modifier = Modifier.padding(bottom = 6.dp)) {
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
                placeholder = when (vm.searchMode) {
                    "artworkId" -> "输入作品 ID 或 pixiv.net/artworks/…"
                    "userId" -> "输入作者 ID 或 pixiv.net/users/…"
                    else -> "搜索 pixiv 标签，例如 初音ミク"
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GlassSegmented(
                    options = pixivSearchModeLabels,
                    selectedIndex = pixivSearchModes.indexOf(vm.searchMode).coerceAtLeast(0),
                    onSelect = { index -> vm.updateSearchMode(pixivSearchModes[index]) },
                    modifier = Modifier.weight(1f),
                    height = 34.dp,
                    fontSize = 12.sp,
                    solid = scrolled,
                )
                PillChip(
                    text = "R-18",
                    selected = loggedIn && vm.r18,
                    onClick = { if (loggedIn) vm.updateR18(!vm.r18) else onOpenPixivLogin() },
                    solid = scrolled,
                )
            }
            Spacer(Modifier.height(8.dp))
            ChipRow(horizontalPadding = 4.dp) {
                val hasHistory = vm.searchHistory.isNotEmpty() && text.isBlank()
                if (hasHistory) {
                    Text(
                        text = "最近",
                        style = MaterialTheme.typography.labelSmall,
                        color = Pal.LabelTertiary,
                    )
                    vm.searchHistory.take(5).forEach { keyword ->
                        PillChip(
                            text = keyword,
                            selected = false,
                            onClick = {
                                text = keyword
                                focusManager.clearFocus()
                                vm.submit(keyword)
                            },
                            solid = scrolled,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(if (scrolled) Pal.Surface.copy(alpha = 0.93f) else Pal.ChipBackground)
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
                if (vm.searchMode != "artworkId") {
                    if (hasHistory) {
                        Box(
                            Modifier
                                .size(width = 0.7.dp, height = 16.dp)
                                .background(Pal.Hairline),
                        )
                        Text(
                            text = "分类",
                            style = MaterialTheme.typography.labelSmall,
                            color = Pal.LabelTertiary,
                        )
                    }
                    pixivCategoryOptions.forEach { (value, label) ->
                        PillChip(
                            text = label,
                            selected = vm.category == value,
                            onClick = { vm.updateCategory(value) },
                            solid = scrolled,
                        )
                    }
                }
                if (vm.searchMode == "keyword") {
                    Box(
                        Modifier
                            .size(width = 0.7.dp, height = 16.dp)
                            .background(Pal.Hairline),
                    )
                    if (hasHistory) {
                        Text(
                            text = "排序",
                            style = MaterialTheme.typography.labelSmall,
                            color = Pal.LabelTertiary,
                        )
                    }
                    pixivOrderOptions.forEach { (value, label) ->
                        PillChip(
                            text = label,
                            selected = vm.order == value,
                            onClick = { vm.updateOrder(value) },
                            solid = scrolled,
                        )
                    }
                }
            }
            if (vm.searchMode == "keyword" && vm.relatedTags.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                ChipRow(horizontalPadding = 4.dp) {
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
                            solid = scrolled,
                        )
                    }
                }
            }
            vm.authorProfile?.let { profile ->
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Pal.Surface.copy(alpha = 0.92f))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (profile.avatarUrl.isNotBlank()) {
                        AsyncImage(
                            model = profile.avatarUrl,
                            contentDescription = "${profile.name}头像",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = profile.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = Pal.Label,
                        )
                        Text(
                            text = "作者 ID ${profile.userId} · 关注 ${profile.following} · 粉丝 ${profile.followers}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Pal.LabelSecondary,
                        )
                        val bio = profile.comment.replace(Regex("<[^>]+>"), " ")
                            .replace(Regex("\\s+"), " ")
                            .trim()
                        if (bio.isNotBlank()) {
                            Text(
                                text = bio,
                                style = MaterialTheme.typography.bodySmall,
                                color = Pal.LabelTertiary,
                                maxLines = 2,
                            )
                        }
                    }
                }
            }
        }
    }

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
            onScrollChanged = { index, offset ->
                vm.rememberScroll(index, offset)
                deepScrolled = index > 0 || offset > 500
            },
            onScrolledChange = { scrolled = it },
            onReady = { gridState = it },
            header = searchHeader,
            emptyText = when {
                vm.query.isBlank() -> when (vm.searchMode) {
                    "artworkId" -> "输入作品 ID 查找 Pixiv 作品\n例如 151375439"
                    "userId" -> "输入作者 ID 查看作者资料和作品\n例如 121051505"
                    else -> "输入关键词或标签开始搜索\n例如 初音ミク、ブルーアーカイブ、風景"
                }
                vm.searchMode == "artworkId" -> "没有找到作品「${vm.query}」\n检查作品 ID，或确认作品仍可访问"
                vm.searchMode == "userId" && vm.authorProfile != null -> "作者资料已找到，但当前分类没有公开作品"
                vm.searchMode == "userId" -> "没有找到作者「${vm.query}」\n检查作者 ID，或确认作者有公开作品"
                else -> "没有搜到「${vm.query}」的作品\n换个关键词，或检查网络（pixiv.net 需要 VPN / 代理）"
            },
        )

        ScrollToTopButton(
            visible = deepScrolled,
            onClick = {
                scope.launch { gridState?.animateScrollToItem(0) }
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 18.dp, bottom = tabBarContentPadding() + 6.dp),
        )

        ImmersiveTopBar(
            scrolled = scrolled,
            onHeightChange = { topBarHeight = it },
        ) {
            LargeTitleHeader(
                title = "搜索",
                compact = scrolled,
                subtitle = when {
                    vm.searchMode == "userId" && vm.authorProfile != null ->
                        "${vm.authorProfile?.name} · ${vm.total} 件作品"
                    vm.total > 0 -> "pixiv 找到 ${vm.total} 件作品"
                    else -> "pixiv 插画、漫画、作品 ID 与作者 ID"
                },
                actions = {
                    SourceSegmented(
                        source = SOURCE_PIXIV,
                        onSourceChange = onSourceChange,
                        solid = scrolled,
                    )
                },
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}
