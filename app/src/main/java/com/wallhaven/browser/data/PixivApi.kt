package com.wallhaven.browser.data

import com.wallhaven.browser.util.AppLog
import com.wallhaven.browser.util.PreferIpv4Dns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.time.OffsetDateTime
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

class PixivApiException(val code: Int, message: String) : IOException(message)

/** 一页图片的两种地址：预览用的 master1200 和下载用的原图。 */
data class PixivPageUrls(
    val preview: String = "",
    val original: String = "",
    val width: Int = 0,
    val height: Int = 0,
)

/** 详情页数据：作品本身 + 每一页的地址（多图作品才有意义）。 */
data class PixivIllustDetail(
    val item: ImageItem,
    val pages: List<PixivPageUrls> = emptyList(),
)

/** 搜索结果 + 相关标签（点击可以继续搜）。 */
data class PixivSearchResult(
    val response: SearchResponse = SearchResponse(),
    val relatedTags: List<Pair<String, String>> = emptyList(),
)

/** pixiv 作者资料，作者 ID 搜索和作者作品列表共用。 */
data class PixivUserProfile(
    val userId: String,
    val name: String,
    val avatarUrl: String = "",
    val comment: String = "",
    val following: Int = 0,
    val followers: Int = 0,
)

/**
 * pixiv 网页版（www.pixiv.net）的公共接口客户端。
 *
 * 只用不需要登录也能读的三个接口：
 *  - 排行榜 /ranking.php?...&format=json
 *  - 搜索   /ajax/search/artworks/{关键词}
 *  - 详情   /ajax/illust/{id} 与 /ajax/illust/{id}/pages
 *
 * 图片域名 i.pximg.net 会校验 Referer，所以图片请求（显示和下载）都要带
 * `Referer: https://www.pixiv.net/`，见 WhApplication 与 Downloader。
 */
object PixivApi {

    private const val BASE = "https://www.pixiv.net"

    /**
     * pixiv 的请求 UA 必须用「桌面浏览器」。
     *
     * 实测：`ranking.php?format=json` 对 Android / 手机版 Chrome 的 UA 会返回 17KB 的 HTML
     * 排行榜页面，对桌面 UA（以及 okhttp/curl 的 UA）才返回 JSON。所以这里统一用桌面 Chrome。
     */
    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/126.0.0.0 Safari/537.36"

    private val client: OkHttpClient = OkHttpClient.Builder()
        .dns(PreferIpv4Dns)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    /** pixiv 网页的一套图最多 500 张（10 页 × 50），这里保持一致。 */
    private const val RANK_PAGE_SIZE = 50

    // ------------------------------------------------------------------
    // 对外接口
    // ------------------------------------------------------------------

    /**
     * 排行榜。[mode] 支持 daily / weekly / monthly / rookie / original。
     * 注意原创榜必须用 `content=all`（`content=illust` 会 404）。
     * 未登录时 pixiv 会把 R-18 作品标成 is_masked，这里直接过滤掉。
     */
    suspend fun ranking(
        mode: String,
        page: Int,
        content: String = "illust",
        includeR18: Boolean = false,
    ): SearchResponse =
        withContext(Dispatchers.IO) {
            val url = "$BASE/ranking.php".toHttpUrl().newBuilder()
                .addQueryParameter("mode", mode)
                .addQueryParameter("content", content)
                .addQueryParameter("format", "json")
                .addQueryParameter("p", page.toString())
                .addQueryParameter("lang", "zh")
                .build()
            val root = fetch(url).asObject() ?: throw PixivApiException(200, "排行榜返回格式异常")
            val contents = root["contents"].asArray().orEmpty()
            val items = contents.mapNotNull { element ->
                element.asObject()?.let(::parseRankingItem)
            }.filterNot { !includeR18 && it.isRestricted }
            val rankTotal = root["rank_total"].int().takeIf { it > 0 } ?: (page * RANK_PAGE_SIZE)
            val lastPage = ((rankTotal + RANK_PAGE_SIZE - 1) / RANK_PAGE_SIZE).coerceAtLeast(1)
            AppLog.debug("Pixiv", "榜单 $mode 第 $page 页：原始 ${contents.size} 张，可用 ${items.size} 张")
            SearchResponse(
                data = items,
                meta = Meta(
                    currentPage = page,
                    lastPage = lastPage,
                    perPage = RANK_PAGE_SIZE,
                    total = rankTotal,
                ),
            )
        }

