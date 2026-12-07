package com.wallhaven.browser.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.wallhaven.browser.data.SOURCE_PIXIV
import com.wallhaven.browser.data.SOURCE_WALLHAVEN
import com.wallhaven.browser.data.TagStat
import com.wallhaven.browser.data.Wallpaper
import com.wallhaven.browser.ui.components.ChipRow
import com.wallhaven.browser.ui.components.EmptyState
import com.wallhaven.browser.ui.components.ErrorPanel
import com.wallhaven.browser.ui.components.FeedGrid
import com.wallhaven.browser.ui.components.GlassIconButton
import com.wallhaven.browser.ui.components.GlassSegmented
import com.wallhaven.browser.ui.components.ImmersiveTopBar
import com.wallhaven.browser.ui.components.IosButton
import com.wallhaven.browser.ui.components.LargeTitleHeader
import com.wallhaven.browser.ui.components.LoadingState
import com.wallhaven.browser.ui.components.PillChip
import com.wallhaven.browser.ui.components.iosClickable
import com.wallhaven.browser.ui.components.pressScale
import com.wallhaven.browser.ui.components.tabBarContentPadding
import com.wallhaven.browser.ui.theme.Pal
import com.wallhaven.browser.ui.vm.AccountViewModel
import com.wallhaven.browser.ui.vm.LibraryViewModel
import com.wallhaven.browser.ui.vm.PixivAccountViewModel
import com.wallhaven.browser.util.formatDate

