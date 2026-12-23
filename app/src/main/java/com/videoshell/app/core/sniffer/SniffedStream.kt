package com.videoshell.app.core.sniffer

enum class StreamType { HLS, MP4, UNKNOWN }

enum class SniffSource { INTERCEPT, JS_HOOK, VIDEO_TAG }

data class SniffedStream(
    val canonicalKey: String,
    val url: String,
    val type: StreamType,
    val headers: Map<String, String>,
    val source: SniffSource,
    val pageUrl: String,
    val pageTitle: String = "",
    val resolution: String? = null,
    val durationSec: Double? = null,
    val isLikelyAd: Boolean = false,
    val score: Int = 0,
    val detectedAt: Long = System.currentTimeMillis()
)