    /**
     * 关键词 / 标签搜索。[order] 支持 date_d（最新）、date（最旧）、popular_d（热门）。
     * [r18] 需要登录 pixiv 且账号设置允许 R-18，否则 pixiv 会返回错误。
     */
    suspend fun search(
        word: String,
        order: String = "date_d",
        page: Int = 1,
        r18: Boolean = false,
        category: String = "all",
    ): PixivSearchResult = withContext(Dispatchers.IO) {
        val keyword = word.trim()
        if (keyword.isBlank()) return@withContext PixivSearchResult()
        val endpoint = when (category) {
            "illust" -> "illustrations"
            "manga" -> "manga"
            else -> "artworks"
        }
        val apiType = when (category) {
            "illust" -> "illust_and_ugoira"
            "manga" -> "manga"
            else -> "all"
        }
        val url = "$BASE/ajax/search/$endpoint".toHttpUrl().newBuilder()
            .addPathSegment(keyword)
            .addQueryParameter("word", keyword)
            .addQueryParameter("order", order)
            .addQueryParameter("mode", if (r18) "r18" else "all")
            .addQueryParameter("p", page.toString())
            .addQueryParameter("s_mode", "s_tag_full")
            .addQueryParameter("type", apiType)
            .addQueryParameter("lang", "zh")
            .build()
        val root = fetch(url).asObject() ?: throw PixivApiException(200, "搜索返回格式异常")
        val body = root["body"].asObject() ?: JsonObject(emptyMap())
        val resultKey = when (category) {
            "illust" -> "illust"
            "manga" -> "manga"
            else -> "illustManga"
        }
        val illustManga = body[resultKey].asObject() ?: JsonObject(emptyMap())

        val translations = buildMap {
            body["tagTranslation"].asObject()?.forEach { (tag, value) ->
                val zh = value.asObject()?.get("zh").str()
                if (zh.isNotBlank()) put(tag, zh)
            }
        }
        val items = illustManga["data"].asArray().orEmpty().mapNotNull { element ->
            element.asObject()?.let { parseSearchItem(it, translations) }
        }.filterNot { !r18 && it.isRestricted }

        // relatedTags 是 pixiv 推荐的关联标签，带中文翻译时显示中文
        val related = body["relatedTags"].asArray().orEmpty()
            .mapNotNull { it.str().takeIf { tag -> tag.isNotBlank() } }
            .distinct()
            .take(14)
            .map { tag ->
                val zh = translations[tag].orEmpty()
                tag to zh.ifBlank { tag }
            }

        val total = illustManga["total"].int()
        val lastPage = illustManga["lastPage"].int().coerceAtLeast(1)
        AppLog.debug("Pixiv", "搜索「$keyword」第 $page 页：${items.size} 张 / 共 $total")
        PixivSearchResult(
            response = SearchResponse(
                data = items,
                meta = Meta(
                    currentPage = page,
                    lastPage = lastPage,
                    perPage = if (page == 1) maxOf(items.size, 1) else 60,
                    total = total,
                    query = keyword,
                ),
            ),
            relatedTags = related,
        )
    }

