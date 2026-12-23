package com.videoshell.app.core.data

import android.net.Uri
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class ShellRepository(private val db: AppDatabase) {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    val bookmarks: Flow<List<SiteBookmarkEntity>> = db.bookmarkDao().observeAll()
    val histories: Flow<List<PlayHistoryEntity>> = db.historyDao().observeRecent()
    val customRules: Flow<List<AdBlockRuleEntity>> = db.adRuleDao().observeAll()
    val favorites: Flow<List<FavoriteEntity>> = db.favoriteDao().observeAll()

    fun observeIsFavorite(siteId: String, vodId: String): Flow<Boolean> =
        db.favoriteDao().observeIsFavorite(siteId, vodId)

    suspend fun toggleFavorite(
        isFav: Boolean,
        siteId: String,
        siteName: String,
        vodId: String,
        title: String,
        poster: String,
        remarks: String,
        detailUrl: String
    ) {
        if (isFav) {
            db.favoriteDao().remove(siteId, vodId)
        } else {
            db.favoriteDao().upsert(
                FavoriteEntity(
                    siteId = siteId,
                    siteName = siteName,
                    vodId = vodId,
                    title = title,
                    poster = poster,
                    remarks = remarks,
                    detailUrl = detailUrl
                )
            )
        }
    }

    suspend fun addOrUpdateBookmark(
        title: String,
        rawUrl: String,
        category: String = "默认",
        isHome: Boolean = false
    ): Long {
        val normalizedUrl = normalizeUrl(rawUrl)
        val host = runCatching { Uri.parse(normalizedUrl).host.orEmpty().lowercase() }.getOrDefault("")
        val cleanTitle = title.trim().ifEmpty { host.ifEmpty { normalizedUrl } }
        val id = db.bookmarkDao().upsert(
            SiteBookmarkEntity(
                title = cleanTitle,
                url = normalizedUrl,
                host = host,
                category = category.trim().ifEmpty { "默认" },
                isHome = isHome
            )
        )
        if (isHome) {
            db.bookmarkDao().setHomeSite(id)
        }
        return id
    }

    suspend fun setHomeSite(id: Long) = db.bookmarkDao().setHomeSite(id)

    suspend fun getHomeSite(): SiteBookmarkEntity? = db.bookmarkDao().getHomeSite()

    suspend fun deleteBookmark(item: SiteBookmarkEntity) = db.bookmarkDao().delete(item)

    suspend fun savePlayProgress(
        pageUrl: String,
        title: String,
        streamUrl: String,
        streamType: String,
        headers: Map<String, String>,
        positionMs: Long,
        durationMs: Long,
        speed: Float,
        siteId: String = "",
        vodId: String = "",
        poster: String = ""
    ) {
        val pageKey = buildPageKey(pageUrl)
        val host = runCatching { Uri.parse(pageUrl).host.orEmpty().lowercase() }.getOrDefault("")
        val headersJson = runCatching { json.encodeToString(headers) }.getOrDefault("{}")
        db.historyDao().upsert(
            PlayHistoryEntity(
                pageUrl = pageUrl,
                pageKey = pageKey,
                siteHost = host,
                title = title.ifBlank { host.ifBlank { "未命名视频" } },
                streamUrl = streamUrl,
                streamType = streamType,
                headersJson = headersJson,
                positionMs = positionMs.coerceAtLeast(0L),
                durationMs = durationMs.coerceAtLeast(0L),
                playbackSpeed = speed,
                lastPlayedAt = System.currentTimeMillis(),
                siteId = siteId,
                vodId = vodId,
                poster = poster
            )
        )
    }

    suspend fun findResumePosition(pageUrl: String): Long {
        val history = db.historyDao().findByPageKey(buildPageKey(pageUrl)) ?: return 0L
        if (history.durationMs > 0L && history.durationMs - history.positionMs < 15_000L) {
            return 0L
        }
        return if (history.positionMs > 5_000L) history.positionMs else 0L
    }

    suspend fun deleteHistory(id: Long) = db.historyDao().deleteById(id)

    suspend fun clearHistory() = db.historyDao().clearAll()

    suspend fun addCustomRule(pattern: String, matchType: String, action: String = "BLOCK") {
        val clean = pattern.trim().lowercase()
        if (clean.isEmpty()) return
        db.adRuleDao().insert(
            AdBlockRuleEntity(
                pattern = clean,
                matchType = matchType,
                action = action
            )
        )
    }

    suspend fun deleteCustomRule(rule: AdBlockRuleEntity) = db.adRuleDao().delete(rule)

    suspend fun getEnabledCustomRules(): List<AdBlockRuleEntity> = db.adRuleDao().getEnabledRules()

    suspend fun exportBackupJson(): String {
        val bms = db.bookmarkDao().getAll().map {
            BookmarkBackupItem(
                title = it.title,
                url = it.url,
                category = it.category,
                isHome = it.isHome,
                adBlockEnabled = it.adBlockEnabled,
                m3u8AdFilterEnabled = it.m3u8AdFilterEnabled
            )
        }
        val rules = db.adRuleDao().getEnabledRules().map {
            RuleBackupItem(pattern = it.pattern, matchType = it.matchType, action = it.action)
        }
        return json.encodeToString(BookmarkBackupBundle(bookmarks = bms, customRules = rules))
    }

    suspend fun importBackupJson(rawJson: String): Int {
        val bundle = json.decodeFromString<BookmarkBackupBundle>(rawJson)
        var count = 0
        bundle.bookmarks.forEach { item ->
            if (item.url.isNotBlank()) {
                addOrUpdateBookmark(item.title, item.url, item.category, item.isHome)
                count++
            }
        }
        bundle.customRules.forEach { r ->
            addCustomRule(r.pattern, r.matchType, r.action)
        }
        return count
    }

    fun decodeHeaders(headersJson: String): Map<String, String> =
        runCatching { json.decodeFromString<Map<String, String>>(headersJson) }.getOrDefault(emptyMap())

    companion object {
        fun normalizeUrl(raw: String): String {
            val trimmed = raw.trim()
            return if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
                trimmed
            } else {
                "https://$trimmed"
            }
        }

        fun buildPageKey(url: String): String {
            return runCatching {
                val uri = Uri.parse(url)
                val cleanQuery = uri.queryParameterNames
                    .filterNot { it.startsWith("utm_") || it == "spm" || it == "from" }
                    .sorted()
                    .joinToString("&") { k -> "$k=${uri.getQueryParameter(k).orEmpty()}" }
                buildString {
                    append(uri.host?.lowercase().orEmpty())
                    append(uri.path.orEmpty())
                    if (cleanQuery.isNotEmpty()) append("?").append(cleanQuery)
                }
            }.getOrDefault(url)
        }
    }
}
