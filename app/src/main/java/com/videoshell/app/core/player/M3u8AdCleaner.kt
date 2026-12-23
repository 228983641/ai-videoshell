package com.videoshell.app.core.player

import android.net.Uri
import java.net.URI

/**
 * 第三层：HLS (.m3u8) 切片插播广告多维启发式清洗器
 * - 按 #EXT-X-DISCONTINUITY / #EXT-X-CUE-OUT 分块
 * - 综合域名/目录前缀突变 + 典型插播时长(3~90s)判定广告块
 * - 内置 40% 总时长熔断保护与 #EXT-X-KEY 上下文恢复，防止误删正片或解密失败
 */
object M3u8AdCleaner {

    data class CleanResult(
        val cleanedText: String,
        val removedSegments: Int
    )

    private data class SegmentBlock(
        val lines: MutableList<String> = mutableListOf(),
        var segmentCount: Int = 0,
        var totalDurationSec: Double = 0.0,
        var hasCueOut: Boolean = false,
        var lastKeyLine: String? = null,
        val prefixes: MutableSet<String> = mutableSetOf()
    )

    private val AD_PATH_HINTS = listOf("/ad/", "/ads/", "/adjump/", "advert", "preroll", "midroll")

    fun cleanMediaPlaylist(playlistUri: Uri, raw: String): CleanResult {
        if (raw.contains("#EXT-X-STREAM-INF")) return CleanResult(raw, 0)
        // 保守保护：若使用无显式 IV 的 AES-128 加密，删切片可能导致隐式 IV 序号错位，直接透传
        if (raw.contains("METHOD=AES-128", ignoreCase = true) && !raw.contains("IV=", ignoreCase = true)) {
            return CleanResult(raw, 0)
        }

        val lines = raw.lineSequence().toList()
        val header = mutableListOf<String>()
        val footer = mutableListOf<String>()
        val blocks = mutableListOf<SegmentBlock>()
        var current: SegmentBlock? = null
        var pendingDuration = 0.0
        var activeKey: String? = null
        var inCueAd = false

        for (line in lines) {
            val trim = line.trim()
            when {
                trim.startsWith("#EXT-X-ENDLIST") -> footer.add(trim)
                trim.startsWith("#EXT-X-DISCONTINUITY") && !trim.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE") -> {
                    current = SegmentBlock(lastKeyLine = activeKey)
                    blocks.add(current)
                }
                trim.startsWith("#EXT-X-CUE-OUT") -> {
                    inCueAd = true
                    if (current == null) {
                        current = SegmentBlock(lastKeyLine = activeKey)
                        blocks.add(current)
                    }
                    current.hasCueOut = true
                    current.lines.add(trim)
                }
                trim.startsWith("#EXT-X-CUE-IN") -> {
                    inCueAd = false
                }
                current == null && !trim.startsWith("#EXTINF") && (trim.startsWith("#") || trim.isEmpty()) -> {
                    if (trim.startsWith("#EXT-X-KEY:")) activeKey = trim
                    header.add(line)
                }
                else -> {
                    if (current == null) {
                        current = SegmentBlock(lastKeyLine = activeKey)
                        blocks.add(current)
                    }
                    if (trim.startsWith("#EXT-X-KEY:")) {
                        activeKey = trim
                        current.lastKeyLine = trim
                    }
                    if (trim.startsWith("#EXTINF:")) {
                        pendingDuration = trim.substringAfter(":").substringBefore(",").toDoubleOrNull() ?: 0.0
                    } else if (trim.isNotEmpty() && !trim.startsWith("#")) {
                        current.segmentCount++
                        current.totalDurationSec += pendingDuration
                        if (inCueAd) current.hasCueOut = true
                        current.prefixes.add(extractPrefixKey(playlistUri, trim))
                        pendingDuration = 0.0
                    }
                    current.lines.add(line)
                }
            }
        }

        if (blocks.size <= 1) return CleanResult(raw, 0)

        val dominantPrefix = blocks
            .flatMap { b -> b.prefixes.map { it to b.totalDurationSec } }
            .groupBy({ it.first }, { it.second })
            .maxByOrNull { it.value.sum() }
            ?.key

        val totalDuration = blocks.sumOf { it.totalDurationSec }.coerceAtLeast(1.0)
        val dropFlags = blocks.map { isAdBlock(it, dominantPrefix) }
        val dropDuration = blocks.indices.filter { dropFlags[it] }.sumOf { blocks[it].totalDurationSec }
        val hasStrongCue = blocks.indices.any { dropFlags[it] && blocks[it].hasCueOut }

        // 安全熔断：无强标记且待删超过全片 40%，回退原始清单防止误删正片
        if (!hasStrongCue && dropDuration / totalDuration > 0.40) {
            return CleanResult(raw, 0)
        }

        val out = StringBuilder()
        header.forEach { out.append(it).append('\n') }
        var removed = 0
        var lastEmittedKey: String? = null
        var needDiscontinuity = false

        blocks.forEachIndexed { idx, block ->
            if (dropFlags[idx]) {
                removed += block.segmentCount
                needDiscontinuity = true
                return@forEachIndexed
            }
            if (needDiscontinuity && idx > 0) {
                out.append("#EXT-X-DISCONTINUITY\n")
                needDiscontinuity = false
            }
            if (block.lastKeyLine != null && block.lastKeyLine != lastEmittedKey) {
                if (block.lines.none { it.trim().startsWith("#EXT-X-KEY:") }) {
                    out.append(block.lastKeyLine).append('\n')
                }
                lastEmittedKey = block.lastKeyLine
            }
            block.lines.forEach { out.append(it).append('\n') }
        }
        footer.forEach { out.append(it).append('\n') }
        return CleanResult(out.toString(), removed)
    }

    private fun isAdBlock(block: SegmentBlock, dominantPrefix: String?): Boolean {
        if (block.segmentCount == 0 || block.totalDurationSec > 90.0) return false
        if (block.hasCueOut) return true
        if (block.prefixes.any { p -> AD_PATH_HINTS.any { kw -> p.contains(kw, ignoreCase = true) } }) {
            return true
        }
        val prefixMismatch = dominantPrefix != null &&
            block.prefixes.isNotEmpty() &&
            block.prefixes.none { it == dominantPrefix }
        return prefixMismatch && block.totalDurationSec in 3.0..75.0 && block.segmentCount <= 25
    }

    private fun extractPrefixKey(baseUri: Uri, rawPath: String): String {
        val abs = runCatching { URI(baseUri.toString()).resolve(rawPath).toString() }.getOrDefault(rawPath)
        return abs.substringBefore('?').substringBeforeLast('/')
    }
}
