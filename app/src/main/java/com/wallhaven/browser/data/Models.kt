package com.wallhaven.browser.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** 目前支持的两个图片源。 */
const val SOURCE_WALLHAVEN = "wallhaven"
const val SOURCE_PIXIV = "pixiv"

/** 深浅色：跟随系统 / 强制浅色 / 强制深色。 */
const val THEME_SYSTEM = "system"
const val THEME_LIGHT = "light"
const val THEME_DARK = "dark"

private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "avif")

/**
 * 一张图（不分来源）。
 *
 * 最早这个类叫 Wallpaper，只服务 wallhaven；现在 App 变成多图源图片软件，
 * 所以它同时承载 wallhaven 的壁纸字段和 pixiv 的插画字段，用 [source] 区分。
 * 为了不改动历史收藏的本地 JSON，所有新字段都有默认值。
 */
@Serializable
data class ImageItem(
    val source: String = SOURCE_WALLHAVEN,
    val id: String = "",
    /** wallhaven 的作品页地址；pixiv 用 [webUrl] 现算。 */
    val url: String = "",
    @SerialName("short_url") val shortUrl: String = "",
    val views: Int = 0,
    /** wallhaven 是收藏数；pixiv 是书签（收藏）数。 */
    val favorites: Int = 0,
    /** sfw / sketchy / nsfw */
    val purity: String = "",
    val category: String = "",
    @SerialName("dimension_x") val dimensionX: Int = 0,
    @SerialName("dimension_y") val dimensionY: Int = 0,
    val resolution: String = "",
    val ratio: String = "",
    @SerialName("file_size") val fileSize: Long = 0,
    @SerialName("file_type") val fileType: String = "",
    @SerialName("created_at") val createdAt: String = "",
    val colors: List<String> = emptyList(),
    /** wallhaven 的原图地址；pixiv 也能放第一页原图地址。 */
    val path: String = "",
    val thumbs: Thumbs = Thumbs(),
    val uploader: Uploader? = null,
    val tags: List<Tag>? = null,

    // ---------------- pixiv 专用 ----------------
    val title: String = "",
    val authorId: String = "",
    val authorName: String = "",
    val authorAccount: String = "",
    /** 这套图一共几页（pixiv 的漫画/多图作品）。 */
    val pageCount: Int = 1,
    /** 0 插画、1 漫画、2 动图 */
    val illustType: Int = 0,
    /** pixiv 原图（第一页）。 */
    val originalUrl: String = "",
    val descriptionText: String = "",
    /** 排行榜名次，非榜单内容为 0。 */
    val rank: Int = 0,
    /** pixiv 的年龄分级：0 全年龄、1 R-18、2 R-18G */
    val xRestrict: Int = 0,
    /** 榜单里被 pixiv 打码（未登录默认看不到）的作品。 */
    val isMasked: Boolean = false,
    /** 0 非 AI、1 疑似 AI、2 AI 生成（pixiv 的 aiType） */
    val aiType: Int = 0,
    /** 是否已被当前登录的 pixiv 账号收藏。 */
    val bookmarked: Boolean = false,
    /** 收藏 ID（取消收藏时用），没有收藏时为空。 */
    val bookmarkId: String = "",
    /** pixiv 收藏是否私密。 */
    val bookmarkPrivate: Boolean = false,
) {
    val isPixiv: Boolean
        get() = source == SOURCE_PIXIV

    /** 收藏/下载/路由用的全局唯一 key：wallhaven 保持原来的 id，避免旧记录失效。 */
    val uid: String
        get() = if (isPixiv) "$SOURCE_PIXIV:$id" else id

    val sourceLabel: String
        get() = if (isPixiv) "PIXIV" else "WALLHAVEN"

    /** 打开网页版的地址。 */
    val webUrl: String
        get() = if (isPixiv) "https://www.pixiv.net/artworks/$id" else shortUrl.ifBlank { url }

    val aspect: Float
        get() = if (dimensionX > 0 && dimensionY > 0) dimensionX.toFloat() / dimensionY.toFloat() else 16f / 9f

    /** 卡片按图片真实比例展示，避免竖图被裁掉一截；异常值兜底成 3:4。 */
    val cardAspect: Float
        get() = if (aspect.isFinite() && aspect >= 0.1f) aspect else 0.75f

    val categoryLabel: String
        get() = when {
            isPixiv -> when (illustType) {
                1 -> "漫画"
                2 -> "动图"
                else -> "插画"
            }
            category == "general" -> "综合"
            category == "anime" -> "动漫"
            category == "people" -> "人物"
            else -> category
        }

    val purityLabel: String
        get() = when {
            isPixiv -> when {
                xRestrict >= 2 -> "R-18G"
                xRestrict == 1 -> "R-18"
                else -> "全年龄"
            }
            purity == "sfw" -> "SFW 安全"
            purity == "sketchy" -> "Sketchy 敏感"
            purity == "nsfw" -> "NSFW 成人"
            else -> purity
        }

    /** 卡片角标文字：pixiv 用 R-18，wallhaven 用 NSFW。 */
    val purityBadgeText: String
        get() = when {
            isPixiv -> "R-18"
            purity == "nsfw" -> "NSFW"
            else -> "SKETCHY"
        }

    val displayResolution: String
        get() = resolution.ifBlank { if (dimensionX > 0) "$dimensionX × $dimensionY" else "未知" }

    /** 列表/历史里做主标题用：pixiv 用作品名，wallhaven 用分辨率。 */
    val displayTitle: String
        get() = if (isPixiv) title.ifBlank { displayResolution } else displayResolution

    val thumbUrl: String
        get() = if (isPixiv) {
            thumbs.small.ifBlank { thumbs.original.ifBlank { thumbs.large } }
        } else {
            thumbs.large.ifBlank { thumbs.original.ifBlank { thumbs.small } }
        }

    /** 详情页/大卡片用的「清晰预览图」。 */
    val previewUrl: String
        get() = thumbs.original.ifBlank { thumbUrl }

    /** 下载/原图模式用的原图地址。 */
    val fullUrl: String
        get() = originalUrl.ifBlank { path.ifBlank { previewUrl } }

    val hasPages: Boolean
        get() = pageCount > 1

    val pageCountLabel: String
        get() = if (hasPages) "$pageCount 页" else ""

    /** wallhaven 的 file_type 是 MIME（image/jpeg），pixiv 只有 URL，统一换算出文件后缀。 */
    val extension: String
        get() {
            val explicit = when {
                fileType.contains("png", ignoreCase = true) -> "png"
                fileType.contains("webp", ignoreCase = true) -> "webp"
                fileType.contains("gif", ignoreCase = true) -> "gif"
                fileType.contains("jpeg", ignoreCase = true) || fileType.contains("jpg", ignoreCase = true) -> "jpg"
                else -> ""
            }
            if (explicit.isNotBlank()) return explicit
            val raw = fullUrl.substringBefore('?').substringAfterLast('.', "")
            val fromUrl = raw.lowercase().filter { it.isLetterOrDigit() }.take(5)
            return if (fromUrl in IMAGE_EXTENSIONS) fromUrl else "jpg"
        }

    val fileName: String
        get() = fileNameFor(0)

    fun fileNameFor(page: Int = 0): String = if (isPixiv) {
        "pixiv-$id-p${page.coerceAtLeast(0)}.$extension"
    } else {
        "wallhaven-$id.$extension"
    }

    /** 下载状态记录的 key：pixiv 多图按页区分，wallhaven 保持原 id。 */
    fun downloadKey(page: Int = 0): String =
        if (isPixiv && hasPages) "$uid#p${page.coerceAtLeast(0)}" else uid

    /** pixiv 原图第 [page] 页：优先用详情页拿到的真实地址，没有就按命名规则推。 */
    fun pageOriginalUrl(page: Int = 0): String {
        if (!isPixiv) return fullUrl
        val p = page.coerceAtLeast(0)
        if (p == 0) return fullUrl
        // 原图：..._p0.jpg → ..._p1.jpg
        val original = fullUrl.replace(Regex("_p\\d+(\\.[A-Za-z0-9]+)$"), "_p$p$1")
        if (original != fullUrl) return original
        // 从榜单/搜索缓存下来的只有 master1200：..._p0_master1200.jpg → ..._p1_master1200.jpg
        return fullUrl.replace(Regex("_p\\d+_master1200(\\.[A-Za-z0-9]+)$"), "_p${p}_master1200$1")
    }

    val formatLabel: String
        get() = extension.uppercase()

    /** 详情页副标题：来源 + 分类 + 页数。 */
    val metaLine: String
        get() = buildList {
            add(categoryLabel)
            if (hasPages) add(pageCountLabel)
            if (isPixiv && aiType > 0) add("AI")
        }.joinToString(" · ")
}

