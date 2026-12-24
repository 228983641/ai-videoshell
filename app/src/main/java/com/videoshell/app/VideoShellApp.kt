package com.videoshell.app

import android.app.Application
import android.graphics.Bitmap
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.videoshell.app.core.ai.AiSiteAnalyzer
import com.videoshell.app.core.ai.AiSiteStore
import com.videoshell.app.core.data.AppDatabase
import com.videoshell.app.core.data.ShellRepository
import com.videoshell.app.core.log.AppDiagnosticLog
import com.videoshell.app.core.log.LogCategory
import com.videoshell.app.core.net.DohDns
import com.videoshell.app.core.tv.LanPushServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

class VideoShellApp : Application(), ImageLoaderFactory {

    lateinit var repository: ShellRepository
        private set

    lateinit var siteStore: AiSiteStore
        private set

    lateinit var okHttpClient: OkHttpClient
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var lanPushServer: LanPushServer? = null

    private val _lanPushRunning = MutableStateFlow(false)
    val lanPushRunning: StateFlow<Boolean> = _lanPushRunning.asStateFlow()

    private val _lanPushStatus = MutableStateFlow("开启后，同 WiFi 手机扫码即可推送网站到电视/本机")
    val lanPushStatus: StateFlow<String> = _lanPushStatus.asStateFlow()

    @Volatile
    var m3u8AdFilterEnabled: Boolean = true

    override fun onCreate() {
        val t0 = System.currentTimeMillis()
        super.onCreate()
        AppDiagnosticLog.init(this)
        repository = ShellRepository(AppDatabase.getInstance(this))
        siteStore = AiSiteStore(this)
        val dispatcher = Dispatcher().apply {
            maxRequests = 96
            maxRequestsPerHost = 16
        }
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val sslSocketFactory = runCatching {
            SSLContext.getInstance("TLS").apply {
                init(null, arrayOf<TrustManager>(trustAll), SecureRandom())
            }.socketFactory
        }.getOrNull()

        okHttpClient = OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(ConnectionPool(24, 3, TimeUnit.MINUTES))
            .dns(DohDns { siteStore.dohEnabled.value })
            .apply {
                if (sslSocketFactory != null) {
                    sslSocketFactory(sslSocketFactory, trustAll)
                    hostnameVerifier { _, _ -> true }
                }
            }
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()

        android.util.Log.i("PerfBench", "APP_ONCREATE_MS=${System.currentTimeMillis() - t0}")

        // S1 后台空闲期预热：Top 3 高速站点 TLS 1.3 + 搜剧AI 匿名会话（省掉首次点片 400ms 握手）
        appScope.launch {
            launch { runCatching { com.videoshell.app.core.ai.Souju3NativeClient.prewarmAnonymousSession(okHttpClient) } }
            runCatching {
                val topSites = siteStore.sites.value
                    .filter { it.id !in siteStore.disabledSiteIds.value }
                    .take(3)
                topSites.forEach { st ->
                    launch {
                        runCatching {
                            val req = Request.Builder()
                                .url(st.baseUrl)
                                .head()
                                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36")
                                .build()
                            okHttpClient.newCall(req).execute().close()
                        }
                    }
                }
            }
        }
    }

    /** 全局共享高性能 Coil 图片加载器（高并发连接池 + 标准浏览器 UA 防防盗链 + 100MB 磁盘缓存） */
    override fun newImageLoader(): ImageLoader {
        val imgClient = okHttpClient.newBuilder()
            .addInterceptor { chain ->
                val orig = chain.request()
                val rb = orig.newBuilder()
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36")
                if (orig.url.host.contains("doubanio.com", ignoreCase = true)) {
                    rb.header("Referer", "https://movie.douban.com/")
                } else if (orig.header("Referer").isNullOrBlank()) {
                    rb.header("Referer", "${orig.url.scheme}://${orig.url.host}/")
                }
                chain.proceed(rb.build())
            }
            .build()
        return ImageLoader.Builder(this)
            .okHttpClient(imgClient)
            .bitmapConfig(Bitmap.Config.RGB_565)
            .allowHardware(true)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.18)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "poster_cache"))
                    .maxSizeBytes(100L * 1024L * 1024L)
                    .build()
            }
            .crossfade(120)
            .build()
    }

    fun getLanPushUrl(): String = "http://${LanPushServer.getLocalIpAddress()}:9899"

    fun setLanPushEnabled(enabled: Boolean) {
        if (enabled) {
            if (lanPushServer == null) {
                lanPushServer = LanPushServer(9899) { pushedUrl ->
                    _lanPushStatus.value = "收到推送：$pushedUrl，正在调用 AI 解析..."
                    appScope.launch {
                        val res = AiSiteAnalyzer.analyzeAndOnboard(
                            rawUrl = pushedUrl,
                            client = okHttpClient,
                            store = siteStore,
                            appContext = applicationContext
                        )
                        _lanPushStatus.value = res.message
                    }
                }
            }
            val ok = lanPushServer?.start() == true
            _lanPushRunning.value = ok
            _lanPushStatus.value = if (ok) "服务运行中：手机扫码或访问 ${getLanPushUrl()}" else "启动失败：9899 端口可能被占用"
        } else {
            lanPushServer?.stop()
            _lanPushRunning.value = false
            _lanPushStatus.value = "局域网传源服务已关闭"
        }
    }
}
