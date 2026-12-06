package com.wallhaven.browser.data

import com.wallhaven.browser.util.AppLog
import com.wallhaven.browser.util.PreferIpv4Dns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 登录成功后从 pixiv 读到的账号信息。 */
data class PixivSelf(
    val userId: String,
    val name: String,
    val avatarUrl: String,
    val csrfToken: String,
    val premium: Boolean,
    /** 带上了服务端 Set-Cookie 合并后的完整 Cookie 头。 */
    val cookies: String,
)

data class PixivExtra(
    val following: Int = 0,
    val followers: Int = 0,
)

sealed interface PixivSelfResult {
    data class Success(val self: PixivSelf) : PixivSelfResult
    /** Cookie 有效但账号没登录（或已经失效）。 */
    data object NotLoggedIn : PixivSelfResult
    data class Error(val message: String) : PixivSelfResult
}

/**
 * 用 WebView 登录后拿到的会话 Cookie 校验账号。
 *
 * pixiv 的 `/ajax/user/self` 在未登录时返回 `userData: null`，登录后返回用户信息
 * 和一个 CSRF token；页面里所有写操作（加收藏等）都要带这个 token 和用户 ID。
 * 这里同时负责把响应里的 Set-Cookie 合并回 Cookie 头。
 */
class PixivSession(private val store: PixivAccountStore) {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .dns(PreferIpv4Dns)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    suspend fun check(cookieOverride: String? = null): PixivSelfResult = withContext(Dispatchers.IO) {
        val cookie = cookieOverride?.takeIf { it.isNotBlank() } ?: store.cookies
        if (cookie.isBlank()) return@withContext PixivSelfResult.NotLoggedIn
        val request = Request.Builder()
            .url("https://www.pixiv.net/ajax/user/self")
            .header("User-Agent", PixivApi.USER_AGENT)
            .header("Accept", "application/json, text/plain, */*")
            .header("Accept-Language", "zh-CN,zh;q=0.9,ja;q=0.8,en;q=0.7")
            .header("Referer", "https://www.pixiv.net/")
            .header("Cookie", cookie)
            .get()
            .build()
        val startedAt = System.currentTimeMillis()
        try {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                val mergedCookie = response.headers("Set-Cookie").fold(cookie) { acc, header ->
                    AccountStore.mergeCookie(acc, header)
                }
                val elapsed = System.currentTimeMillis() - startedAt
                if (!response.isSuccessful) {
                    AppLog.warn("PixivAuth", "校验登录 HTTP ${response.code} (${elapsed}ms)")
                    return@withContext when (response.code) {
                        401, 403 -> PixivSelfResult.NotLoggedIn
                        else -> PixivSelfResult.Error("pixiv 返回 HTTP ${response.code}")
                    }
                }
                val root = runCatching { json.parseToJsonElement(body) }.getOrNull()
                    ?: return@withContext PixivSelfResult.Error("pixiv 返回内容异常（可能被网络拦截）")
                val obj = root.asObject()
                    ?: return@withContext PixivSelfResult.Error("pixiv 返回内容异常")
                if (obj["error"].bool()) {
                    val message = obj["message"].str()
                    AppLog.warn("PixivAuth", "校验登录接口报错：$message")
                    return@withContext if (message.contains("login", true) ||
                        message.contains("ログイン") ||
                        message.contains("登录")
                    ) {
                        PixivSelfResult.NotLoggedIn
                    } else {
                        PixivSelfResult.Error(message.ifBlank { "pixiv 接口返回错误" })
                    }
                }
                val userData = obj["userData"].asObject()
                if (userData == null) {
                    AppLog.debug("PixivAuth", "未登录（userData=null）")
                    return@withContext PixivSelfResult.NotLoggedIn
                }
                // 兼容几种可能的返回结构：直接是 self，或 self 包在 userData 里
                val user = if (userData["id"] != null || userData["userId"] != null) {
                    userData
                } else {
                    userData["self"].asObject() ?: userData
                }
                val userId = user["id"].str().ifBlank { user["userId"].str() }
                val userName = user["name"].str().ifBlank { user["userName"].str() }
                val avatar = user["profileImageUrl"].str()
                    .ifBlank { user["imageBig"].str() }
                    .ifBlank { user["image"].str() }
                val token = obj["token"].str().ifBlank { user["token"].str() }
                if (userId.isBlank()) {
                    AppLog.warn("PixivAuth", "已登录但读不到 userId，userData key=${user.keys.take(12)}")
                    return@withContext PixivSelfResult.Error("pixiv 登录成功但读不到用户 ID（接口可能已改版）")
                }
                AppLog.info("PixivAuth", "登录有效：$userName（id=$userId，token=${if (token.isBlank()) "无" else "有"}）")
                PixivSelfResult.Success(
                    PixivSelf(
                        userId = userId,
                        name = userName,
                        avatarUrl = avatar,
                        csrfToken = token,
                        premium = user["premium"].bool() || obj["premium"].bool(),
                        cookies = mergedCookie,
                    ),
                )
            }
        } catch (e: IOException) {
            AppLog.warn("PixivAuth", "校验登录失败：${e.javaClass.simpleName}: ${e.message}")
            PixivSelfResult.Error(e.pixivFriendlyMessage())
        }
    }

    /** 关注数 / 粉丝数，设置页展示用；失败时返回 null，不影响登录状态。 */
    suspend fun extra(): PixivExtra? = withContext(Dispatchers.IO) {
        val cookie = store.cookies
        if (cookie.isBlank()) return@withContext null
        val request = Request.Builder()
            .url("https://www.pixiv.net/ajax/user/extra")
            .header("User-Agent", PixivApi.USER_AGENT)
            .header("Accept", "application/json, text/plain, */*")
            .header("Referer", "https://www.pixiv.net/")
            .header("Cookie", cookie)
            .get()
            .build()
        runCatching {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                val obj = json.parseToJsonElement(body).asObject() ?: return@use null
                if (obj["error"].bool()) return@use null
                val extra = obj["body"].asObject() ?: return@use null
                PixivExtra(
                    following = extra["following"].int(),
                    followers = extra["followers"].int(),
                )
            }
        }.getOrElse {
            AppLog.debug("PixivAuth", "读取关注数失败：${it.javaClass.simpleName}")
            null
        }
    }

    private fun JsonElement?.asObject(): JsonObject? = this as? JsonObject

    private fun JsonElement?.str(): String {
        val primitive = this as? JsonPrimitive ?: return ""
        if (primitive is JsonNull) return ""
        return primitive.content
    }

    private fun JsonElement?.int(): Int = str().toIntOrNull() ?: 0
    private fun JsonElement?.bool(): Boolean = str().equals("true", ignoreCase = true)
}
