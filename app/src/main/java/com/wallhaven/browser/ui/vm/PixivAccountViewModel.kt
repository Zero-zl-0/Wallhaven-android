package com.wallhaven.browser.ui.vm

import android.app.Application
import android.webkit.CookieManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.wallhaven.browser.data.PixivAccountStore
import com.wallhaven.browser.data.PixivApi
import com.wallhaven.browser.data.PixivAuth
import com.wallhaven.browser.data.PixivSelf
import com.wallhaven.browser.data.PixivSelfResult
import com.wallhaven.browser.data.PixivSession
import com.wallhaven.browser.data.Wallpaper
import com.wallhaven.browser.data.pixivFriendlyMessage
import com.wallhaven.browser.util.AppLog
import kotlinx.coroutines.launch

/**
 * pixiv 账号状态：登录 / 退出、P 站收藏、关注数。
 *
 * 登录方式与 wallhaven 一样是「App 内打开官网登录页」：
 * App 只拿会话 Cookie，绝不接触密码。登录成功后 Cookie 存本机，
 * 之后所有 pixiv 请求（搜索、R-18、关注、收藏）都会自动带上它。
 */
class PixivAccountViewModel(app: Application) : AndroidViewModel(app) {

    private val store = PixivAccountStore(app)
    private val session = PixivSession(store)

    var loggedIn by mutableStateOf(PixivAuth.loggedIn)
        private set
    var userId by mutableStateOf(PixivAuth.userId)
        private set
    var userName by mutableStateOf(PixivAuth.userName)
        private set
    var avatarUrl by mutableStateOf(PixivAuth.avatarUrl)
        private set
    var premium by mutableStateOf(false)
        private set
    var checking by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var followingCount by mutableStateOf(0)
        private set
    var followerCount by mutableStateOf(0)
        private set

    var bookmarks by mutableStateOf<List<Wallpaper>>(emptyList())
        private set
    var bookmarksLoading by mutableStateOf(false)
        private set
    var bookmarksLoadingMore by mutableStateOf(false)
        private set
    var bookmarksTotal by mutableStateOf(0)
        private set
    var bookmarksError by mutableStateOf<String?>(null)
        private set

    init {
        if (loggedIn) verify()
    }

    /** WebView 登录成功后把 Cookie 交过来校验并保存。 */
    fun loginWithCookies(cookie: String) {
        if (cookie.isBlank() || checking) return
        checking = true
        error = null
        viewModelScope.launch {
            when (val result = session.check(cookie)) {
                is PixivSelfResult.Success -> {
                    persist(result.self)
                    checking = false
                    refreshBookmarks()
                    refreshExtra()
                }
                PixivSelfResult.NotLoggedIn -> {
                    checking = false
                    error = "还没有登录成功：请先在页面里完成 pixiv 登录"
                }
                is PixivSelfResult.Error -> {
                    checking = false
                    error = result.message
                }
            }
        }
    }

    /** 登录页上的「检查登录状态」按钮。 */
    fun checkAgain() {
        if (checking) return
        verify()
    }

    private fun verify() {
        if (checking) return
        checking = true
        error = null
        viewModelScope.launch {
            when (val result = session.check()) {
                is PixivSelfResult.Success -> {
                    persist(result.self)
                    checking = false
                    refreshExtra()
                }
                PixivSelfResult.NotLoggedIn -> {
                    clearLocal()
                    checking = false
                    error = "pixiv 登录已失效，请重新登录"
                }
                is PixivSelfResult.Error -> {
                    checking = false
                    error = result.message
                }
            }
        }
    }

    private fun persist(self: PixivSelf) {
        store.cookies = self.cookies
        store.userId = self.userId
        store.userName = self.name
        store.avatarUrl = self.avatarUrl
        store.csrfToken = self.csrfToken
        store.loggedIn = true
        PixivAuth.update(self.cookies, self.userId, self.name, self.avatarUrl, self.csrfToken)
        loggedIn = true
        userId = self.userId
        userName = self.name
        avatarUrl = self.avatarUrl
        premium = self.premium
        error = null
        AppLog.info("PixivAuth", "已保存 pixiv 会话：${self.name}（${self.userId}）")
    }

