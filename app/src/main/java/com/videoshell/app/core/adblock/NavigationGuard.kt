package com.videoshell.app.core.adblock

import android.net.Uri

/**
 * 第二层：防劫持跳转与外跳 App 守卫
 */
object NavigationGuard {

    enum class Decision {
        ALLOW,
        BLOCK_EXTERNAL_SCHEME,
        BLOCK_AD_TARGET,
        BLOCK_CROSS_SITE_HIJACK
    }

    private val MULTI_PART_TLDS = setOf(
        "com.cn", "net.cn", "org.cn", "gov.cn", "edu.cn",
        "co.uk", "org.uk", "co.jp", "com.hk", "com.tw", "com.au"
    )

    fun evaluateNavigation(
        currentPageUrl: String,
        targetUrl: String,
        hasGesture: Boolean,
        isRedirect: Boolean,
        adBlocker: AdBlockerEngine
    ): Decision {
        val targetUri = runCatching { Uri.parse(targetUrl) }.getOrNull() ?: return Decision.BLOCK_AD_TARGET
        val scheme = targetUri.scheme?.lowercase().orEmpty()

        // 1. 封杀 intent:// / weixin:// / alipays:// / market:// / data: 等非 http(s) 跳转
        if (scheme != "http" && scheme != "https" && targetUrl != "about:blank") {
            return Decision.BLOCK_EXTERNAL_SCHEME
        }

        // 2. 命中广告黑名单直接拦截
        if (adBlocker.isAdDomainOrKeyword(targetUrl)) {
            return Decision.BLOCK_AD_TARGET
        }

        // 3. 当前页面为空（首次打开书签），直接放行
        if (currentPageUrl.isBlank() || currentPageUrl == "about:blank") {
            return Decision.ALLOW
        }

        val currentHost = runCatching { Uri.parse(currentPageUrl).host.orEmpty().lowercase() }.getOrDefault("")
        val targetHost = targetUri.host.orEmpty().lowercase()
        val sameSite = isSameRegistrableSite(currentHost, targetHost)

        if (sameSite) return Decision.ALLOW

        // 4. 跨站自动重定向或无用户手势跳转 -> 必为劫持，直接拦截
        if (isRedirect || !hasGesture) {
            return Decision.BLOCK_CROSS_SITE_HIJACK
        }

        // 5. 即便带手势的跨站跳转，在影视聚合站中也极大概率是透明层劫持 -> 先拦截交由 UI 轻提示是否放行
        return Decision.BLOCK_CROSS_SITE_HIJACK
    }

    fun isSameRegistrableSite(hostA: String, hostB: String): Boolean {
        if (hostA.isBlank() || hostB.isBlank()) return false
        if (hostA.equals(hostB, ignoreCase = true)) return true
        return extractRegistrableDomain(hostA) == extractRegistrableDomain(hostB)
    }

    private fun extractRegistrableDomain(host: String): String {
        val parts = host.lowercase().trim('.').split('.')
        if (parts.size <= 2) return host.lowercase()
        val lastTwo = "${parts[parts.size - 2]}.${parts.last()}"
        return if (lastTwo in MULTI_PART_TLDS && parts.size >= 3) {
            "${parts[parts.size - 3]}.$lastTwo"
        } else {
            lastTwo
        }
    }
}