    /** 通过用户 ID 获取作者资料。 */
    suspend fun userProfile(rawUserId: String): PixivUserProfile = withContext(Dispatchers.IO) {
        val userId = extractNumericId(rawUserId, "users")
            ?: throw PixivApiException(400, "请输入有效的 pixiv 作者 ID")
        val url = "$BASE/ajax/user/$userId".toHttpUrl().newBuilder()
            .addQueryParameter("full", "1")
            .addQueryParameter("lang", "zh")
            .build()
        val root = fetch(url).asObject() ?: throw PixivApiException(200, "作者资料返回格式异常")
        val body = root["body"].asObject() ?: throw PixivApiException(404, "找不到这个 pixiv 作者")
        PixivUserProfile(
            userId = body["userId"].str().ifBlank { userId },
            name = body["name"].str().ifBlank { "pixiv 用户 $userId" },
            avatarUrl = body["imageBig"].str().ifBlank { body["image"].str() },
            comment = body["comment"].str(),
            following = body["following"].int(),
            followers = body["follower"].int().takeIf { it > 0 } ?: body["followers"].int(),
        )
    }

    /**
     * 按作者 ID 分页读取作品。Pixiv 作者页先返回作品 ID，再批量返回作品卡片数据；
     * [seed] 保存 ID 列表，避免每次翻页都重新请求完整作者作品清单。
     */
    suspend fun userWorks(
        rawUserId: String,
        page: Int,
        category: String,
        r18: Boolean,
        seed: String? = null,
    ): SearchResponse = withContext(Dispatchers.IO) {
        val userId = extractNumericId(rawUserId, "users")
            ?: throw PixivApiException(400, "请输入有效的 pixiv 作者 ID")
        val pageSize = 30
        val workIds = seed?.split(',')?.mapNotNull { encoded ->
            val parts = encoded.split(':', limit = 2)
            if (parts.size == 2 && parts[1].isNotBlank()) parts[0] to parts[1] else null
        } ?: run {
            val url = "$BASE/ajax/user/$userId/profile/all".toHttpUrl().newBuilder()
                .addQueryParameter("lang", "zh")
                .build()
            val root = fetch(url).asObject() ?: throw PixivApiException(200, "作者作品列表返回格式异常")
            val body = root["body"].asObject() ?: JsonObject(emptyMap())
            val illustIds = body["illusts"].asObject()?.keys.orEmpty().map { "illust" to it }
            val mangaIds = body["manga"].asObject()?.keys.orEmpty().map { "manga" to it }
            (illustIds + mangaIds).distinctBy { it.second }.sortedByDescending { it.second.toLongOrNull() ?: 0L }
        }
        val selected = workIds.filter { (type, _) -> category == "all" || type == category }
        val total = selected.size
        val lastPage = ((total + pageSize - 1) / pageSize).coerceAtLeast(1)
        val pageIds = selected.drop((page - 1) * pageSize).take(pageSize)
        val rawWorks = mutableMapOf<String, JsonObject>()
        pageIds.groupBy { it.first }.forEach { (workCategory, entries) ->
            if (entries.isEmpty()) return@forEach
            val urlBuilder = "$BASE/ajax/user/$userId/profile/illusts".toHttpUrl().newBuilder()
                .addQueryParameter("work_category", workCategory)
                .addQueryParameter("is_first_page", if (page == 1) "1" else "0")
                .addQueryParameter("lang", "zh")
            entries.forEach { (_, id) -> urlBuilder.addQueryParameter("ids[]", id) }
            val root = fetch(urlBuilder.build()).asObject() ?: return@forEach
            root["body"].asObject()?.get("works").asObject()?.forEach { (id, value) ->
                value.asObject()?.let { rawWorks[id] = it }
            }
        }
        val items = pageIds.mapNotNull { (_, id) ->
            val work = rawWorks[id] ?: return@mapNotNull null
            val normalized = if (work["id"].str().isNotBlank()) work else buildJsonObject {
                work.forEach { (key, value) -> put(key, value) }
                put("id", id)
            }
            parseSearchItem(normalized, emptyMap())
        }.filterNot { !r18 && it.isRestricted }
        SearchResponse(
            data = items,
            meta = Meta(
                currentPage = page,
                lastPage = lastPage,
                perPage = pageSize,
                total = total,
                seed = workIds.joinToString(",") { (type, id) -> "$type:$id" },
            ),
        )
    }