    /**
     * 把 WebView 里最新的 Cookie 同步回来。
     * 网页在登录后还会种 yuid_b / cf_clearance 之类的 Cookie，同步过来能让后续请求更接近浏览器。
     */
    fun syncCookiesFromWebView() {
        if (!PixivAuth.loggedIn) return
        val cookie = CookieManager.getInstance().getCookie("https://www.pixiv.net").orEmpty()
        if (cookie.isBlank()) return
        store.cookies = cookie
        PixivAuth.updateCookies(cookie)
        AppLog.info(
            "PixivAuth",
            "已从 WebView 同步 Cookie：${cookie.split(';').size} 项",
        )
    }

    fun logout() {
        clearLocal()
        runCatching {
            val manager = CookieManager.getInstance()
            val cookie = manager.getCookie("https://www.pixiv.net").orEmpty()
            cookie.split(';').map { it.trim() }.filter { it.contains('=') }.forEach { pair ->
                val name = pair.substringBefore('=')
                manager.setCookie("https://www.pixiv.net", "$name=; Max-Age=0; path=/")
                manager.setCookie(
                    "https://www.pixiv.net",
                    "$name=; Max-Age=0; path=/; domain=.pixiv.net",
                )
            }
            manager.flush()
        }
        AppLog.info("PixivAuth", "已退出 pixiv 账号")
    }

    private fun clearLocal() {
        store.clear()
        PixivAuth.clear()
        loggedIn = false
        userId = ""
        userName = ""
        avatarUrl = ""
        premium = false
        bookmarks = emptyList()
        bookmarksTotal = 0
        bookmarksError = null
        followingCount = 0
        followerCount = 0
    }

    fun refreshExtra() {
        if (!loggedIn) return
        viewModelScope.launch {
            val extra = session.extra() ?: return@launch
            followingCount = extra.following
            followerCount = extra.followers
        }
    }

    fun refreshBookmarks() {
        if (!loggedIn || userId.isBlank() || bookmarksLoading) return
        bookmarksLoading = true
        bookmarksError = null
        viewModelScope.launch {
            try {
                val page = PixivApi.bookmarks(userId, offset = 0, limit = 48)
                bookmarks = page.data
                bookmarksTotal = page.meta.total
            } catch (e: Exception) {
                bookmarksError = e.pixivFriendlyMessage()
                AppLog.warn("PixivAuth", "读取 P 站收藏失败：${e.pixivFriendlyMessage()}")
            } finally {
                bookmarksLoading = false
            }
        }
    }

    fun loadMoreBookmarks() {
        if (!loggedIn || bookmarksLoading || bookmarksLoadingMore) return
        if (bookmarks.size >= bookmarksTotal) return
        bookmarksLoadingMore = true
        viewModelScope.launch {
            try {
                val page = PixivApi.bookmarks(userId, offset = bookmarks.size, limit = 48)
                val known = bookmarks.mapTo(HashSet()) { it.id }
                bookmarks = bookmarks + page.data.filterNot { known.contains(it.id) }
                bookmarksTotal = page.meta.total
            } catch (e: Exception) {
                bookmarksError = e.pixivFriendlyMessage()
            } finally {
                bookmarksLoadingMore = false
            }
        }
    }

    fun addBookmark(item: Wallpaper, onResult: (Boolean) -> Unit) {
        if (!loggedIn) {
            onResult(false)
            return
        }
        viewModelScope.launch {
            val ok = PixivApi.addBookmark(item.id)
            if (ok) {
                if (bookmarks.isNotEmpty()) refreshBookmarks()
            } else {
                error = "P 站收藏失败，稍后再试（详情见运行日志）"
            }
            onResult(ok)
        }
    }

    companion object {
        fun factory(app: Application) = viewModelFactory {
            initializer { PixivAccountViewModel(app) }
        }
    }
}
