package com.wallhaven.browser.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wallhaven.browser.data.SOURCE_PIXIV
import com.wallhaven.browser.data.SOURCE_WALLHAVEN
import com.wallhaven.browser.ui.theme.Pal
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

/** 由 App 根节点提供，供所有玻璃组件取用；为 null 时退化为半透明面板。 */
val LocalHazeState = compositionLocalOf<HazeState?> { null }

/**
 * iOS 27 风格的“液态玻璃”面板：真实背景模糊 + 半透明着色 + 高光 + 细描边。
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(30.dp),
    blurRadius: Dp = 34.dp,
    tint: Color = Pal.GlassTint,
    backgroundColor: Color = Pal.GlassBackground,
    overlay: Color = Pal.GlassOverlay,
    shadowElevation: Dp = 0.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val hazeState = LocalHazeState.current
    Box(
        modifier = modifier
            .then(
                if (shadowElevation > 0.dp) {
                    Modifier.shadow(
                        elevation = shadowElevation,
                        shape = shape,
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = 0.18f),
                        spotColor = Color.Black.copy(alpha = 0.22f),
                    )
                } else {
                    Modifier
                },
            )
            .clip(shape)
            .then(
                if (hazeState != null) {
                    Modifier.hazeEffect(
                        state = hazeState,
                        style = HazeStyle(
                            backgroundColor = backgroundColor,
                            tint = HazeTint(tint),
                            blurRadius = blurRadius,
                            noiseFactor = 0.04f,
                            fallbackTint = HazeTint(Color(0xF014141A)),
                        ),
                    )
                } else {
                    Modifier.background(backgroundColor)
                },
            )
            .background(overlay)
            .border(
                width = 0.9.dp,
                brush = Brush.linearGradient(
                    listOf(Pal.BorderTop, Pal.BorderMid, Pal.BorderBottom),
                ),
                shape = shape,
            ),
    ) {
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Pal.SpecularTop, Color.Transparent, Color(0x0AFFFFFF)),
                    ),
                ),
        )
        content()
    }
}

@Composable
fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconSize: Dp = 19.dp,
    tint: Color = Pal.Label,
    enabled: Boolean = true,
    backgroundColor: Color = Pal.ChipBackground,
    borderColor: Color = Pal.ChipBorder,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val haptics = rememberHaptics()
    val pressedColor = backgroundColor.copy(
        alpha = (backgroundColor.alpha * 2.2f).coerceIn(0f, 1f),
    )
    val background by animateColorAsState(
        targetValue = if (pressed) pressedColor else backgroundColor,
        animationSpec = spring(dampingRatio = 0.9f, stiffness = 1400f),
        label = "iconButtonBackground",
    )
    Box(
        modifier = modifier
            .pressScale(interaction, pressedScale = 0.88f, dampingRatio = 0.42f, stiffness = 850f)
            .size(size)
            .clip(CircleShape)
            .background(background)
            .border(0.8.dp, borderColor, CircleShape)
            .iosClickable(interaction, enabled, { haptics.light() }, onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(iconSize),
            tint = if (enabled) tint else Pal.LabelTertiary,
        )
    }
}

@Composable
fun PillChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    /** 压在图片上时用更实的底色，保证文字看得清。 */
    solid: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val haptics = rememberHaptics()

    val background by animateColorAsState(
        targetValue = when {
            solid && selected -> Pal.Accent.copy(alpha = 0.94f)
            solid -> Pal.Surface.copy(alpha = 0.93f)
            selected -> Pal.Accent.copy(alpha = 0.24f)
            else -> Pal.ChipBackground
        },
        label = "chipBackground",
    )
    val foreground by animateColorAsState(
        targetValue = when {
            solid && selected -> Color.White
            solid -> Pal.Label
            selected -> Pal.AccentSoft
            else -> Pal.LabelSecondary
        },
        label = "chipForeground",
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            solid && selected -> Color.Transparent
            solid -> Pal.Hairline
            selected -> Pal.Accent.copy(alpha = 0.55f)
            else -> Pal.ChipBorder
        },
        label = "chipBorder",
    )
    val press by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.9f, stiffness = 1300f),
        label = "chipPress",
    )

    Row(
        modifier = modifier
            .pressScale(interaction, pressedScale = 0.94f, dampingRatio = 0.45f, stiffness = 1000f)
            .clip(CircleShape)
            .background(
                if (press > 0f) lerp(background, foreground.copy(alpha = 0.12f), press) else background,
            )
            .border(0.9.dp, borderColor, CircleShape)
            .iosClickable(interaction, true, { haptics.light() }, onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) {
            Icon(leadingIcon, contentDescription = null, modifier = Modifier.size(14.dp), tint = foreground)
            Spacer(Modifier.width(5.dp))
        }
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = foreground,
            maxLines = 1,
        )
    }
}

data class TabItem(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
)

/**
 * 悬浮胶囊玻璃标签栏。
 * 选中指示块会随选中项用弹簧滑过去，按下时整格轻微缩小并回弹。
 */