    /** 通过作品 ID 直接查找单个作品，支持粘贴作品 URL。 */
    suspend fun illustByInput(input: String, r18: Boolean): SearchResponse = withContext(Dispatchers.IO) {
        val id = extractNumericId(input, "artworks")
            ?: throw PixivApiException(400, "请输入有效的 pixiv 作品 ID")
        val item = illust(id).item
        if (!r18 && item.isRestricted) SearchResponse()
        else SearchResponse(
            data = listOf(item),
            meta = Meta(currentPage = 1, lastPage = 1, perPage = 1, total = 1, query = id),
        )
    }

    /** 作品详情 + 每一页的原图/预览图。 */
    suspend fun illust(id: String): PixivIllustDetail = withContext(Dispatchers.IO) {
        val url = "$BASE/ajax/illust/$id".toHttpUrl().newBuilder()
            .addQueryParameter("lang", "zh")
            .build()
        val root = fetch(url).asObject() ?: throw PixivApiException(200, "详情返回格式异常")
        val body = root["body"].asObject() ?: throw PixivApiException(404, "找不到这个作品（可能已被删除或设为私密）")
        val item = parseDetailItem(body)
        val pages = if (item.pageCount > 1) {
            runCatching { fetchPages(id) }.getOrElse { error ->
                AppLog.warn("Pixiv", "读取 $id 的分页失败，只显示第一页：${error.javaClass.simpleName}")
                emptyList()
            }
        } else {
            emptyList()
        }
        PixivIllustDetail(
            item = item,
            pages = pages.ifEmpty {
                listOf(PixivPageUrls(preview = item.previewUrl, original = item.fullUrl))
            },
        )
    }

    /** 单独拿一套图每一页的地址（下载全部时也会用到）。 */
    suspend fun pages(id: String): List<PixivPageUrls> = withContext(Dispatchers.IO) {
        fetchPages(id)
    }

    /** 登录后：关注画师的新作，按页加载。 */
    suspend fun following(page: Int = 1, r18: Boolean = false): SearchResponse =
        withContext(Dispatchers.IO) {
            val url = "$BASE/ajax/follow_latest/illust".toHttpUrl().newBuilder()
                .addQueryParameter("mode", if (r18) "r18" else "all")
                .addQueryParameter("p", page.toString())
                .addQueryParameter("lang", "zh")
                .build()
            val root = fetch(url).asObject() ?: throw PixivApiException(200, "关注列表返回格式异常")
            val body = root["body"].asObject() ?: JsonObject(emptyMap())
            val pageData = body["page"].asObject()
            val items = body["thumbnails"].asObject()?.get("illust").asArray().orEmpty()
                .mapNotNull { element -> element.asObject()?.let { parseSearchItem(it, emptyMap()) } }
                .filterNot { !r18 && it.isRestricted }
            val isLast = pageData?.get("isLastPage").bool() ?: items.isEmpty()
            AppLog.debug("Pixiv", "关注新作第 $page 页：${items.size} 张，isLast=$isLast")
            SearchResponse(
                data = items,
                meta = Meta(
                    currentPage = page,
                    lastPage = if (isLast) page else page + 1,
                    perPage = items.size.coerceAtLeast(1),
                    total = 0,
                ),
            )
        }

