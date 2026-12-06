package com.wallhaven.browser.data

import android.content.Context

/**
 * pixiv 网站的会话（Cookie）保存在本机，不上传。
 * 只存会话 Cookie、用户 ID、昵称、头像和 CSRF token，绝不保存密码。
 */
class PixivAccountStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("pixiv_account", Context.MODE_PRIVATE)

    var cookies: String
        get() = prefs.getString(KEY_COOKIES, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_COOKIES, value).apply()

    var userId: String
        get() = prefs.getString(KEY_USER_ID, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_USER_ID, value).apply()

    var userName: String
        get() = prefs.getString(KEY_USER_NAME, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_USER_NAME, value).apply()

    var avatarUrl: String
        get() = prefs.getString(KEY_AVATAR, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_AVATAR, value).apply()

    /** 写操作（加收藏等）要带的 x-csrf-token。 */
    var csrfToken: String
        get() = prefs.getString(KEY_CSRF, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_CSRF, value).apply()

    var loggedIn: Boolean
        get() = prefs.getBoolean(KEY_LOGGED_IN, false)
        set(value) = prefs.edit().putBoolean(KEY_LOGGED_IN, value).apply()

    fun clear() {
        prefs.edit().clear().apply()
    }

    private companion object {
        const val KEY_COOKIES = "cookies"
        const val KEY_USER_ID = "user_id"
        const val KEY_USER_NAME = "user_name"
        const val KEY_AVATAR = "avatar"
        const val KEY_CSRF = "csrf_token"
        const val KEY_LOGGED_IN = "logged_in"
    }
}
