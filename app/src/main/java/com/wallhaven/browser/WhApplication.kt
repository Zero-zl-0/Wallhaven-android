package com.wallhaven.browser

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.wallhaven.browser.data.PixivAccountStore
import com.wallhaven.browser.data.PixivApi
import com.wallhaven.browser.data.PixivAuth
import com.wallhaven.browser.util.AppLog
import com.wallhaven.browser.util.PreferIpv4Dns
import okhttp3.OkHttpClient

/**
 * 做三件事：启动日志、把崩溃写进日志文件、给 Coil 配一个带 pixiv Referer 的图片加载器。
 *
 * pixiv 的图片域名 i.pximg.net 要求请求带 `Referer: https://www.pixiv.net/`，
 * 否则一律 403；所以图片显示和下载都各自带上了这个头。
 */
class WhApplication : Application(), ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        // 把本机保存的 pixiv 会话载入全局状态，网络层要用它给请求加 Cookie
        PixivAuth.load(PixivAccountStore(this))
        AppLog.info(
            "App",
            "启动 v${runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull()} / " +
                "Android ${android.os.Build.VERSION.SDK_INT} / ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}",
        )

        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                AppLog.error(
                    "Crash",
                    "未捕获异常（线程 ${thread.name}）：${throwable.javaClass.simpleName}: ${throwable.message}",
                    throwable,
                )
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient {
            OkHttpClient.Builder()
                .dns(PreferIpv4Dns)
                .addInterceptor { chain ->
                    val request = chain.request()
                    if (request.url.host.endsWith("pximg.net")) {
                        chain.proceed(
                            request.newBuilder()
                                .header("Referer", "https://www.pixiv.net/")
                                .header("User-Agent", PixivApi.USER_AGENT)
                                .build(),
                        )
                    } else {
                        chain.proceed(request)
                    }
                }
                .build()
        }
        .crossfade(true)
        .build()
}