/** 兼容旧代码：以前整个 App 都把这个类型叫 Wallpaper。 */
typealias Wallpaper = ImageItem

/**
 * wallhaven 接口里的 `source` 是「作者原站地址」（例如 https://www.artstation.com/xxx），
 * 跟我们用来区分图源的 [ImageItem.source] 同名，反序列化时会把这条 URL 写进 source。
 * 一旦发生，详情页路由就变成 `detail/https://…` 匹配不到直接崩，所以统一纠正回 wallhaven。
 * 本地收藏/历史里已经存下的脏数据也用它兜一下。
 */
fun ImageItem.withValidSource(): ImageItem =
    if (source == SOURCE_WALLHAVEN || source == SOURCE_PIXIV) this else copy(source = SOURCE_WALLHAVEN)

@Serializable
data class Thumbs(
    val large: String = "",
    val original: String = "",
    val small: String = "",
)

@Serializable
data class Uploader(
    val username: String = "",
    val group: String? = null,
)

@Serializable
data class Tag(
    val id: Int = 0,
    val name: String = "",
    val alias: String = "",
    @SerialName("category_id") val categoryId: Int = 0,
    val category: String = "",
    val purity: String = "",
)

@Serializable
data class Meta(
    @SerialName("current_page") val currentPage: Int = 1,
    @SerialName("last_page") val lastPage: Int = 1,
    @SerialName("per_page") val perPage: Int = 24,
    val total: Int = 0,
    val query: String? = null,
    val seed: String? = null,
)

@Serializable
data class SearchResponse(
    val data: List<ImageItem> = emptyList(),
    val meta: Meta = Meta(),
)

@Serializable
data class SingleResponse(
    val data: ImageItem = ImageItem(),
)