@Composable
fun GlassTabBar(
    tabs: List<TabItem>,
    currentRoute: String?,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    GlassSurface(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp),
        shape = CircleShape,
        blurRadius = 36.dp,
        tint = Pal.GlassTint,
        shadowElevation = 18.dp,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val inset = 8.dp
            val itemWidth = (maxWidth - inset * 2) / tabs.size
            val selectedIndex = tabs.indexOfFirst { it.route == currentRoute }.coerceAtLeast(0)
            val pillOffset by animateDpAsState(
                targetValue = inset + itemWidth * selectedIndex,
                animationSpec = spring(dampingRatio = 0.72f, stiffness = 520f),
                label = "tabPillOffset",
            )
            Box(
                modifier = Modifier
                    .offset(x = pillOffset, y = 8.dp)
                    .width(itemWidth)
                    .height(48.dp)
                    .clip(CircleShape)
                    .background(Pal.TabPill),
            )
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = inset),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tabs.forEach { tab ->
                    val selected = tab.route == currentRoute
                    val interaction = remember(tab.route) { MutableInteractionSource() }
                    val pressed by interaction.collectIsPressedAsState()
                    val pressScale by animateFloatAsState(
                        targetValue = if (pressed) 0.9f else 1f,
                        animationSpec = spring(dampingRatio = 0.42f, stiffness = 900f),
                        label = "tabPress",
                    )
                    val contentColor by animateColorAsState(
                        targetValue = if (selected) Pal.Accent else Pal.LabelSecondary,
                        animationSpec = spring(dampingRatio = 0.8f, stiffness = 700f),
                        label = "tabContentColor",
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(vertical = 6.dp)
                            .graphicsLayer {
                                scaleX = pressScale
                                scaleY = pressScale
                            }
                            .clip(CircleShape)
                            .iosClickable(
                                interactionSource = interaction,
                                enabled = true,
                                haptics = { haptics.select() },
                                onClick = {
                                    if (!selected) onSelect(tab.route)
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = if (selected) tab.selectedIcon else tab.icon,
                                contentDescription = tab.label,
                                modifier = Modifier
                                    .size(21.dp)
                                    .graphicsLayer {
                                        val scale = if (selected) 1.06f else 1f
                                        scaleX = scale
                                        scaleY = scale
                                    },
                                tint = contentColor,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = tab.label,
                                fontSize = 10.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = contentColor,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 让滚动内容给底部玻璃栏让出的高度（含系统手势条）。 */
@Composable
fun tabBarContentPadding(): Dp =
    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 92.dp

/**
 * 沉浸式顶部（参考 iOS 相册）：标题和按钮本身完全透明，
 * 下面的图片卡片可以直接透出来；只有内容开始滚动后才补一层很淡的渐隐保证文字可读。
 * 同时把自身高度回报出去，让第一行卡片正好落在它下面。
 */
@Composable
fun ImmersiveTopBar(
    scrolled: Boolean,
    modifier: Modifier = Modifier,
    onHeightChange: (Dp) -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    val background = MaterialTheme.colorScheme.background
    val veil by animateFloatAsState(
        targetValue = if (scrolled) 1f else 0f,
        animationSpec = tween(durationMillis = 240),
        label = "topBarVeil",
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { onHeightChange(with(density) { it.height.toDp() }) }
            .drawBehind {
                if (veil <= 0.01f) return@drawBehind
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to background.copy(alpha = 0.94f * veil),
                        0.62f to background.copy(alpha = 0.66f * veil),
                        1f to Color.Transparent,
                    ),
                )
            }
            .statusBarsPadding(),
        content = content,
    )
}

/**
 * 玻璃分段控件（iOS 的 UISegmentedControl）：比一排 chip 更省地方，
 * 选中块用弹簧滑过去。宽度需要由调用方给（[Modifier.width] 或 fillMaxWidth）。
 */
@Composable
fun GlassSegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 30.dp,
    fontSize: TextUnit = 11.5.sp,
    /** 压在图片上时用更实的轨道，保证选项看得清。 */
    solid: Boolean = false,
) {
    if (options.isEmpty()) return
    val haptics = rememberHaptics()
    val background = MaterialTheme.colorScheme.background
    // 压在图片上时先铺一层几乎不透明的背景，再叠原来的轨道色，
    // 这样滑块和轨道的对比度和静止时一致。
    val scrim by animateFloatAsState(
        targetValue = if (solid) 0.94f else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "segmentScrim",
    )
    BoxWithConstraints(
        modifier = modifier
            .height(height)
            .clip(CircleShape)
            .background(background.copy(alpha = scrim))
            .background(Pal.SegmentTrack)
            .border(0.8.dp, Pal.ChipBorder, CircleShape)
            .padding(2.5.dp),
    ) {
        val itemWidth = maxWidth / options.size
        val thumbOffset by animateDpAsState(
            targetValue = itemWidth * selectedIndex.coerceIn(0, options.lastIndex),
            animationSpec = spring(dampingRatio = 0.76f, stiffness = 620f),
            label = "segmentThumb",
        )
        Box(
            Modifier
                .offset(x = thumbOffset)
                .width(itemWidth)
                .fillMaxHeight()
                .clip(CircleShape)
                .background(Pal.SegmentThumb)
                .border(0.6.dp, Pal.ChipBorder, CircleShape),
        )
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            options.forEachIndexed { index, label ->
                val selected = index == selectedIndex
                val interaction = remember(label) { MutableInteractionSource() }
                val contentColor by animateColorAsState(
                    targetValue = if (selected) Pal.Label else Pal.LabelSecondary,
                    animationSpec = spring(dampingRatio = 0.8f, stiffness = 700f),
                    label = "segmentText",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .iosClickable(interaction, true, { haptics.select() }) {
                            if (!selected) onSelect(index)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        fontSize = fontSize,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = contentColor,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * 图片源切换（wallhaven / pixiv）。
 * 榜单页和搜索页共用，选中的源会记在本机，下次打开还在这个分区。
 */
@Composable
fun SourceSegmented(
    source: String,
    onSourceChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    solid: Boolean = false,
) {
    GlassSegmented(
        options = listOf("Wallhaven", "Pixiv"),
        selectedIndex = if (source == SOURCE_PIXIV) 1 else 0,
        onSelect = { index -> onSourceChange(if (index == 1) SOURCE_PIXIV else SOURCE_WALLHAVEN) },
        modifier = modifier.width(136.dp),
        solid = solid,
    )
}

/** 一行可横向滚动的胶囊筛选 / 标签，四个页面统一从这里取。 */
@Composable
fun ChipRow(
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 20.dp,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = horizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/**
 * 回到顶部的悬浮圆钮：内容往下滚出一屏后出现，点一下弹回顶部。
 * 一般压在列表右下角、底部胶囊栏上方。
 */
@Composable
fun ScrollToTopButton(
    visible: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val haptics = rememberHaptics()
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(durationMillis = 180)) +
            scaleIn(
                initialScale = 0.7f,
                animationSpec = spring(dampingRatio = 0.55f, stiffness = 700f),
            ),
        exit = fadeOut(animationSpec = tween(durationMillis = 140)) +
            scaleOut(targetScale = 0.7f),
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .pressScale(interaction, pressedScale = 0.88f, dampingRatio = 0.42f, stiffness = 900f)
                .shadow(
                    elevation = 14.dp,
                    shape = CircleShape,
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = 0.22f),
                    spotColor = Color.Black.copy(alpha = 0.26f),
                )
                .size(42.dp)
                .clip(CircleShape)
                .background(Pal.Surface.copy(alpha = 0.94f))
                .border(0.8.dp, Pal.Hairline, CircleShape)
                .iosClickable(interaction, true, { haptics.light() }, onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.KeyboardArrowUp,
                contentDescription = "回到顶部",
                tint = Pal.Label,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/** iOS 风格的圆角搜索框，wallhaven 与 pixiv 的搜索页共用。 */
@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "搜索标签或关键词",
) {
    Row(
        modifier = modifier
            .height(46.dp)
            .clip(CircleShape)
            .background(Pal.Field.copy(alpha = 0.84f))
            .border(0.8.dp, Pal.Hairline, CircleShape)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Filled.Search,
            contentDescription = null,
            tint = Pal.LabelTertiary,
            modifier = Modifier.size(17.dp),
        )
        Spacer(Modifier.width(8.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = Pal.Label),
            cursorBrush = SolidColor(Pal.Accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            modifier = Modifier.weight(1f),
            decorationBox = { innerTextField ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            fontSize = 15.sp,
                            color = Pal.LabelTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    innerTextField()
                }
            },
        )
        if (value.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Pal.ChipBackground)
                    .clickable { onValueChange("") },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "清空",
                    tint = Pal.LabelSecondary,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
    }
}

/**
 * 透明大标题：没有底板，只靠文字阴影托底，
 * 所以往上滚动的图片卡片可以一直透到标题和按钮下面。
 * [compact] 为 true（内容已经滚上来）时收起副标题，别让字压在图片上。
 */
@Composable
fun LargeTitleHeader(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val shadowColor = Pal.TitleShadow
    val subtitleAlpha by animateFloatAsState(
        targetValue = if (compact) 0f else 1f,
        animationSpec = tween(durationMillis = 180),
        label = "subtitleAlpha",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 14.dp, top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            GlassIconButton(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "返回",
                onClick = onBack,
                size = 38.dp,
            )
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium.copy(
                    shadow = Shadow(
                        color = shadowColor,
                        offset = Offset(0f, 1f),
                        blurRadius = 10f,
                    ),
                ),
                color = Pal.Label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(1.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(
                        shadow = Shadow(color = shadowColor, blurRadius = 8f),
                    ),
                    color = Pal.LabelSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.alpha(subtitleAlpha),
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = actions,
        )
    }
}
