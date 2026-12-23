package com.videoshell.app.core.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Entity(
    tableName = "site_bookmarks",
    indices = [Index(value = ["url"], unique = true)]
)
data class SiteBookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val url: String,
    val host: String,
    val category: String = "默认",
    val isHome: Boolean = false,
    val adBlockEnabled: Boolean = true,
    val m3u8AdFilterEnabled: Boolean = true,
    val desktopUa: Boolean = false,
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "play_history",
    indices = [Index(value = ["pageKey"], unique = true), Index(value = ["lastPlayedAt"])]
)
data class PlayHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val pageUrl: String,
    val pageKey: String,
    val siteHost: String,
    val title: String,
    val streamUrl: String,
    val streamType: String, // HLS | MP4
    val headersJson: String = "{}",
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val lastPlayedAt: Long = System.currentTimeMillis(),
    val siteId: String = "",
    val vodId: String = "",
    val poster: String = ""
)

@Entity(
    tableName = "adblock_rules",
    indices = [Index(value = ["pattern", "matchType", "action"], unique = true)]
)
data class AdBlockRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val pattern: String,
    val matchType: String, // DOMAIN | KEYWORD
    val action: String = "BLOCK", // BLOCK | ALLOW
    val enabled: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "favorites",
    indices = [Index(value = ["siteId", "vodId"], unique = true)]
)
data class FavoriteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val siteId: String,
    val siteName: String,
    val vodId: String,
    val title: String,
    val poster: String,
    val remarks: String = "",
    val detailUrl: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
data class BookmarkBackupBundle(
    val version: Int = 1,
    val bookmarks: List<BookmarkBackupItem> = emptyList(),
    val customRules: List<RuleBackupItem> = emptyList()
)

@Serializable
data class BookmarkBackupItem(
    val title: String,
    val url: String,
    val category: String = "默认",
    val isHome: Boolean = false,
    val adBlockEnabled: Boolean = true,
    val m3u8AdFilterEnabled: Boolean = true
)

@Serializable
data class RuleBackupItem(
    val pattern: String,
    val matchType: String = "DOMAIN",
    val action: String = "BLOCK"
)