@Composable
fun FavoritesScreen(
    library: LibraryViewModel,
    account: AccountViewModel,
    pixivAccount: PixivAccountViewModel,
    onOpenWallpaper: (Wallpaper) -> Unit,
    onOpenTag: (String) -> Unit,
    onOpenLogin: () -> Unit,
    onOpenPixivLogin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var tab by rememberSaveable { mutableStateOf("local") }
    val showCloud = tab == "cloud"
    val showPixiv = tab == "pixiv"
    var sourceFilter by rememberSaveable { mutableStateOf("all") }
    var deleteStep by remember { mutableIntStateOf(0) }
    var pendingUnfavorite by remember { mutableStateOf<Wallpaper?>(null) }
    var unfavoriteStep by remember { mutableIntStateOf(0) }

    val visibleFavorites = remember(library.favorites, library.hideRestricted, sourceFilter) {
        var list = library.favorites
        if (library.hideRestricted) list = list.filter { it.purity == "sfw" }
        when (sourceFilter) {
            SOURCE_WALLHAVEN -> list.filterNot { it.isPixiv }
            SOURCE_PIXIV -> list.filter { it.isPixiv }
            else -> list
        }
    }
    val hiddenLocalCount = remember(library.favorites, library.hideRestricted) {
        if (library.hideRestricted) library.favorites.count { it.purity != "sfw" } else 0
    }
    val pixivCount = library.favorites.count { it.isPixiv }
    val wallhavenCount = library.favorites.size - pixivCount
    val visibleCloud = remember(account.cloudFavorites, library.hideRestricted) {
        if (library.hideRestricted) {
            account.cloudFavorites.filter { it.purity == "sfw" }
        } else {
            account.cloudFavorites
        }
    }
    val hiddenCloudCount = account.cloudFavorites.size - visibleCloud.size
    val visiblePixivBookmarks = remember(pixivAccount.bookmarks, library.hideRestricted) {
        if (library.hideRestricted) {
            pixivAccount.bookmarks.filter { it.purity == "sfw" }
        } else {
            pixivAccount.bookmarks
        }
    }
    val hiddenPixivCount = pixivAccount.bookmarks.size - visiblePixivBookmarks.size

    LaunchedEffect(Unit) {
        library.refreshFavoriteTags()
    }
    LaunchedEffect(showCloud) {
        if (showCloud && account.loggedIn && account.cloudFavorites.isEmpty() && !account.cloudLoading) {
            account.refreshCloud()
        }
    }
    LaunchedEffect(showPixiv, pixivAccount.loggedIn) {
        if (showPixiv && pixivAccount.loggedIn &&
            pixivAccount.bookmarks.isEmpty() && !pixivAccount.bookmarksLoading
        ) {
            pixivAccount.refreshBookmarks()
        }
    }

    var topBarHeight by remember { mutableStateOf(0.dp) }
    var scrolled by remember { mutableStateOf(false) }

    // 云端 / P 站收藏的同步进度，放在标题条下面一行小字里
    val headerNote = when {
        showCloud && account.loggedIn -> when {
            account.syncing -> "同步中 ${account.syncProgress}"
            account.cloudProgress.isNotBlank() -> account.cloudProgress
            account.syncResult != null -> account.syncResult.orEmpty()
            account.cloudTruncated -> "云端收藏较多，只加载了前 300 张"
            account.cloudSkipped > 0 -> "${account.cloudSkipped} 张读取失败（可能无权限或已删除）"
            else -> ""
        }
        showPixiv && pixivAccount.loggedIn && pixivAccount.bookmarksTotal > 0 ->
            "已加载 ${pixivAccount.bookmarks.size} / ${pixivAccount.bookmarksTotal} 张 P 站收藏"
        else -> ""
    }

    Box(modifier = modifier.fillMaxSize()) {
        when {
            showCloud -> CloudFavoritesContent(
                library = library,
                account = account,
                items = visibleCloud,
                onOpenLogin = onOpenLogin,
                onOpenWallpaper = onOpenWallpaper,
                topInset = topBarHeight + 6.dp,
                onScrolledChange = { scrolled = it },
                modifier = Modifier.fillMaxSize(),
            )
            showPixiv -> PixivBookmarksContent(
                account = pixivAccount,
                library = library,
                items = visiblePixivBookmarks,
                onOpenPixivLogin = onOpenPixivLogin,
                onOpenWallpaper = onOpenWallpaper,
                topInset = topBarHeight + 6.dp,
                onScrolledChange = { scrolled = it },
                modifier = Modifier.fillMaxSize(),
            )
            else -> LocalFavoritesContent(
                library = library,
                items = visibleFavorites,
                emptyText = when {
                    sourceFilter != "all" && visibleFavorites.isEmpty() ->
                        "这个来源还没有收藏\n切到「全部」看看其它来源"
                    library.favorites.isNotEmpty() && visibleFavorites.isEmpty() ->
                        "当前设置隐藏了限制级内容\n点右上角的眼睛按钮就能显示"
                    else -> "还没有收藏任何图片\n在榜单或搜索里点卡片右上角的小心心就能收藏"
                },
                onOpenWallpaper = onOpenWallpaper,
                onOpenTag = onOpenTag,
                onUnfavorite = { pendingUnfavorite = it },
                topInset = topBarHeight + 6.dp,
                onScrolledChange = { scrolled = it },
                modifier = Modifier.fillMaxSize(),
            )
        }

        ImmersiveTopBar(
            scrolled = scrolled,
            onHeightChange = { topBarHeight = it },
        ) {
            LargeTitleHeader(
                title = "收藏",
                compact = scrolled,
                subtitle = when {
                    showCloud -> if (account.loggedIn) {
                        val who = if (account.username.isBlank()) "账号" else "@${account.username}"
                        val hidden = if (hiddenCloudCount > 0) " · 已隐藏 $hiddenCloudCount 张" else ""
                        "$who · ${visibleCloud.size} 张$hidden"
                    } else {
                        "登录后可读取 wallhaven 账号里的收藏"
                    }
                    showPixiv -> if (pixivAccount.loggedIn) {
                        val who = if (pixivAccount.userName.isBlank()) "pixiv 账号" else "@${pixivAccount.userName}"
                        val hidden = if (hiddenPixivCount > 0) " · 已隐藏 $hiddenPixivCount 张" else ""
                        "$who · P 站收藏$hidden"
                    } else {
                        "登录后可读取 pixiv 账号的收藏"
                    }
                    else -> {
                        val hidden = if (hiddenLocalCount > 0) " · 已隐藏 $hiddenLocalCount 张" else ""
                        "wallhaven $wallhavenCount · pixiv $pixivCount · 只在这台手机$hidden"
                    }
                },
                actions = {
                    GlassIconButton(
                        icon = if (library.hideRestricted) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (library.hideRestricted) "显示限制级内容" else "隐藏限制级内容",
                        onClick = { library.toggleHideRestricted() },
                        size = 38.dp,
                    )
                    when {
                        showCloud && account.loggedIn -> {
                            GlassIconButton(
                                icon = Icons.Filled.Refresh,
                                contentDescription = "刷新云端收藏",
                                onClick = { account.refreshCloud() },
                                size = 38.dp,
                            )
                            GlassIconButton(
                                icon = Icons.Filled.CloudUpload,
                                contentDescription = "同步本地收藏到账号",
                                onClick = { account.syncToCloud(library.favorites) },
                                size = 38.dp,
                            )
                        }
                        showPixiv && pixivAccount.loggedIn -> {
                            GlassIconButton(
                                icon = Icons.Filled.Refresh,
                                contentDescription = "刷新 P 站收藏",
                                onClick = { pixivAccount.refreshBookmarks() },
                                size = 38.dp,
                            )
                        }
                        !showCloud && !showPixiv && library.favorites.isNotEmpty() -> {
                            GlassIconButton(
                                icon = Icons.Filled.Delete,
                                contentDescription = "清空收藏",
                                onClick = { deleteStep = 1 },
                                size = 38.dp,
                            )
                        }
                    }
                },
            )
            Spacer(Modifier.height(8.dp))
            GlassSegmented(
                options = listOf(
                    "本地 ${library.favorites.size}",
                    if (account.loggedIn) "账号 ${account.cloudFavorites.size}" else "账号",
                    if (pixivAccount.loggedIn) "Pixiv ${pixivAccount.bookmarksTotal}" else "Pixiv",
                ),
                selectedIndex = when {
                    showCloud -> 1
                    showPixiv -> 2
                    else -> 0
                },
                onSelect = { index ->
                    tab = when (index) {
                        1 -> "cloud"
                        2 -> "pixiv"
                        else -> "local"
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                height = 34.dp,
                fontSize = 12.sp,
                solid = scrolled,
            )
            if (!showCloud && !showPixiv && pixivCount > 0) {
                Spacer(Modifier.height(8.dp))
                ChipRow {
                    PillChip(
                        text = "全部 ${library.favorites.size}",
                        selected = sourceFilter == "all",
                        onClick = { sourceFilter = "all" },
                        solid = scrolled,
                    )
                    PillChip(
                        text = "Wallhaven $wallhavenCount",
                        selected = sourceFilter == SOURCE_WALLHAVEN,
                        onClick = { sourceFilter = SOURCE_WALLHAVEN },
                        solid = scrolled,
                    )
                    PillChip(
                        text = "Pixiv $pixivCount",
                        selected = sourceFilter == SOURCE_PIXIV,
                        onClick = { sourceFilter = SOURCE_PIXIV },
                        solid = scrolled,
                    )
                }
            }
            if (headerNote.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = headerNote,
                    style = MaterialTheme.typography.labelSmall,
                    color = Pal.LabelTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 22.dp),
                )
            }
            Spacer(Modifier.height(6.dp))
        }
    }

    // 取消收藏：两次确认
    pendingUnfavorite?.let { wallpaper ->
        AlertDialog(
            onDismissRequest = {
                pendingUnfavorite = null
                unfavoriteStep = 0
            },
            containerColor = Pal.SurfaceAlt,
            titleContentColor = Pal.Label,
            textContentColor = Pal.LabelSecondary,
            title = { Text(if (unfavoriteStep == 0) "取消收藏？" else "再确认一次") },
            text = {
                Text(
                    if (unfavoriteStep == 0) {
                        "「${wallpaper.displayResolution}」会从本地收藏里移除。"
                    } else {
                        "确定不再收藏这张壁纸吗？只影响这台手机上的收藏。"
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (unfavoriteStep == 0) {
                            unfavoriteStep = 1
                        } else {
                            library.toggleFavorite(wallpaper)
                            pendingUnfavorite = null
                            unfavoriteStep = 0
                        }
                    },
                ) {
                    Text(
                        text = if (unfavoriteStep == 0) "继续" else "取消收藏",
                        color = Pal.Pink,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingUnfavorite = null
                        unfavoriteStep = 0
                    },
                ) {
                    Text("保留", color = Pal.LabelSecondary)
                }
            },
        )
    }

    // 清空本地收藏：三次确认
    if (deleteStep > 0) {
        val total = library.favorites.size
        AlertDialog(
            onDismissRequest = { deleteStep = 0 },
            containerColor = Pal.SurfaceAlt,
            titleContentColor = Pal.Label,
            textContentColor = Pal.LabelSecondary,
            title = {
                Text(
                    when (deleteStep) {
                        1 -> "清空本地收藏？"
                        2 -> "再确认一次"
                        else -> "最后确认"
                    },
                )
            },
            text = {
                Text(
                    when (deleteStep) {
                        1 -> "会从这台手机上移除全部 $total 张收藏。账号里的收藏不受影响。"
                        2 -> "这个操作不能撤销，删掉之后只能重新一张张收藏。确定继续吗？"
                        else -> "真的要删除全部 $total 张收藏吗？"
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (deleteStep >= 3) {
                            library.clearFavorites()
                            deleteStep = 0
                        } else {
                            deleteStep += 1
                        }
                    },
                ) {
                    Text(
                        text = if (deleteStep >= 3) "全部删除" else "继续",
                        color = if (deleteStep >= 3) Pal.Pink else Pal.Accent,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteStep = 0 }) {
                    Text("取消", color = Pal.LabelSecondary)
                }
            },
        )
    }
}

