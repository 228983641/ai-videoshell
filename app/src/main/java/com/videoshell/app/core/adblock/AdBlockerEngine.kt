package com.videoshell.app.core.adblock

import android.content.Context
import android.net.Uri
import android.util.Base64
import android.util.LruCache
import android.webkit.WebResourceResponse
import com.videoshell.app.core.data.AdBlockRuleEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicLong

/**
 * 第一层：毫秒级网络请求广告拦截引擎（无锁快照 + 域名后缀哈希 + 关键词快速路径）
 */
class AdBlockerEngine(context: Context) {

    private class RuleSnapshot(
        val allowDomains: Set<String>,
        val blockDomains: Set<String>,
        val allowKeywords: List<String>,
        val blockKeywords: List<String>
    ) {
        val cache = LruCache<String, Boolean>(2048)
    }

    private val builtInDomains: Set<String>
    private val builtInKeywords: List<String>

    @Volatile
    private var snapshot: RuleSnapshot

    @Volatile
    var globalEnabled: Boolean = true

    private val totalBlockedCounter = AtomicLong(0L)
    private val _totalBlocked = MutableStateFlow(0L)
    val totalBlocked: StateFlow<Long> = _totalBlocked.asStateFlow()

    init {
        builtInDomains = loadLinesFromAssets(context, "adblock_domains.txt").toSet()
        builtInKeywords = loadLinesFromAssets(context, "adblock_keywords.txt")
        snapshot = RuleSnapshot(
            allowDomains = emptySet(),
            blockDomains = builtInDomains,
            allowKeywords = emptyList(),
            blockKeywords = builtInKeywords
        )
    }

    fun reloadCustomRules(customRules: List<AdBlockRuleEntity>) {
        val allowDom = HashSet<String>()
        val blockDom = HashSet<String>(builtInDomains)
        val allowKw = ArrayList<String>()
        val blockKw = ArrayList<String>(builtInKeywords)

        customRules.asSequence().filter { it.enabled }.forEach { rule ->
            val p = rule.pattern.trim().lowercase()
            if (p.isEmpty()) return@forEach
            when (rule.matchType.uppercase()) {
                "DOMAIN" -> {
                    val clean = p.removePrefix(".").removePrefix("www.")
                    if (rule.action.equals("ALLOW", true)) allowDom.add(clean)
                    else blockDom.add(clean)
                }
                "KEYWORD" -> {
                    if (rule.action.equals("ALLOW", true)) allowKw.add(p)
                    else blockKw.add(p)
                }
            }
        }
        snapshot = RuleSnapshot(allowDom, blockDom, allowKw, blockKw)
    }

    fun incrementExternalBlocked() {
        _totalBlocked.value = totalBlockedCounter.incrementAndGet()
    }

    /**
     * 在 WebViewClient.shouldInterceptRequest 后台线程调用，零锁无 IO
     */
    fun shouldBlock(requestUrl: String, isMainFrame: Boolean): Boolean {
        if (!globalEnabled || isMainFrame) return false
        val uri = runCatching { Uri.parse(requestUrl) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme != "http" && scheme != "https") return false
        val host = uri.host?.lowercase() ?: return false

        // 放行正片流媒体清单与分片，交给第三层 M3u8AdCleaner 精细处理
        val lowerPath = uri.path?.lowercase().orEmpty()
        if (lowerPath.endsWith(".m3u8") || lowerPath.endsWith(".ts") || lowerPath.endsWith(".m4s")) {
            return false
        }

        val current = snapshot
        current.cache.get(requestUrl)?.let { return it }

        val lowerUrl = requestUrl.lowercase()
        val blocked = when {
            matchesDomainSuffix(host, current.allowDomains) -> false
            current.allowKeywords.any { lowerUrl.contains(it) } -> false
            matchesDomainSuffix(host, current.blockDomains) -> true
            NUMERIC_GAMBLING_DOMAIN_RE.matches(host) -> true
            current.blockKeywords.any { lowerUrl.contains(it) } -> true
            else -> false
        }
        current.cache.put(requestUrl, blocked)
        if (blocked) {
            _totalBlocked.value = totalBlockedCounter.incrementAndGet()
        }
        return blocked
    }

    fun isAdDomainOrKeyword(url: String): Boolean {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val host = uri.host?.lowercase() ?: return false
        val lowerUrl = url.lowercase()
        val current = snapshot
        if (matchesDomainSuffix(host, current.allowDomains)) return false
        return matchesDomainSuffix(host, current.blockDomains) ||
            NUMERIC_GAMBLING_DOMAIN_RE.matches(host) ||
            current.blockKeywords.any { lowerUrl.contains(it) }
    }

    fun buildEmptyResponse(requestUrl: String): WebResourceResponse {
        val clean = requestUrl.substringBefore('?').lowercase()
        val headers = mapOf(
            "Cache-Control" to "no-store",
            "Access-Control-Allow-Origin" to "*"
        )
        return when {
            clean.endsWith(".js") -> WebResourceResponse(
                "application/javascript", "utf-8", 200, "OK", headers,
                ByteArrayInputStream("/*blocked*/".toByteArray())
            )
            clean.endsWith(".css") -> WebResourceResponse(
                "text/css", "utf-8", 200, "OK", headers,
                ByteArrayInputStream(ByteArray(0))
            )
            clean.endsWith(".gif") || clean.endsWith(".png") || clean.endsWith(".jpg") || clean.endsWith(".webp") -> {
                WebResourceResponse(
                    "image/gif", null, 200, "OK", headers,
                    ByteArrayInputStream(TRANSPARENT_1X1_GIF)
                )
            }
            else -> WebResourceResponse(
                "text/plain", "utf-8", 200, "OK", headers,
                ByteArrayInputStream(ByteArray(0))
            )
        }
    }

    private fun matchesDomainSuffix(host: String, set: Set<String>): Boolean {
        if (set.isEmpty() || host.isEmpty()) return false
        var idx = 0
        while (true) {
            val candidate = if (idx == 0) host else host.substring(idx)
            if (set.contains(candidate)) return true
            val dot = host.indexOf('.', idx)
            if (dot < 0 || dot == host.lastIndex) return false
            idx = dot + 1
        }
    }

    private fun loadLinesFromAssets(context: Context, fileName: String): List<String> {
        return runCatching {
            context.assets.open(fileName).bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.map { it.trim().lowercase() }
                    .filter { it.isNotEmpty() && !it.startsWith("#") }
                    .toList()
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        // 识别色情/棋牌推广常用的 6~10 位纯数字域名（如 37152546.com / www.87648224.com）
        private val NUMERIC_GAMBLING_DOMAIN_RE = Regex("""^(www\.)?\d{6,10}\.(com|net|cc|vip|xyz|top|app|tv|org)$""")

        // 43 字节 1x1 透明 GIF，避免拦截图片后网页出现破图框
        private val TRANSPARENT_1X1_GIF: ByteArray = Base64.decode(
            "R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7",
            Base64.DEFAULT
        )
    }
}