    /** 登录后：账号的 P 站收藏（按 offset 翻页，本 App 每页 48 张）。 */
    suspend fun bookmarks(
        userId: String,
        offset: Int = 0,
        limit: Int = 48,
    ): SearchResponse = withContext(Dispatchers.IO) {
        if (userId.isBlank()) throw PixivApiException(401, "还没有登录 pixiv")
        val pageSize = limit.coerceAtLeast(1)
        val url = "$BASE/ajax/user/$userId/illusts/bookmarks".toHttpUrl().newBuilder()
            .addQueryParameter("tag", "")
            .addQueryParameter("offset", offset.toString())
            .addQueryParameter("limit", pageSize.toString())
            .addQueryParameter("rest", "show")
            .addQueryParameter("lang", "zh")
            .build()
        val root = fetch(url).asObject() ?: throw PixivApiException(200, "收藏返回格式异常")
        val body = root["body"].asObject() ?: JsonObject(emptyMap())
        val items = body["works"].asArray().orEmpty().mapNotNull { element ->
            element.asObject()?.let { parseSearchItem(it, emptyMap()) }
        }
        val total = body["total"].int()
        val page = offset / pageSize + 1
        val lastPage = ((total + pageSize - 1) / pageSize).coerceAtLeast(1)
        AppLog.debug("Pixiv", "P 站收藏 offset=$offset：${items.size} 张 / 共 $total")
        SearchResponse(
            data = items,
            meta = Meta(currentPage = page, lastPage = lastPage, perPage = pageSize, total = total),
        )
    }

    /** 登录后：把作品加入 P 站收藏（公开收藏）。 */
    suspend fun addBookmark(illustId: String, privateBookmark: Boolean = false): Boolean =
        withContext(Dispatchers.IO) {
            val payload = buildJsonObject {
                put("illust_id", illustId)
                put("restrict", if (privateBookmark) 1 else 0)
                put("comment", "")
                put("tags", JsonArray(emptyList()))
            }
            try {
                postJson("/ajax/illusts/bookmarks/add", payload)
                AppLog.info("Pixiv", "已把 $illustId 加入 P 站收藏")
                true
            } catch (e: Exception) {
                AppLog.error("Pixiv", "收藏 $illustId 失败：${e.pixivFriendlyMessage()}", e)
                false
            }
        }

    // ------------------------------------------------------------------
    // 解析
    // ------------------------------------------------------------------

    private fun fetchPages(id: String): List<PixivPageUrls> {
        val url = "$BASE/ajax/illust/$id/pages".toHttpUrl().newBuilder()
            .addQueryParameter("lang", "zh")
            .build()
        val root = fetch(url)
        val array = root.asObject()?.get("body").asArray().orEmpty()
        return array.mapNotNull { element ->
            val urls = element.asObject()?.get("urls").asObject() ?: return@mapNotNull null
            val preview = urls["regular"].str().ifBlank { urls["small"].str() }
            val original = urls["original"].str().ifBlank { preview }
            if (preview.isBlank() && original.isBlank()) return@mapNotNull null
            PixivPageUrls(
                preview = preview,
                original = original,
                width = element.asObject()?.get("width").int() ?: 0,
                height = element.asObject()?.get("height").int() ?: 0,
            )
        }
    }

    private fun parseRankingItem(obj: JsonObject): ImageItem? {
        val id = obj["illust_id"].str()
        if (id.isBlank()) return null
        val thumb = obj["url"].str()
        val regular = masterUrlFromThumb(thumb)
        val masked = obj["is_masked"].bool()
        val sexual = obj["illust_content_type"].asObject()?.get("sexual").int() ?: 0
        val pageCount = obj["illust_page_count"].str().toIntOrNull()?.coerceAtLeast(1) ?: 1
        val title = obj["title"].str()
        val tags = obj["tags"].asArray().orEmpty()
            .mapNotNull { it.str().takeIf { name -> name.isNotBlank() } }
        return ImageItem(
            source = SOURCE_PIXIV,
            id = id,
            url = "$BASE/artworks/$id",
            shortUrl = "$BASE/artworks/$id",
            views = obj["view_count"].int(),
            purity = if (sexual > 0 || masked) "nsfw" else "sfw",
            category = if (obj["illust_type"].str() == "1") "manga" else "illust",
            dimensionX = obj["width"].int(),
            dimensionY = obj["height"].int(),
            createdAt = epochToUtc(obj["illust_upload_timestamp"].long()),
            path = regular,
            originalUrl = regular,
            thumbs = Thumbs(large = regular, original = regular, small = thumb),
            tags = tags.map { Tag(name = it) },
            title = title,
            authorId = obj["user_id"].str(),
            authorName = obj["user_name"].str(),
            pageCount = pageCount,
            illustType = obj["illust_type"].str().toIntOrNull() ?: 0,
            rank = obj["rank"].int(),
            isMasked = masked,
            xRestrict = if (sexual > 0) 1 else 0,
        )
    }

