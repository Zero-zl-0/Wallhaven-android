package com.wallhaven.browser.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * pixiv 登录状态的全局入口。
 *
 * UI 用它判断要不要显示 R-18 / 关注 / P站收藏；PixivApi 用它给请求加 Cookie
 * 和写操作需要的 x-csrf-token。启动时由 WhApplication 从 PixivAccountStore 载入。
 */
object PixivAuth {

    var cookies by mutableStateOf("")
        private set
    var userId by mutableStateOf("")
        private set
    var userName by mutableStateOf("")
        private set
    var avatarUrl by mutableStateOf("")
        private set
    var csrfToken by mutableStateOf("")
        private set

    val loggedIn: Boolean
        get() = cookies.isNotBlank() && userId.isNotBlank()

    fun load(store: PixivAccountStore) {
        cookies = store.cookies
        userId = store.userId
        userName = store.userName
        avatarUrl = store.avatarUrl
        csrfToken = store.csrfToken
    }

    fun update(
        cookies: String,
        userId: String,
        userName: String,
        avatarUrl: String,
        csrfToken: String,
    ) {
        this.cookies = cookies
        this.userId = userId
        this.userName = userName
        this.avatarUrl = avatarUrl
        this.csrfToken = csrfToken
    }

    /** WebView 里可能又种了 yuid_b / cf_clearance 之类的 Cookie，同步回来。 */
    fun updateCookies(cookies: String) {
        if (cookies.isBlank()) return
        this.cookies = cookies
    }

    fun clear() {
        cookies = ""
        userId = ""
        userName = ""
        avatarUrl = ""
        csrfToken = ""
    }
}
