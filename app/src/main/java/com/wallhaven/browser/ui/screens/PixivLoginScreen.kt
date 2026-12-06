package com.wallhaven.browser.ui.screens

import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.wallhaven.browser.ui.components.IosButton
import com.wallhaven.browser.ui.components.IosButtonStyle
import com.wallhaven.browser.ui.components.LargeTitleHeader
import com.wallhaven.browser.ui.theme.Pal
import com.wallhaven.browser.ui.vm.PixivAccountViewModel

/** pixiv 手机上正常登录用的 UA（WebView 默认 UA 带 wv，容易被拦）。 */
private const val PIXIV_MOBILE_UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/126.0.0.0 Mobile Safari/537.36"

private fun hideIme(context: android.content.Context, webView: WebView) {
    runCatching { webView.clearFocus() }
    runCatching {
        val imm = context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE)
            as? android.view.inputmethod.InputMethodManager
        imm?.hideSoftInputFromWindow(webView.windowToken, 0)
    }
}

/**
 * pixiv 登录：App 内打开官网真实登录页，密码只输入给 pixiv，App 只保存会话 Cookie。
 * 登录成功（能读到 /ajax/user/self 的用户信息）后自动返回。
 */
@Composable
fun PixivLoginScreen(account: PixivAccountViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    var progress by remember { mutableFloatStateOf(0f) }
    var lastCheckedUrl by remember { mutableStateOf("") }
    var manualMessage by remember { mutableStateOf<String?>(null) }

    val webView = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            settings.builtInZoomControls = false
            settings.displayZoomControls = false
            settings.userAgentString = PIXIV_MOBILE_UA
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    progress = newProgress / 100f
                }
            }

            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    progress = 1f
                    // 登录成功后 pixiv 会跳回 www.pixiv.net；延迟 2 秒等页面 JS 把
                    // yuid_b / cf_clearance 之类的 Cookie 种好，再一起保存
                    val onPixiv = url.startsWith("https://www.pixiv.net")
                    val onLogin = url.contains("/login", ignoreCase = true) ||
                        url.contains("accounts.pixiv.net")
                    if (onPixiv && !onLogin && url != lastCheckedUrl) {
                        lastCheckedUrl = url
                        view.postDelayed(
                            {
                                val cookie = CookieManager.getInstance()
                                    .getCookie("https://www.pixiv.net")
                                    .orEmpty()
                                if (cookie.isNotBlank()) account.loginWithCookies(cookie)
                            },
                            2_000,
                        )
                    }
                }
            }

            loadUrl("https://www.pixiv.net/login.php?ref=wwwtop_accounts_index&lang=zh")
        }
    }

    LaunchedEffect(account.loggedIn) {
        if (account.loggedIn) {
            // 等等把网页后面种下的 Cookie 也一起存下来（yuid_b / cf_clearance）
            kotlinx.coroutines.delay(900)
            account.syncCookiesFromWebView()
            hideIme(context, webView)
            onBack()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            hideIme(context, webView)
            runCatching {
                webView.stopLoading()
                webView.destroy()
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
        LargeTitleHeader(
            title = "登录 pixiv",
            subtitle = "密码只输入给 pixiv，App 只保存会话 Cookie",
            onBack = onBack,
            actions = {
                IosButton(
                    text = "检查登录",
                    onClick = {
                        val cookie = CookieManager.getInstance()
                            .getCookie("https://www.pixiv.net")
                            .orEmpty()
                        if (cookie.isBlank()) {
                            manualMessage = "页面还没加载出 Cookie，等登录页出来再试"
                        } else {
                            manualMessage = null
                            account.loginWithCookies(cookie)
                        }
                    },
                    style = IosButtonStyle.Plain,
                    height = 36.dp,
                )
            },
        )
        if (progress < 1f) {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = Pal.Accent,
                trackColor = Pal.Separator,
            )
        }
        Text(
            text = "登录成功后会自动返回；如果一直转圈，请先确认手机 VPN / 代理能打开 pixiv.net。",
            style = MaterialTheme.typography.labelSmall,
            color = Pal.LabelTertiary,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        if (account.checking) {
            Text(
                text = "正在校验登录…",
                style = MaterialTheme.typography.labelSmall,
                color = Pal.Accent,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }
        (account.error ?: manualMessage)?.takeIf { !account.checking }?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        AndroidView(
            factory = { webView },
            modifier = Modifier.fillMaxWidth().weight(1f),
        )
        Spacer(Modifier.height(4.dp))
    }
}
