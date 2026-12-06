package com.wallhaven.browser.data

import android.content.Context
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import kotlinx.coroutines.delay
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

data class PicaComic(val id: String, val title: String, val cover: String, val author: String = "")
data class PicaChapter(val id: String, val title: String)
class PicaRateLimitException(val retryAfterSeconds: Long) : java.io.IOException(
    "哔咔接口正在限流，请等待 ${retryAfterSeconds} 秒后再试。连续登录尝试可能延长限制时间。",
)
object PicaApi {
    private val apiHosts = listOf("picaapi.picacomic.com", "picaapi.go2778.com", "picaapi.acbbb.com")
    @Volatile private var preferredHostIndex = 0
    private const val API_KEY = "C69BAF41DA5ABD1FFEDC6D2FEA56B"
    private const val SIGN_KEY = "~d}\$Q7\$eIni=V)9\\RK/P.RM4;9[7|@/CA}b~OW!3?EV`:<>M7pddUBL5n|0/*Cn"
    private val client = OkHttpClient()
    private val json = Json { ignoreUnknownKeys = true }
    private var token: String = ""
    fun init(context: Context) { token = context.getSharedPreferences("pica_session", Context.MODE_PRIVATE).getString("token", "").orEmpty() }
    fun hasSession() = token.isNotBlank()
    fun logout(context: Context) { token = ""; context.getSharedPreferences("pica_session", Context.MODE_PRIVATE).edit().clear().apply() }
    suspend fun login(context: Context, account: String, password: String) {
        // Pica's sign-in API names this property `email`, but the official web login
        // accepts the account name as well as an email address.
        val root = request("POST", "auth/sign-in", buildJsonObject { put("email", account); put("password", password) }, false)
        token = root["data"]?.jsonObject?.get("token")?.jsonPrimitive?.contentOrNull.orEmpty()
        if (token.isBlank()) error("登录失败：哔咔未返回会话令牌")
        context.getSharedPreferences("pica_session", Context.MODE_PRIVATE).edit().putString("token", token).apply()
    }
    suspend fun search(keyword: String, page: Int): List<PicaComic> {
        val root = request("POST", "comics/advanced-search?page=$page", buildJsonObject { put("keyword", keyword); put("sort", "dd") })
        val docs = root["data"]!!.jsonObject["comics"]!!.jsonObject["docs"]!!.jsonArray
        return docs.map { parseComic(it.jsonObject) }
    }
    suspend fun searchItems(keyword: String, page: Int): List<ImageItem> = search(keyword, page).map { c ->
        ImageItem(source = SOURCE_PICA, id = c.id, title = c.title, authorName = c.author, path = c.cover, originalUrl = c.cover,
            thumbs = Thumbs(large = c.cover, original = c.cover, small = c.cover), illustType = 1, pageCount = 1)
    }
    suspend fun latest(page: Int): List<ImageItem> {
        val path = "comics?page=$page&s=dd"
        val docs = request("GET", path)["data"]!!.jsonObject["comics"]!!.jsonObject["docs"]!!.jsonArray
        return docs.map { parseComic(it.jsonObject) }.map { c -> ImageItem(source = SOURCE_PICA, id = c.id, title = c.title, authorName = c.author,
            path = c.cover, originalUrl = c.cover, thumbs = Thumbs(large = c.cover, original = c.cover, small = c.cover), illustType = 1) }
    }
    suspend fun comic(id: String): Pair<PicaComic, List<PicaChapter>> {
        val root = request("GET", "comics/$id")
        val o = root["data"]!!.jsonObject["comic"]!!.jsonObject
        val chapters = mutableListOf<PicaChapter>(); var page = 1
        while (page <= 20) {
            val eps = request("GET", "comics/$id/eps?page=$page")["data"]!!.jsonObject["eps"]!!.jsonObject
            eps["docs"]!!.jsonArray.forEach { e -> e.jsonObject.let { chapters += PicaChapter(it["_id"]!!.jsonPrimitive.content, it["title"]!!.jsonPrimitive.content) } }
            if ((eps["pages"]?.jsonPrimitive?.intOrNull ?: page) <= page) break
            page++
        }
        return parseComic(o) to chapters
    }
    suspend fun pages(comicId: String, chapterId: String): List<String> {
        val result = mutableListOf<String>(); var page = 1
        while (page <= 100) {
            val suffix = "comics/$comicId/eps/$chapterId/pages?page=$page"
            val data = request("GET", suffix)["data"]!!.jsonObject
            val pageSet = data["pages"]!!.jsonObject
            pageSet["docs"]!!.jsonArray.forEach { p ->
                p.jsonObject["media"]?.jsonObject?.let { m -> result += m["fileServer"]!!.jsonPrimitive.content + "/static/" + m["path"]!!.jsonPrimitive.content }
            }
            if ((pageSet["pages"]?.jsonPrimitive?.intOrNull ?: page) <= page) break
            page++
        }
        return result
    }
    private fun parseComic(o: JsonObject): PicaComic {
        val thumb = o["thumb"]!!.jsonObject
        return PicaComic(o["_id"]!!.jsonPrimitive.content, o["title"]!!.jsonPrimitive.content,
            thumb["fileServer"]!!.jsonPrimitive.content + "/static/" + thumb["path"]!!.jsonPrimitive.content,
            o["author"]?.jsonPrimitive?.content.orEmpty())
    }
    private suspend fun request(method: String, path: String, body: JsonObject? = null, auth: Boolean = true): JsonObject {
        var rateWait = 0L
        var lastConnectionError: java.io.IOException? = null
        repeat(apiHosts.size) { retry ->
            val hostIndex = (preferredHostIndex + retry) % apiHosts.size
            val host = apiHosts[hostIndex]
            try {
                val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val nonce = UUID.randomUUID().toString().replace("-", ""); val time = System.currentTimeMillis() / 1000
        val data = (path + time + nonce + method + API_KEY).lowercase()
        val mac = Mac.getInstance("HmacSHA256"); mac.init(SecretKeySpec(SIGN_KEY.toByteArray(), "HmacSHA256"))
        val signature = mac.doFinal(data.toByteArray()).joinToString("") { "%02x".format(it) }
        val req = Request.Builder().url("https://$host/$path").header("api-key", API_KEY).header("accept", "application/vnd.picacomic.com.v1+json")
            .header("app-channel", "3").header("time", time.toString()).header("nonce", nonce).header("signature", signature)
            .header("app-version", "2.2.1.3.3.4").header("app-uuid", "defaultUuid").header("app-platform", "android")
            .header("app-build-version", "45").header("image-quality", "original")
            .header("content-type", "application/json; charset=UTF-8")
            .header("host", host)
            .header("user-agent", "okhttp/3.8.1").header("version", "v1.4.1")
            .apply { if (auth && token.isNotBlank()) header("authorization", token); if (body != null) post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType())) else if (method == "POST") post("{}".toRequestBody()) }
            .build()
        client.newCall(req).execute().use { response ->
            if (response.code == 429) return@withContext response.header("Retry-After")?.toLongOrNull() ?: (5L shl retry)
            if (!response.isSuccessful) error("哔咔请求失败：HTTP ${response.code}")
            return@withContext json.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
        }
                }
                if (result is JsonObject) {
                    preferredHostIndex = hostIndex
                    return result
                }
                rateWait = (result as Long).coerceIn(1L, 60L)
                if (retry < apiHosts.lastIndex) delay(rateWait * 1000L)
            } catch (e: java.io.IOException) {
                lastConnectionError = e
            }
        }
        if (rateWait > 0) throw PicaRateLimitException(rateWait)
        throw java.io.IOException("无法连接哔咔 API（已尝试备用线路）：${lastConnectionError?.message ?: "连接关闭"}", lastConnectionError)
    }
}