@Composable
private fun PixivBookmarksContent(
    account: PixivAccountViewModel,
    library: LibraryViewModel,
    items: List<Wallpaper>,
    onOpenPixivLogin: () -> Unit,
    onOpenWallpaper: (Wallpaper) -> Unit,
    topInset: Dp,
    onScrolledChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!account.loggedIn) {
        Box(
            modifier.fillMaxSize().padding(top = topInset),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                EmptyState("登录 pixiv 账号后\n就能看到 P 站收藏，并在详情页把作品收藏到 pixiv")
                Spacer(Modifier.height(18.dp))
                IosButton(text = "登录 pixiv", onClick = onOpenPixivLogin)
            }
        }
        return
    }

    val error = account.bookmarksError
    if (error != null && account.bookmarks.isEmpty() && !account.bookmarksLoading) {
        Box(
            modifier.fillMaxSize().padding(top = topInset),
            contentAlignment = Alignment.Center,
        ) {
            ErrorPanel(message = error, onRetry = { account.refreshBookmarks() })
        }
        return
    }
    if (account.bookmarksLoading && account.bookmarks.isEmpty()) {
        Box(
            modifier.fillMaxSize().padding(top = topInset),
            contentAlignment = Alignment.Center,
        ) {
            LoadingState()
        }
        return
    }

    FeedGrid(
        items = items,
        isLoading = if (account.bookmarks.isEmpty()) {
            account.bookmarksLoading
        } else {
            account.bookmarksLoadingMore
        },
        error = if (account.bookmarks.isEmpty()) null else account.bookmarksError,
        favoriteIds = library.favoriteIds,
        onItemClick = { onOpenWallpaper(it) },
        onToggleFavorite = { library.toggleFavorite(it) },
        onRetry = { account.refreshBookmarks() },
        onLoadMore = { account.loadMoreBookmarks() },
        contentTopPadding = topInset,
        contentBottomPadding = tabBarContentPadding(),
        modifier = modifier.fillMaxSize(),
        onScrolledChange = onScrolledChange,
        emptyText = if (account.bookmarks.isNotEmpty() && items.isEmpty()) {
            "当前设置隐藏了限制级内容\n点右上角的眼睛按钮就能显示"
        } else {
            "P 站收藏是空的\n在作品详情页点「⋯ → 收藏到 pixiv」"
        },
    )
}