    private fun parseSearchItem(obj: JsonObject, translations: Map<String, String>): ImageItem? {
        val id = obj["id"].str()
        if (id.isBlank()) return null
        val thumb = obj["url"].str()
        val regular = masterUrlFromThumb(thumb)
        val xRestrict = obj["xRestrict"].int()
        val masked = obj["isMasked"].bool()
        val bookmark = obj["bookmarkData"].asObject()
        val tags = obj["tags"].asArray().orEmpty()
            .mapNotNull { it.str().takeIf { name -> name.isNotBlank() } }
        return ImageItem(
            source = SOURCE_PIXIV,
            id = id,
            url = "$BASE/artworks/$id",
            shortUrl = "$BASE/artworks/$id",
            purity = if (xRestrict > 0 || masked) "nsfw" else "sfw",
            category = if (obj["illustType"].int() == 1) "manga" else "illust",
            dimensionX = obj["width"].int(),
            dimensionY = obj["height"].int(),
            createdAt = isoToUtc(obj["createDate"].str()),
            path = regular,
            originalUrl = regular,
            thumbs = Thumbs(large = regular, original = regular, small = thumb),
            tags = tags.map { Tag(name = it, alias = translations[it].orEmpty()) },
            title = obj["title"].str(),
            authorId = obj["userId"].str(),
            authorName = obj["userName"].str(),
            pageCount = obj["pageCount"].int().coerceAtLeast(1),
            illustType = obj["illustType"].int(),
            isMasked = masked,
            xRestrict = xRestrict,
            bookmarked = bookmark != null,
            bookmarkId = bookmark?.get("id").str().orEmpty(),
            bookmarkPrivate = bookmark?.get("private").bool() ?: false,
        )
    }

    private fun parseDetailItem(body: JsonObject): ImageItem {
        val id = body["illustId"].str().ifBlank { body["id"].str() }
        val urls = body["urls"].asObject() ?: JsonObject(emptyMap())
        val regular = urls["regular"].str()
        val original = urls["original"].str().ifBlank { regular }
        val thumb = urls["thumb"].str().ifBlank { urls["small"].str() }
        val tagObject = body["tags"].asObject()
        val tags = tagObject?.get("tags").asArray().orEmpty().mapNotNull { element ->
            val tag = element.asObject() ?: return@mapNotNull null
            val name = tag["tag"].str()
            if (name.isBlank()) return@mapNotNull null
            val english = tag["translation"].asObject()?.get("en").str().orEmpty()
            Tag(
                name = name,
                alias = if (english.isNotBlank() && english != name) english else "",
                purity = if (tag["locked"].bool()) "locked" else "",
            )
        }
        val xRestrict = body["xRestrict"].int()
        val bookmark = body["bookmarkData"].asObject()
        return ImageItem(
            source = SOURCE_PIXIV,
            id = id,
            url = "$BASE/artworks/$id",
            shortUrl = "$BASE/artworks/$id",
            views = body["viewCount"].int(),
            favorites = body["bookmarkCount"].int(),
            purity = if (xRestrict > 0) "nsfw" else "sfw",
            category = if (body["illustType"].int() == 1) "manga" else "illust",
            dimensionX = body["width"].int(),
            dimensionY = body["height"].int(),
            createdAt = isoToUtc(body["createDate"].str()),
            path = original,
            originalUrl = original,
            thumbs = Thumbs(large = regular, original = regular, small = thumb),
            tags = tags,
            title = body["illustTitle"].str().ifBlank { body["title"].str() },
            authorId = body["userId"].str(),
            authorName = body["userName"].str(),
            authorAccount = body["userAccount"].str(),
            pageCount = body["pageCount"].int().coerceAtLeast(1),
            illustType = body["illustType"].int(),
            descriptionText = body["description"].str(),
            xRestrict = xRestrict,
            aiType = body["aiType"].int(),
            isMasked = body["isMasked"].bool(),
            bookmarked = bookmark != null,
            bookmarkId = bookmark?.get("id").str().orEmpty(),
            bookmarkPrivate = bookmark?.get("private").bool() ?: false,
        )
    }

