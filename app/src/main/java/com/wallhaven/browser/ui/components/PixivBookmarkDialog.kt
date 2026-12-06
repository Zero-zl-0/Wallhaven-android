package com.wallhaven.browser.ui.components

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.wallhaven.browser.data.PixivApi
import com.wallhaven.browser.ui.theme.Pal
import com.wallhaven.browser.util.AppLog
import kotlinx.coroutines.delay

/**
 * 用 WebView 的页面上下文把作品加入 pixiv 收藏。
 *
 * 为什么不用 OkHttp：pixiv 的写接口会校验浏览器环境（TLS / 请求头 / Cookie 指纹），
 * 同样的 Cookie 在浏览器 fetch 里能成功，OkHttp 会被判成「不正なリクエスト」。
 * 这里加载一次作品页，让 pixiv 自己的页面 JS 去发 POST，成功率与网页一致。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PixivBookmarkDialog(
    itemId: String,
    onFinished: (Boolean, String) -> Unit,
) {
    val context = LocalContext.current
    val currentOnFinished by rememberUpdatedState(onFinished)
    var finished by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("正在打开 pixiv 作品页…") }

    fun finish(ok: Boolean, message: String) {
        if (finished) return
        finished = true
        currentOnFinished(ok, message)
    }

    val bridge = remember {
        object {
            @JavascriptInterface
            fun onResult(ok: Boolean, message: String) {
                Handler(Looper.getMainLooper()).post {
                    AppLog.info("Pixiv", "WebView 收藏 $itemId 结果：$ok / ${message.take(200)}")
                    finish(ok, message)
                }
            }
        }
    }

    val injected = remember { mutableStateOf(false) }
    val script = remember(itemId) {
        """
        (function () {
          if (window.__pixivBookmarkRunning) return;
          window.__pixivBookmarkRunning = true;
          (async function () {
            try {
              var s = await fetch('/ajax/user/self', { credentials: 'same-origin' });
              var self = await s.json();
              if (!self || !self.userData || !self.token) {
                PixivBookmark.onResult(false, '登录状态无效');
                return;
              }
              var r = await fetch('/ajax/illusts/bookmarks/add', {
                method: 'POST',
                credentials: 'same-origin',
                headers: {
                  'Content-Type': 'application/json',
                  'x-csrf-token': self.token,
                  'x-user-id': self.userData.id
                },
                body: JSON.stringify({ illust_id: '$itemId', restrict: 0, comment: '', tags: [] })
              });
              var t = await r.text();
              PixivBookmark.onResult(r.ok && t.indexOf('"error":false') >= 0, t.slice(0, 300));
            } catch (e) {
              PixivBookmark.onResult(false, String(e));
            }
          })();
        })();
        """.trimIndent()
    }

    val webView = remember(itemId) {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.userAgentString = PixivApi.USER_AGENT
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            addJavascriptInterface(bridge, "PixivBookmark")
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    if (injected.value) return
                    injected.value = true
                    status = "正在收藏…"
                    view.evaluateJavascript(script, null)
                }
            }
            loadUrl("https://www.pixiv.net/artworks/$itemId")
        }
    }

    LaunchedEffect(itemId) {
        delay(25_000)
        if (!finished) {
            status = "超时了"
            finish(false, "超时：pixiv 页面没有响应，请检查网络后重试")
        }
    }

    DisposableEffect(itemId) {
        onDispose {
            runCatching {
                webView.removeJavascriptInterface("PixivBookmark")
                webView.stopLoading()
                webView.destroy()
            }
        }
    }

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ),
    ) {
        Box {
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = Pal.SurfaceAlt,
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 26.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator(color = Pal.Accent, strokeWidth = 3.dp)
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "收藏到 pixiv",
                        style = MaterialTheme.typography.titleSmall,
                        color = Pal.Label,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = status,
                        style = MaterialTheme.typography.labelSmall,
                        color = Pal.LabelSecondary,
                    )
                    TextButton(onClick = { finish(false, "已取消") }) {
                        Text("取消", color = Pal.LabelSecondary)
                    }
                }
            }
            // 真正干活的是这个 1dp 的 WebView，用户看不到它
            AndroidView(
                factory = { webView },
                modifier = Modifier.size(1.dp),
            )
        }
    }
}