@Composable
private fun LocalFavoritesContent(
    library: LibraryViewModel,
    items: List<Wallpaper>,
    emptyText: String,
    onOpenWallpaper: (Wallpaper) -> Unit,
    onOpenTag: (String) -> Unit,
    onUnfavorite: (Wallpaper) -> Unit,
    topInset: Dp,
    onScrolledChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tagStats = library.favoriteTagStats
    val tagHeader: (@Composable () -> Unit)? = if (tagStats.isNotEmpty()) {
        {
            FavoriteTagSection(stats = tagStats, onOpenTag = onOpenTag)
        }
    } else {
        null
    }
    FeedGrid(
        items = items,
        isLoading = false,
        error = null,
        favoriteIds = library.favoriteIds,
        onItemClick = { onOpenWallpaper(it) },
        onToggleFavorite = { onUnfavorite(it) },
        onRetry = {},
        onLoadMore = {},
        contentTopPadding = topInset,
        contentBottomPadding = tabBarContentPadding(),
        modifier = modifier.fillMaxSize(),
        initialIndex = library.localScrollIndex,
        initialOffset = library.localScrollOffset,
        onScrollChanged = { index, offset -> library.rememberLocalScroll(index, offset) },
        onScrolledChange = onScrolledChange,
        header = tagHeader,
        emptyText = emptyText,
    )
}