    /** 榜单/搜索只给缩略图地址，这里把它换成同作品的 master1200（未裁切的预览图）。 */
    private fun masterUrlFromThumb(thumb: String): String {
        if (thumb.isBlank()) return ""
        var url = thumb.trim()
        url = url.replace(Regex("^https://i\\.pximg\\.net/c/[^/]+/"), "https://i.pximg.net/")
        url = url.replace("/custom-thumb/", "/img-master/")
        url = url.replace(Regex("_custom\\d+\\.([A-Za-z0-9]+)$"), "_master1200.$1")
        url = url.replace(Regex("_square\\d+\\.([A-Za-z0-9]+)$"), "_master1200.$1")
        return url
    }

    private fun extractNumericId(input: String, path: String): String? {
        val value = input.trim()
        if (value.matches(Regex("\\d+"))) return value
        return Regex("(?:^|/)${Regex.escape(path)}/(\\d+)(?:[/?#].*)?$", RegexOption.IGNORE_CASE)
            .find(value)?.groupValues?.getOrNull(1)
    }

    private fun epochToUtc(seconds: Long): String {
        if (seconds <= 0) return ""
        return formatUtc(Date(seconds * 1000L))
    }

    private fun isoToUtc(raw: String): String {
        if (raw.isBlank()) return ""
        return runCatching {
            formatUtc(Date.from(OffsetDateTime.parse(raw).toInstant()))
        }.getOrDefault(raw.take(19).replace('T', ' '))
    }

    private fun formatUtc(date: Date): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(date)

    // ------------------------------------------------------------------
    // 网络
    // ------------------------------------------------------------------

