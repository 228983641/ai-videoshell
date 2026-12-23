package com.videoshell.app.core.sniffer

import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 双通道视频流嗅探器（WebView 拦截 + JS Hook），自动补全 Cookie/Referer/UA 并去重评分
 */
class VideoSniffer(
    scope: CoroutineScope,
    private val pageUrlProvider: () -> String,
    private val pageTitleProvider: () -> String,
    private val userAgentProvider: () -> String
) {
    private data class RawCandidate(
        val url: String,
        val pageUrl: String,
        val pageTitle: String,
        val headers: Map<String, String>,
        val source: SniffSource,
        val mimeHint: String? = null,
        val durationSec: Double? = null,
        val resolution: String? = null
    )

    private val channel = Channel<RawCandidate>(capacity = 128, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val streamMap = LinkedHashMap<String, SniffedStream>()

    @Volatile
    private var activePageUrl: String = ""

    private val _streams = MutableStateFlow<List<SniffedStream>>(emptyList())
    val streams: StateFlow<List<SniffedStream>> = _streams.asStateFlow()

    init {
        scope.launch(Dispatchers.Default) {
            for (raw in channel) {
                if (activePageUrl.isNotEmpty() && raw.pageUrl != activePageUrl) continue
                processCandidate(raw)
            }
        }
    }

    fun onPageChanged(newPageUrl: String) {
        if (newPageUrl == activePageUrl) return
        activePageUrl = newPageUrl
        synchronized(streamMap) { streamMap.clear() }
        _streams.value = emptyList()
    }

    /** 通道 A：WebView shouldInterceptRequest 后台线程调用（非阻塞） */
    fun inspectInterceptedRequest(request: WebResourceRequest) {
        val url = request.url?.toString() ?: return
        val lower = url.lowercase()
        val cleanPath = lower.substringBefore('?')
        if (IGNORE_EXT.any { cleanPath.endsWith(it) }) return

        val accept = request.requestHeaders.getIgnoreCase("Accept").orEmpty().lowercase()
        if (!VIDEO_HINT_REGEX.containsMatchIn(lower) && !accept.contains("video/")) return

        val pageUrl = pageUrlProvider()
        val headers = captureHeaders(url, request.requestHeaders, pageUrl, userAgentProvider())
        channel.trySend(
            RawCandidate(
                url = url,
                pageUrl = pageUrl,
                pageTitle = pageTitleProvider(),
                headers = headers,
                source = SniffSource.INTERCEPT
            )
        )
    }

    /** 通道 B：JS 注入回调上报（支持捕获无后缀 m3u8 / video 标签真实分辨率与时长） */
    fun onJsMediaHint(
        url: String,
        mimeType: String?,
        durationSec: Double?,
        width: Int?,
        height: Int?,
        source: SniffSource
    ) {
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return
        val pageUrl = pageUrlProvider()
        val headers = captureHeaders(url, emptyMap(), pageUrl, userAgentProvider())
        val res = if (width != null && height != null && width > 0 && height > 0) "${width}x${height}" else null
        channel.trySend(
            RawCandidate(
                url = url,
                pageUrl = pageUrl,
                pageTitle = pageTitleProvider(),
                headers = headers,
                source = source,
                mimeHint = mimeType,
                durationSec = durationSec?.takeIf { it > 0.0 && !it.isNaN() && !it.isInfinite() },
                resolution = res
            )
        )
    }

    /** 通道 C：GeckoView 内置 WebExtension 实时上报（自带真实 Referer/UA/Cookie 与响应 Content-Type） */
    fun onExternalMediaHint(
        url: String,
        mimeType: String?,
        durationSec: Double?,
        width: Int?,
        height: Int?,
        source: SniffSource,
        extraHeaders: Map<String, String>
    ) {
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return
        val pageUrl = pageUrlProvider()
        val headers = captureHeaders(url, extraHeaders, pageUrl, userAgentProvider())
        val res = if (width != null && height != null && width > 0 && height > 0) "${width}x${height}" else null
        channel.trySend(
            RawCandidate(
                url = url,
                pageUrl = pageUrl,
                pageTitle = pageTitleProvider(),
                headers = headers,
                source = source,
                mimeHint = mimeType,
                durationSec = durationSec?.takeIf { it > 0.0 && !it.isNaN() && !it.isInfinite() },
                resolution = res
            )
        )
    }

    private fun processCandidate(raw: RawCandidate) {
        // 实测兼容：部分站点会将直连 MP4 流伪装为 .jpg 或无后缀代理接口（如 /lv/play?t=...）
        // 只要来自真实 <video> 标签且非 blob:，默认按 MP4/渐进流信任，交由 ExoPlayer 自动探测容器
        val detected = detectType(raw.url, raw.mimeHint)
        val type = if (detected == StreamType.UNKNOWN && raw.source == SniffSource.VIDEO_TAG) {
            StreamType.MP4
        } else {
            detected
        }
        if (type == StreamType.UNKNOWN) return

        val isAd = isLikelyAdVideo(raw.url, raw.durationSec)
        val score = computeScore(type, raw.resolution, raw.durationSec, raw.source, isAd)
        val key = buildCanonicalKey(raw.url)

        val item = SniffedStream(
            canonicalKey = key,
            url = raw.url,
            type = type,
            headers = raw.headers,
            source = raw.source,
            pageUrl = raw.pageUrl,
            pageTitle = raw.pageTitle,
            resolution = raw.resolution,
            durationSec = raw.durationSec,
            isLikelyAd = isAd,
            score = score
        )

        val snapshot = synchronized(streamMap) {
            val old = streamMap[key]
            streamMap[key] = if (old == null) {
                item
            } else {
                item.copy(
                    resolution = item.resolution ?: old.resolution,
                    durationSec = item.durationSec ?: old.durationSec,
                    headers = if (item.headers.size >= old.headers.size) item.headers else old.headers,
                    score = maxOf(item.score, old.score)
                )
            }
            streamMap.values
                .sortedWith(compareByDescending<SniffedStream> { !it.isLikelyAd }.thenByDescending { it.score })
        }
        _streams.value = snapshot
    }

    private fun detectType(url: String, mimeHint: String?): StreamType {
        val clean = url.substringBefore('?').substringBefore('#').lowercase()
        val mime = mimeHint.orEmpty().lowercase()
        return when {
            clean.endsWith(".m3u8") || mime.contains("mpegurl") -> StreamType.HLS
            clean.endsWith(".mp4") || mime.contains("video/mp4") -> StreamType.MP4
            url.lowercase().contains(".m3u8") -> StreamType.HLS
            url.lowercase().contains(".mp4") -> StreamType.MP4
            else -> StreamType.UNKNOWN
        }
    }

    private fun isLikelyAdVideo(url: String, durationSec: Double?): Boolean {
        val lower = url.lowercase()
        if (AD_VIDEO_KEYWORDS.any { lower.contains(it) }) return true
        if (durationSec != null && durationSec in 0.5..25.0) return true
        return false
    }

    private fun computeScore(
        type: StreamType,
        resolution: String?,
        durationSec: Double?,
        source: SniffSource,
        isAd: Boolean
    ): Int {
        var score = if (isAd) 0 else 100
        if (type == StreamType.HLS) score += 30
        if (source == SniffSource.VIDEO_TAG) score += 15
        if (durationSec != null && durationSec >= 120.0) score += 20
        if (resolution != null && (resolution.contains("1080") || resolution.contains("2160"))) score += 15
        return score
    }

    private fun captureHeaders(
        targetUrl: String,
        rawHeaders: Map<String, String>,
        pageUrl: String,
        cachedUa: String
    ): Map<String, String> = buildMap {
        val referer = rawHeaders.getIgnoreCase("Referer").takeUnless { it.isNullOrBlank() } ?: pageUrl
        val ua = rawHeaders.getIgnoreCase("User-Agent").takeUnless { it.isNullOrBlank() } ?: cachedUa
        val origin = rawHeaders.getIgnoreCase("Origin")
            ?: runCatching { Uri.parse(pageUrl).let { "${it.scheme}://${it.authority}" } }.getOrNull()
        val cookie = rawHeaders.getIgnoreCase("Cookie")
            ?: runCatching { CookieManager.getInstance().getCookie(targetUrl) }.getOrNull()

        if (referer.isNotBlank()) put("Referer", referer)
        if (ua.isNotBlank()) put("User-Agent", ua)
        if (!origin.isNullOrBlank() && origin != "null://null") put("Origin", origin)
        if (!cookie.isNullOrBlank()) put("Cookie", cookie)
    }

    private fun buildCanonicalKey(url: String): String {
        return runCatching {
            val uri = Uri.parse(url)
            "${uri.host?.lowercase().orEmpty()}${uri.path.orEmpty()}"
        }.getOrDefault(url)
    }

    private fun Map<String, String>.getIgnoreCase(key: String): String? =
        entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value

    companion object {
        private val IGNORE_EXT = listOf(
            ".ts", ".m4s", ".jpg", ".jpeg", ".png", ".webp", ".gif",
            ".css", ".js", ".woff", ".woff2", ".svg", ".ico"
        )
        private val VIDEO_HINT_REGEX = Regex("""(\.m3u8(\?|$|/)|\.mp4(\?|$|/)|/playlist|/manifest|/lv/play\?)""")
        private val AD_VIDEO_KEYWORDS = listOf("/ad/", "/ads/", "preroll", "midroll", "advert", "doubleclick", "splash")
    }
}