/** 收藏页最上面那排「常用标签」，跟着卡片一起滚走。 */
@Composable
private fun FavoriteTagSection(stats: List<TagStat>, onOpenTag: (String) -> Unit) {
    Column(modifier = Modifier.padding(bottom = 4.dp)) {
        Text(
            text = "常用标签",
            style = MaterialTheme.typography.labelSmall,
            color = Pal.LabelTertiary,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
        )
        ChipRow(horizontalPadding = 0.dp) {
            stats.forEach { stat ->
                PillChip(
                    text = "#${stat.name} · ${stat.count}",
                    selected = false,
                    onClick = { onOpenTag(stat.name) },
                )
            }
        }
    }
}

@Composable
private fun CloudFavoritesContent(
    library: LibraryViewModel,
    account: AccountViewModel,
    items: List<Wallpaper>,
    onOpenLogin: () -> Unit,
    onOpenWallpaper: (Wallpaper) -> Unit,
    topInset: Dp,
    onScrolledChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!account.loggedIn) {
        Box(
            modifier.fillMaxSize().padding(top = topInset),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                EmptyState("登录 wallhaven 账号后\n就能读取账号里的收藏，并把本地收藏同步上去")
                Spacer(Modifier.height(18.dp))
                IosButton(text = "登录 wallhaven", onClick = onOpenLogin)
            }
        }
        return
    }

    val error = account.cloudError
    if (error != null && account.cloudFavorites.isEmpty() && !account.cloudLoading) {
        Box(
            modifier.fillMaxSize().padding(top = topInset),
            contentAlignment = Alignment.Center,
        ) {
            ErrorPanel(message = error, onRetry = { account.refreshCloud() })
        }
        return
    }

    FeedGrid(
        items = items,
        isLoading = account.cloudLoading,
        error = if (account.cloudFavorites.isEmpty()) null else error,
        favoriteIds = emptySet(),
        onItemClick = { onOpenWallpaper(it) },
        onToggleFavorite = {},
        onRetry = { account.refreshCloud() },
        onLoadMore = {},
        contentTopPadding = topInset,
        contentBottomPadding = tabBarContentPadding(),
        modifier = modifier.fillMaxSize(),
        showFavorite = false,
        initialIndex = library.cloudScrollIndex,
        initialOffset = library.cloudScrollOffset,
        onScrollChanged = { index, offset -> library.rememberCloudScroll(index, offset) },
        onScrolledChange = onScrolledChange,
        emptyText = if (account.cloudFavorites.isNotEmpty() && items.isEmpty()) {
            "当前设置隐藏了 Sketchy / NSFW 内容\n点右上角的眼睛按钮就能显示"
        } else {
            "账号里还没有收藏"
        },
    )
}