    private fun fetch(url: HttpUrl): JsonElement {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json, text/plain, */*")
            .header("Accept-Language", "zh-CN,zh;q=0.9,ja;q=0.8,en;q=0.7")
            .header("Referer", "$BASE/")
        if (PixivAuth.cookies.isNotBlank()) builder.header("Cookie", PixivAuth.cookies)
        val shortUrl = url.toString().removePrefix(BASE).take(220)
        AppLog.debug("Pixiv", "GET $shortUrl")
        return execute(builder.get().build(), "GET $shortUrl")
    }

    /**
     * 写操作（P 站收藏等）要带 CSRF token 和用户 ID，pixiv 前端也是这么发的。
     * 见 https://github.com/daydreamer-json/pixiv-ajax-api-docs 的 Add artwork to bookmarks。
     */
    private fun postJson(path: String, payload: JsonObject): JsonElement {
        val builder = Request.Builder()
            .url("$BASE$path")
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json, text/plain, */*")
            .header("Accept-Language", "zh-CN,zh;q=0.9,ja;q=0.8,en;q=0.7")
            .header("Referer", "$BASE/")
            .header("Content-Type", "application/json")
        if (PixivAuth.cookies.isNotBlank()) builder.header("Cookie", PixivAuth.cookies)
        if (PixivAuth.csrfToken.isNotBlank()) builder.header("x-csrf-token", PixivAuth.csrfToken)
        if (PixivAuth.userId.isNotBlank()) builder.header("x-user-id", PixivAuth.userId)
        val body = payload.toString().toRequestBody("application/json".toMediaType())
        val shortUrl = path.take(220)
        AppLog.debug("Pixiv", "POST $shortUrl")
        return execute(builder.post(body).build(), "POST $shortUrl")
    }

    private fun execute(request: Request, label: String): JsonElement {
        val startedAt = System.currentTimeMillis()
        try {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                val elapsed = System.currentTimeMillis() - startedAt
                if (!response.isSuccessful) {
                    val serverMessage = runCatching {
                        json.parseToJsonElement(body).asObject()?.get("message").str()
                    }.getOrNull().orEmpty()
                    AppLog.error("Pixiv", "$label → HTTP ${response.code} $serverMessage (${elapsed}ms)")
                    throw PixivApiException(response.code, serverMessage.ifBlank { "HTTP ${response.code}" })
                }
                if (body.isBlank()) {
                    AppLog.error("Pixiv", "空响应：$label")
                    throw IOException("pixiv 返回了空内容")
                }
                val root = runCatching { json.parseToJsonElement(body) }.getOrElse {
                    AppLog.error(
                        "Pixiv",
                        "$label 返回的不是 JSON（HTTP ${response.code}, " +
                            "${response.header("Content-Type").orEmpty()}, ${body.take(160)}）",
                    )
                    throw PixivApiException(response.code, "pixiv 返回内容异常（可能被网络拦截）")
                }
                val obj = root.asObject()
                if (obj?.get("error").bool() == true) {
                    val message = obj?.get("message").str()
                    AppLog.error("Pixiv", "$label 接口报错：$message")
                    throw PixivApiException(response.code, message.ifBlank { "pixiv 接口返回错误" })
                }
                AppLog.debug("Pixiv", "$label → ${response.code} (${elapsed}ms)")
                return root
            }
        } catch (e: PixivApiException) {
            throw e
        } catch (e: IOException) {
            if (e !is UnknownHostException && e !is SocketTimeoutException) {
                AppLog.error("Pixiv", "$label 网络失败：${e.javaClass.simpleName}: ${e.message}")
            }
            throw e
        }
    }

    // ------------------------------------------------------------------
    // JSON 小工具
    // ------------------------------------------------------------------

    private fun JsonElement?.asObject(): JsonObject? = this as? JsonObject
    private fun JsonElement?.asArray(): JsonArray? = this as? JsonArray

    private fun JsonElement?.str(): String {
        val primitive = this as? JsonPrimitive ?: return ""
        if (primitive is JsonNull) return ""
        return primitive.content
    }

    private fun JsonElement?.int(): Int = str().toIntOrNull() ?: 0
    private fun JsonElement?.long(): Long = str().toLongOrNull() ?: 0L
    private fun JsonElement?.bool(): Boolean = str().equals("true", ignoreCase = true)
}

/** 按来源给出人话错误提示。 */
fun Throwable.friendlyMessage(source: String): String =
    if (source == SOURCE_PIXIV) pixivFriendlyMessage() else friendlyMessage()

fun Throwable.pixivFriendlyMessage(): String = when (this) {
    is PixivApiException -> when {
        code == 403 -> "pixiv 拒绝访问（403）：可能需要开启 VPN / 代理，或触发了风控"
        code == 404 -> "找不到这个作品（可能已被删除或设为私密）"
        code == 429 -> "请求太频繁了，等几十秒再试"
        code in 500..599 -> "pixiv 服务器出问题了（$code），稍后再试"
        message?.contains("R-18", ignoreCase = true) == true -> "这个内容需要登录 pixiv 才能查看"
        else -> message?.takeIf { it.isNotBlank() } ?: "pixiv 返回错误（HTTP $code）"
    }
    is UnknownHostException -> "解析不到 pixiv.net：手机网络连不上，请开启 VPN / 代理后再试"
    is SocketTimeoutException -> "连接 pixiv 超时：网络太慢或代理不通，请检查 VPN / 代理"
    is java.net.ConnectException -> "连接 pixiv 失败：pixiv.net 无法访问，请检查 VPN / 代理"
    is IOException -> "网络异常：${message ?: "未知错误"}"
    else -> message ?: "未知错误"
}

/** pixiv 的年龄限制作品：未登录时一律不显示。 */
private val ImageItem.isRestricted: Boolean
    get() = isMasked || xRestrict > 0 || purity == "nsfw"
