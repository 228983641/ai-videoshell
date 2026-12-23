package com.videoshell.app.core.ai

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * 豆瓣实时热榜找片引擎（热门电影 + 热门剧集交替融合，支持分页无限浏览），
 * 点击榜单影片后自动触发全站高速源聚合搜片播放。
 */
object DoubanHotFetcher {

    private const val UA = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    private val CACHE = ConcurrentHashMap<Int, Pair<Long, List<VodCard>>>()

    fun fetchPage(client: OkHttpClient, page: Int = 1): List<VodCard> {
        val now = System.currentTimeMillis()
        CACHE[page]?.takeIf { it.first > now }?.let { return it.second }

        val start = ((page - 1).coerceAtLeast(0)) * 12
        val urls = listOf(
            "https://movie.douban.com/j/search_subjects?type=movie&tag=%E7%83%AD%E9%97%A8&page_limit=12&page_start=$start",
            "https://movie.douban.com/j/search_subjects?type=tv&tag=%E7%83%AD%E9%97%A8&page_limit=12&page_start=$start"
        )
        val merged = mutableListOf<VodCard>()
        val seen = HashSet<String>()

        urls.forEach { u ->
            runCatching {
                val req = Request.Builder()
                    .url(u)
                    .header("User-Agent", UA)
                    .header("Referer", "https://movie.douban.com/explore")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val body = resp.body?.string().orEmpty()
                    val arr = JSONObject(body).optJSONArray("subjects") ?: JSONArray()
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val id = o.optString("id")
                        val title = o.optString("title").trim()
                        if (id.isBlank() || title.isBlank() || !seen.add(id)) continue
                        val rate = o.optString("rate").trim()
                        val cover = o.optString("cover").trim()
                        merged.add(
                            VodCard(
                                id = id,
                                title = title,
                                poster = cover,
                                remarks = if (rate.isNotBlank()) "豆瓣 $rate" else "豆瓣热榜",
                                detailUrl = o.optString("url"),
                                siteId = DOUBAN_SITE_ID
                            )
                        )
                    }
                }
            }
        }
        if (merged.isNotEmpty()) {
            CACHE[page] = (now + 10 * 60_000L) to merged
        }
        return merged
    }

    const val DOUBAN_SITE_ID = "__douban_hot__"
}