@Composable
fun HistoryScreen(
    library: LibraryViewModel,
    onBack: () -> Unit,
    onOpenWallpaper: (Wallpaper) -> Unit,
    modifier: Modifier = Modifier,
) {
    var topBarHeight by remember { mutableStateOf(0.dp) }
    var scrolled by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    Box(modifier = modifier.fillMaxSize()) {
        if (library.history.isEmpty()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(top = topBarHeight),
                contentAlignment = Alignment.Center,
            ) {
                EmptyState("还没有浏览记录\n看过的壁纸会按时间出现在这里")
            }
        } else {
            LaunchedEffect(listState) {
                snapshotFlow {
                    listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
                }.collect { (index, offset) -> scrolled = index > 0 || offset > 6 }
            }
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = topBarHeight + 6.dp,
                    bottom = 24.dp + tabBarContentPadding(),
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(library.history, key = { it.uid }) { wallpaper ->
                    HistoryRow(wallpaper = wallpaper, onClick = { onOpenWallpaper(wallpaper) })
                }
            }
        }

        ImmersiveTopBar(
            scrolled = scrolled,
            onHeightChange = { topBarHeight = it },
        ) {
            LargeTitleHeader(
                title = "浏览历史",
                compact = scrolled,
                subtitle = "共 ${library.history.size} 条 · 最多保留 200 条",
                onBack = onBack,
                actions = {
                    if (library.history.isNotEmpty()) {
                        GlassIconButton(
                            icon = Icons.Filled.Delete,
                            contentDescription = "清空历史",
                            onClick = { library.clearHistory() },
                            size = 38.dp,
                        )
                    }
                },
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun HistoryRow(wallpaper: Wallpaper, onClick: () -> Unit) {
    val context = LocalContext.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val background by animateColorAsState(
        targetValue = if (pressed) Pal.SurfaceAlt else Pal.Surface,
        animationSpec = spring(dampingRatio = 0.9f, stiffness = 1800f),
        label = "historyRowBackground",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(interaction, pressedScale = 0.985f, dampingRatio = 0.5f, stiffness = 1200f)
            .clip(RoundedCornerShape(18.dp))
            .background(background)
            .border(0.8.dp, Pal.Hairline, RoundedCornerShape(18.dp))
            .iosClickable(interaction, true, null, onClick)
            .padding(9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = ImageRequest.Builder(context).data(wallpaper.thumbUrl).crossfade(true).build(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(62.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(Color(0xFF1B1B22)),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = wallpaper.displayTitle,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = Pal.Label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = "${wallpaper.sourceLabel.lowercase()} · ${wallpaper.categoryLabel} · ${formatDate(wallpaper.createdAt)}",
                style = MaterialTheme.typography.bodySmall,
                color = Pal.LabelSecondary,
                maxLines = 1,
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = Pal.LabelTertiary,
            modifier = Modifier.size(18.dp),
        )
    }
}
