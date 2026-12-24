package com.videoshell.app.core.ai

import android.content.Context
import android.util.Base64
import com.videoshell.app.core.log.AppDiagnosticLog
import com.videoshell.app.core.log.LogCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.File
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

data class VodCard(
    val id: String,
    val title: String,
    val poster: String,
    val remarks: String = "",
    val detailUrl: String = "",
    val siteId: String = ""
)

data class SiteCategory(
    val id: String,
    val name: String,
    val url: String = ""
) {
    companion object {
        val ALL = SiteCategory("__all__", "全部")
        val DOUBAN = SiteCategory("__douban__", "豆瓣热榜")
    }
}

data class EpisodeItem(
    val epId: String,
    val title: String,
    val playUrl: String,
    val route: String
)

data class SourceGroup(
    val name: String,
    val episodes: List<EpisodeItem>
)

data class QualityOption(
    val label: String,
    val url: String
)

data class DanmakuItem(
    val timeMs: Long,
    val text: String,
    val colorInt: Int = 0xFFFFFFFF.toInt()
)

data class VodDetail(
    val id: String,
    val title: String,
    val poster: String,
    val remarks: String = "",
    val description: String = "",
    val sources: List<SourceGroup> = emptyList(),
    val danmakuUrl: String? = null,
    val actors: String = "",
    val director: String = "",
    val year: String = "",
    val area: String = "",
    val genre: String = "",
    val score: String = ""
)

data class ResolvedStream(
    val sourceName: String,
    val episode: EpisodeItem,
    val streamUrl: String,
    val headers: Map<String, String>,
    val qualities: List<QualityOption> = emptyList(),
    val danmakuUrl: String? = null,
    val ttfbMs: Long = 0L,
    val isValid: Boolean = false
)

/**
 * 原生播放器 5 大控制能力矩阵（true=亮起可点，false=置灰不可点）
 */
data class PlaybackCapabilities(
    val speed: Boolean = true,
    val quality: Boolean = false,
    val danmaku: Boolean = false,
    val switchSource: Boolean = false,
    val episodes: Boolean = false
)

/**
 * 手机本机通用 SiteSchema 执行引擎（内存缓存 + 分类过滤 + 真实搜剧 + 弹幕拉取 + 并发测速 + 隐藏WebView兜底）
 */
class AiSiteRunner(
    private val schema: JSONObject,
    private val client: OkHttpClient,
    private val appContext: Context? = null
) {
    private val siteInfo = schema.optJSONObject("siteInfo")
    val siteId: String = siteInfo?.optString("id").orEmpty().ifBlank { "ai_site" }
    val siteName: String = siteInfo?.optString("name").orEmpty().ifBlank { siteId }
    private val baseUrl: String = siteInfo?.optString("baseUrl").orEmpty().trimEnd('/')

    val headers: Map<String, String> = buildMap {
        put("User-Agent", UA)
        // MacCMS 播放流托管在独立第三方 CDN，不附带 API 域名 Referer 可大幅减少 403 防盗链拒载
        val isMacCms = schema.optString("mode").equals("MACCMS_JSON", true)
        if (!isMacCms && baseUrl.isNotBlank()) put("Referer", "$baseUrl/")
        if (!isMacCms) {
            siteInfo?.optJSONObject("headers")?.let { hdr ->
                hdr.keys().forEach { k -> put(k, hdr.optString(k)) }
            }
        }
    }

    /**
     * 动态获取当前站点自己真实拥有的分类列表（不再写死 4 个固定分类）：
     * - MacCMS 站：实时从 ac=list 拉取该站真实叶子分类（过滤伦理/福利等不良分类）
     * - PPnix 中文：返回电影/电视剧/动画/真人秀及热门题材真实筛选入口
     * - 247看 / ZIP0：返回站点真实频道列表
     * - AI 新解析的任意 HTML 网站：自动扫描站点导航栏提取真实分类名称与跳转链接
     */
    fun fetchCategories(): List<SiteCategory> {
        CATEGORY_CACHE[siteId]?.takeIf { it.isNotEmpty() }?.let { return it }
        val cfg = schema.optJSONObject("homeList") ?: return emptyList()
        val mode = cfg.optString("mode", schema.optString("mode", "API_JSON"))
        val url = cfg.optString("url").trim()

        val list = mutableListOf<SiteCategory>()
        val nsfwRe = Regex("(伦理|福利|里番|成人|情色|写真|美女|主播|三级|午夜|18禁|VIP|解说|预告|公告|专题)", RegexOption.IGNORE_CASE)

        when {
            mode.equals("MACCMS_JSON", true) && url.isNotBlank() -> {
                runCatching {
                    val sep = if (url.contains("?")) "&" else "?"
                    val (code, body) = httpGetRaw("${url}${sep}ac=list&pg=1")
                    if (code == 200 && body.isNotBlank()) {
                        val cls = JSONObject(body).optJSONArray("class") ?: JSONArray()
                        val raw = mutableListOf<Triple<String, String, String>>()
                        for (i in 0 until cls.length()) {
                            val c = cls.optJSONObject(i) ?: continue
                            val id = c.optString("type_id").trim()
                            val pid = c.optString("type_pid", "0").trim()
                            val name = c.optString("type_name").trim()
                            if (id.isBlank() || name.isBlank() || nsfwRe.containsMatchIn(name)) continue
                            raw.add(Triple(id, pid, name))
                        }
                        // 识别哪些 ID 是有子分类的父容器，跳过空父容器直出真实可看子分类
                        val parentIds = raw.mapNotNull { it.second.takeIf { p -> p.isNotBlank() && p != "0" } }.toSet()
                        val parentNames = setOf("电影", "连续剧", "电视剧", "综艺", "动漫", "电影片", "电视连续剧")
                        val leaves = raw.filter { (id, _, name) -> id !in parentIds && !(parentIds.isEmpty() && name in parentNames && raw.size > 6) }
                        val chosen = if (leaves.isNotEmpty()) leaves else raw
                        chosen.take(24).forEach { (id, _, name) ->
                            list.add(SiteCategory(id = id, name = name))
                        }
                    }
                }
            }

            siteId == "ppnix" -> {
                list.addAll(
                    listOf(
                        SiteCategory("movie", "电影", "https://www.ppnix.com/cn/movie/"),
                        SiteCategory("tv", "电视剧", "https://www.ppnix.com/cn/tv/"),
                        SiteCategory("anime", "动画", "https://www.ppnix.com/cn/tv/%E5%8A%A8%E7%94%BB----.html"),
                        SiteCategory("variety", "真人秀", "https://www.ppnix.com/cn/tv/%E7%9C%9F%E4%BA%BA%E7%A7%80----.html"),
                        SiteCategory("scifi", "科幻", "https://www.ppnix.com/cn/movie/%E7%A7%91%E5%B9%BB----.html"),
                        SiteCategory("action", "动作", "https://www.ppnix.com/cn/movie/%E5%8A%A8%E4%BD%9C----.html"),
                        SiteCategory("comedy", "喜剧", "https://www.ppnix.com/cn/movie/%E5%96%9C%E5%89%A7----.html"),
                        SiteCategory("suspense", "悬疑", "https://www.ppnix.com/cn/tv/%E6%82%AC%E7%96%91----.html"),
                        SiteCategory("crime", "犯罪", "https://www.ppnix.com/cn/tv/%E7%8A%AF%E7%BD%AA----.html"),
                        SiteCategory("fantasy", "奇幻", "https://www.ppnix.com/cn/tv/%E5%A5%87%E5%B9%BB----.html")
                    )
                )
            }

            siteId == "247kan" -> {
                list.addAll(
                    listOf(
                        SiteCategory("1", "电影"),
                        SiteCategory("2", "电视剧"),
                        SiteCategory("3", "综艺"),
                        SiteCategory("4", "动漫"),
                        SiteCategory("5", "短剧")
                    )
                )
            }

            siteId == "zip0" -> {
                list.addAll(
                    listOf(
                        SiteCategory("电影", "电影"),
                        SiteCategory("剧", "电视剧"),
                        SiteCategory("动漫", "动漫"),
                        SiteCategory("综艺", "综艺"),
                        SiteCategory("短剧", "短剧")
                    )
                )
            }

            siteId == "souju3" -> {
                list.addAll(
                    listOf(
                        SiteCategory("电视剧", "电视剧"),
                        SiteCategory("电影", "电影"),
                        SiteCategory("动漫", "动漫"),
                        SiteCategory("综艺", "综艺"),
                        SiteCategory("短剧", "短剧")
                    )
                )
            }

            url.startsWith("http") -> {
                // 任意 AI 自动解析接入的新网页站：自动从站点导航栏提取真实分类名称与 URL
                runCatching {
                    val (code, body) = httpGetRaw(url)
                    if (code == 200 && body.isNotBlank()) {
                        val doc = Jsoup.parse(body, url)
                        val navLinks = doc.select("nav a[href], header a[href], .nav a[href], .menu a[href], .navbar a[href]")
                        val skipTextRe = Regex("^(首页|主页|home|登录|注册|搜索|留言|求片|下载|app|客户端|排行|热榜|专题|资讯|明星|演员|更多|全部|返回|历史|收藏)$", RegexOption.IGNORE_CASE)
                        val seenNames = HashSet<String>()
                        for (a in navLinks) {
                            val txt = a.text().trim()
                            val href = a.absUrl("href").trim()
                            if (txt.length !in 2..6 || href.isBlank() || href == url || href == "$url/" || href.contains("javascript:") || href.contains("#")) continue
                            if (skipTextRe.matches(txt) || nsfwRe.containsMatchIn(txt)) continue
                            if (!seenNames.add(txt)) continue
                            list.add(SiteCategory(id = href, name = txt, url = href))
                            if (list.size >= 12) break
                        }
                    }
                }
            }
        }

        if (list.isNotEmpty()) {
            CATEGORY_CACHE[siteId] = list
        }
        return list
    }

    fun fetchHome(
        limit: Int = 24,
        category: String = "全部",
        page: Int = 1,
        forceRefresh: Boolean = false,
        categoryId: String = "",
        categoryUrl: String = ""
    ): List<VodCard> {
        val catKey = categoryId.ifBlank { category }
        val cacheKey = "$siteId:$catKey:p$page"
        if (!forceRefresh) {
            HOME_CACHE[cacheKey]?.takeIf { it.first > System.currentTimeMillis() }?.let { return it.second }
        }
        val cfg = schema.optJSONObject("homeList") ?: return emptyList()
        val mode = cfg.optString("mode", schema.optString("mode", "API_JSON"))
        val url = cfg.optString("url")

        val result = mutableListOf<VodCard>()
        val seen = HashSet<String>()

        // 0) 标准 MacCMS V10 JSON 资源站引擎（优先直用真实动态 type_id，零猜词 100% 精准对应）
        if (mode.equals("MACCMS_JSON", true)) {
            val apiBase = url.trim()
            val sep = if (apiBase.contains("?")) "&" else "?"
            val candidateUrls = when {
                category == "全部" || categoryId == SiteCategory.ALL.id -> {
                    listOf("${apiBase}${sep}ac=detail&pg=$page")
                }
                categoryId.isNotBlank() && categoryId.all { it.isDigit() } -> {
                    listOf("${apiBase}${sep}ac=detail&t=$categoryId&pg=$page")
                }
                else -> {
                    val leafIds = resolveMacCmsLeafTypeIds(apiBase, category)
                    if (leafIds.isNotEmpty()) {
                        (0 until leafIds.size.coerceAtMost(3)).map { offset ->
                            val subIdx = (page - 1 + offset) % leafIds.size
                            val subPage = ((page - 1) / leafIds.size) + 1
                            "${apiBase}${sep}ac=detail&t=${leafIds[subIdx]}&pg=$subPage"
                        }
                    } else emptyList()
                }
            }
            for (reqUrl in candidateUrls) {
                val (code, body) = httpGetRaw(reqUrl)
                if (code == 200 && body.isNotBlank()) {
                    runCatching {
                        val arr = JSONObject(body).optJSONArray("list") ?: JSONArray()
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            val vid = o.optString("vod_id")
                            val title = o.optString("vod_name")
                            if (vid.isBlank() || title.isBlank() || !seen.add(vid)) continue
                            val pic = resolveUrl(o.optString("vod_pic"))
                            val rem = o.optString("vod_remarks")
                            val card = VodCard(vid, title, pic, rem, "${apiBase}${sep}ac=detail&ids=$vid", siteId)
                            result.add(card)
                            parseMacCmsDetail(o, card)?.let { det ->
                                DETAIL_CACHE["$siteId:$vid"] = (System.currentTimeMillis() + 10 * 60_000L) to det
                            }
                        }
                    }
                    if (result.isNotEmpty()) {
                        HOME_CACHE[cacheKey] = (System.currentTimeMillis() + 5 * 60_000L) to result
                        if (page == 1 && appContext != null) saveDiskHomeCache(appContext, siteId, catKey, result)
                        return result
                    }
                }
            }
            return result
        }

        // 0.5) 搜剧AI (souju3.com) 原生 HMAC-SHA256 极速直连（零 WebView、48 部首屏 + 真 cursor 翻页）
        if (siteId == "souju3") {
            val soujuCards = Souju3NativeClient.fetchHome(client, page, category, limit)
            if (soujuCards.isNotEmpty()) {
                HOME_CACHE[cacheKey] = (System.currentTimeMillis() + 5 * 60_000L) to soujuCards
                if (page == 1 && appContext != null) saveDiskHomeCache(appContext, siteId, catKey, soujuCards)
                return soujuCards
            }
        }

        // 1) 247kan 真分页接口（全部 & 任意动态 type_id 全支持无限翻页）
        if (siteId == "247kan") {
            val typeId = categoryId.toIntOrNull() ?: when (category) {
                "电影" -> 1
                "电视剧" -> 2
                "综艺" -> 3
                "动漫" -> 4
                "短剧" -> 5
                else -> 0
            }
            val apiUrl = if (typeId > 0) {
                "https://247kan.com/api/videos?type_id=$typeId&page=$page&limit=$limit"
            } else {
                "https://247kan.com/api/videos?page=$page&limit=$limit"
            }
            val (code, body) = httpGetRaw(apiUrl)
            if (code == 200 && body.isNotBlank()) {
                runCatching {
                    val obj = JSONObject(body)
                    val arr = obj.optJSONArray("data") ?: obj.optJSONObject("data")?.optJSONArray("videos") ?: JSONArray()
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val vid = o.optString("vod_id")
                        val title = o.optString("vod_name")
                        if (vid.isBlank() || title.isBlank() || !seen.add(vid)) continue
                        result.add(
                            VodCard(
                                id = vid,
                                title = title,
                                poster = resolveUrl(o.optString("vod_pic").ifBlank { o.optString("vod_tmdb_poster") }),
                                remarks = o.optString("vod_remarks"),
                                detailUrl = "https://247kan.com/detail/$vid",
                                siteId = siteId
                            )
                        )
                    }
                }
                if (result.isNotEmpty()) {
                    HOME_CACHE[cacheKey] = (System.currentTimeMillis() + 5 * 60_000L) to result
                    if (page == 1 && appContext != null) saveDiskHomeCache(appContext, siteId, catKey, result)
                    return result
                }
            }
        }

        // 2) zip0 真分页/分类加载（第1页全部用热门房，翻页或切分类走 /api/videos/search?query=）
        if (siteId == "zip0" && (page > 1 || category != "全部")) {
            val kw = if (category != "全部") categoryId.ifBlank { category }
            else listOf("2026", "2025", "2024", "热门", "电影", "剧")[(page - 2).coerceAtLeast(0) % 6]
            val fetched = search(kw)
            if (fetched.isNotEmpty()) {
                val slice = fetched.drop(((page - 1) * 18) % fetched.size.coerceAtLeast(1)).take(limit)
                if (slice.isNotEmpty()) {
                    HOME_CACHE[cacheKey] = (System.currentTimeMillis() + 5 * 60_000L) to slice
                    if (page == 1 && appContext != null) saveDiskHomeCache(appContext, siteId, catKey, slice)
                    return slice
                }
            }
        }

        // 3) PPnix 中文动态分类真翻页（自动适配电影/电视剧/动画/真人秀/科幻/动作等全部题材 URL）
        if (siteId == "ppnix" && (page > 1 || category != "全部")) {
            val pageUrl = when {
                categoryUrl.startsWith("http") && categoryUrl.endsWith("----.html") -> {
                    if (page <= 1) categoryUrl else categoryUrl.replace("----.html", "---${page - 1}-.html")
                }
                categoryUrl.startsWith("http") -> {
                    val base = categoryUrl.trimEnd('/')
                    if (page <= 1) "$base/" else "$base/---${page - 1}-.html"
                }
                else -> {
                    val subPath = if (page % 2 == 0) "movie" else "tv"
                    val subPageIdx = (page / 2).coerceAtLeast(1)
                    "https://www.ppnix.com/cn/$subPath/---$subPageIdx-.html"
                }
            }
            val (code, body) = httpGetRaw(pageUrl)
            if (code == 200 && body.isNotBlank()) {
                parseHtmlCards(body, pageUrl, cfg, limit, result, seen)
                if (result.isNotEmpty()) {
                    HOME_CACHE[cacheKey] = (System.currentTimeMillis() + 5 * 60_000L) to result
                    if (page == 1 && appContext != null) saveDiskHomeCache(appContext, siteId, catKey, result)
                    return result
                }
            }
        }

        // 4) AI 新解析的任意 HTML 网页站：支持直接抓取站点动态提取的分类页 URL
        if (categoryUrl.startsWith("http") && !mode.equals("API_JSON", true) && !mode.equals("MACCMS_JSON", true)) {
            val (code, body) = httpGetRaw(categoryUrl)
            if (code == 200 && body.isNotBlank()) {
                parseHtmlCards(body, categoryUrl, cfg, limit, result, seen)
                if (result.isNotEmpty()) {
                    HOME_CACHE[cacheKey] = (System.currentTimeMillis() + 5 * 60_000L) to result
                    if (page == 1 && appContext != null) saveDiskHomeCache(appContext, siteId, catKey, result)
                    return result
                }
            }
        }

        if (mode.equals("WEBVIEW_SNIFF", true) && appContext != null) {
            val sniffLimit = maxOf(limit, 80)
            val captured = runBlocking { HiddenWebViewBridge.capture(appContext, url, timeoutMs = 9500L) }
            // 优先解析隐藏 WebView 截获到的签名 JSON 接口（如 souju3.com /v1/feed/home，一次性取全站全部版块影片）
            val itemsPath = cfg.optString("itemsPath", "")
            val fields = cfg.optJSONObject("fields") ?: JSONObject()
            if (itemsPath.isNotBlank()) {
                for (cap in captured.capturedApis) {
                    if (result.size >= sniffLimit) break
                    runCatching {
                        val root: Any = if (cap.sample.trim().startsWith("[")) JSONArray(cap.sample) else JSONObject(cap.sample)
                        val arr = extractJsonArray(root, itemsPath)
                        for (i in 0 until arr.length()) {
                            if (result.size >= sniffLimit) break
                            val it = arr.optJSONObject(i) ?: continue
                            val vid = getByPathStr(it, fields.optString("id", "id"))
                            val title = getByPathStr(it, fields.optString("title", "title"))
                            if (vid.isBlank() || title.isBlank() || !seen.add(vid)) continue
                            var poster = ""
                            for (pf in fields.optString("poster", "pic").split("|")) {
                                val v = getByPathStr(it, pf.trim())
                                if (v.isNotBlank()) { poster = resolveUrl(v); break }
                            }
                            val remarks = getByPathStr(it, fields.optString("remarks", ""))
                            val dUrl = fields.optString("detailUrlTemplate", "").replace("{id}", vid)
                            result.add(VodCard(vid, title, poster, remarks, dUrl, siteId))
                        }
                    }
                }
            }
            if (result.isEmpty() && captured.html.isNotBlank()) {
                parseHtmlCards(captured.html, captured.finalUrl, cfg, sniffLimit, result, seen)
            }
        } else {
            val (code, body) = httpGetRaw(url)
            if (code == 401 || code == 403 || body.isBlank()) {
                // 自动触发隐藏 WebView 兜底（覆盖前端 JS 签名站如 souju3.com）
                if (appContext != null) {
                    val captured = runBlocking { HiddenWebViewBridge.capture(appContext, url, timeoutMs = 9500L) }
                    if (captured.html.isNotBlank()) {
                        parseHtmlCards(captured.html, captured.finalUrl, cfg, limit, result, seen)
                    }
                }
            } else if (mode.equals("API_JSON", true)) {
                val root: Any = if (body.trim().startsWith("[")) JSONArray(body) else JSONObject(body)
                val fields = cfg.optJSONObject("fields") ?: JSONObject()

                // 1) 若指定了非“全部”分类，优先从 data.categories[] 中精准提取对应分类影片
                val rawItems: JSONArray = if (category != "全部" && root is JSONObject) {
                    extractCategoryItems(root, category) ?: extractJsonArray(root, cfg.optString("itemsPath"))
                } else {
                    extractJsonArray(root, cfg.optString("itemsPath"))
                }

                val filteredByCategory = category != "全部" && root is JSONObject && extractCategoryItems(root, category) != null

                for (i in 0 until rawItems.length()) {
                    if (result.size >= limit) break
                    val it = rawItems.optJSONObject(i) ?: continue
                    // 若未能从 categories[] 直接命中，则按单条影片的分类字段做二次过滤
                    if (category != "全部" && !filteredByCategory) {
                        val catText = listOf(
                            it.optString("type_name"),
                            it.optString("vod_class"),
                            it.optString("category"),
                            it.optString("tags"),
                            it.optString("remarks"),
                            it.optString("vod_remarks")
                        ).joinToString(" ")
                        if (catText.isNotBlank() && !matchesCategory(catText, category)) continue
                    }

                    val vid = getByPathStr(it, fields.optString("id", "id"))
                    val title = getByPathStr(it, fields.optString("title", "title"))
                    if (vid.isBlank() || title.isBlank() || !seen.add(vid)) continue

                    var poster = ""
                    for (pf in fields.optString("poster", "pic").split("|")) {
                        val v = getByPathStr(it, pf.trim())
                        if (v.isNotBlank()) {
                            poster = resolveUrl(v)
                            break
                        }
                    }
                    val remarks = getByPathStr(it, fields.optString("remarks", ""))
                    val dField = fields.optString("detailUrlField", "")
                    val detailUrl = if (dField.isNotBlank()) {
                        resolveUrl(getByPathStr(it, dField))
                    } else {
                        fields.optString("detailUrlTemplate", "").replace("{id}", vid)
                    }
                    result.add(VodCard(vid, title, poster, remarks, detailUrl, siteId))
                }
            } else {
                parseHtmlCards(body, url, cfg, limit, result, seen)
            }
        }

        if (result.isNotEmpty()) {
            HOME_CACHE[cacheKey] = (System.currentTimeMillis() + 5 * 60_000L) to result
            if (page == 1 && appContext != null) saveDiskHomeCache(appContext, siteId, category, result)
        }
        return result
    }

    private fun parseHtmlCards(
        html: String,
        pageUrl: String,
        cfg: JSONObject,
        limit: Int,
        result: MutableList<VodCard>,
        seen: MutableSet<String>
    ) {
        val doc = Jsoup.parse(html, pageUrl)
        val itemSel = cfg.optString("itemSelector").ifBlank { "a[href]:has(img)" }
        val fields = cfg.optJSONObject("fields") ?: JSONObject()
        val idRegex = fields.optString("idRegex", "")
        val posterSel = fields.optString("posterSelector").ifBlank { "img" }

        val elements = runCatching { doc.select(itemSel) }.getOrElse { doc.select("a[href]:has(img)") }
        for (el in elements) {
            if (result.size >= limit) break
            val linkSel = fields.optString("linkSelector", "")
            val linkEl = when {
                linkSel.isNotBlank() -> runCatching { el.selectFirst(linkSel) }.getOrNull()
                el.tagName().equals("a", true) -> el
                else -> el.selectFirst("a[href]")
            }
            val href = linkEl?.absUrl("href").orEmpty()
            if (href.isBlank() || !seen.add(href)) continue

            val imgEl = runCatching { el.selectFirst(posterSel) }.getOrNull() ?: el.selectFirst("img")
            val titleSel = fields.optString("titleSelector", "")
            val titleEl = if (titleSel.isNotBlank()) runCatching { el.selectFirst(titleSel) }.getOrNull() ?: linkEl else linkEl
            val rawText = titleEl?.text().orEmpty().trim()
            val cleanText = if (rawText.matches(Regex("^\\d{4}$"))) "" else rawText
            val headingText = el.selectFirst("h1, h2, h3, h4, .title, .name, .module-poster-item-title")?.text().orEmpty().trim()
            val fallbackShort = el.text().trim().split(Regex("\\s+")).firstOrNull { it.length >= 2 }?.take(26).orEmpty()
            val title = titleEl?.attr("title").orEmpty()
                .ifBlank { linkEl?.attr("title").orEmpty() }
                .ifBlank { imgEl?.attr("alt").orEmpty() }
                .ifBlank { headingText }
                .ifBlank { cleanText.take(28) }
                .ifBlank { fallbackShort }
                .trim()
            if (title.isBlank()) continue

            var poster = ""
            if (imgEl != null) {
                for (a in listOf("data-original", "data-src", "data-echo", "data-lazy", "data-url", "data-bg", "src")) {
                    val v = imgEl.absUrl(a).ifBlank { resolveUrl(imgEl.attr(a)) }
                    if (v.isNotBlank() && !v.startsWith("data:image/")) {
                        poster = v
                        break
                    }
                }
            }
            if (poster.isBlank()) {
                for (node in listOf(el) + el.select("[data-original], [data-src], [data-bg], [style*=background]").take(4)) {
                    for (a in listOf("data-original", "data-src", "data-bg", "data-background")) {
                        val v = node.absUrl(a).ifBlank { resolveUrl(node.attr(a)) }
                        if (v.isNotBlank() && !v.startsWith("data:image/")) {
                            poster = v
                            break
                        }
                    }
                    if (poster.isNotBlank()) break
                    val st = node.attr("style")
                    if (st.contains("url(", true)) {
                        val m = BG_IMG_URL_RE.find(st)?.groupValues?.getOrNull(1).orEmpty()
                        if (m.isNotBlank()) {
                            poster = resolveUrl(m)
                            break
                        }
                    }
                }
            }
            if (poster.isBlank()) continue
            val vid = if (idRegex.isNotBlank()) {
                Regex(idRegex).find(href)?.groupValues?.getOrNull(1) ?: href
            } else href
            result.add(VodCard(vid, title, poster, "", href, siteId))
        }
    }

    private fun extractCategoryItems(root: JSONObject, category: String): JSONArray? {
        val cats = getByPathObj(root, "data.categories") as? JSONArray
            ?: root.optJSONArray("categories")
            ?: return null
        val merged = JSONArray()
        for (i in 0 until cats.length()) {
            val c = cats.optJSONObject(i) ?: continue
            val cname = firstNonEmpty(c.optString("type_name"), c.optString("name"), c.optString("title"))
            if (matchesCategory(cname, category)) {
                val vids = c.optJSONArray("videos") ?: c.optJSONArray("items") ?: c.optJSONArray("list") ?: continue
                for (j in 0 until vids.length()) merged.put(vids.opt(j))
            }
        }
        return if (merged.length() > 0) merged else null
    }

    private fun matchesCategory(text: String, category: String): Boolean {
        val t = text.lowercase()
        val excludes = CATEGORY_EXCLUDES[category].orEmpty()
        if (excludes.any { t.contains(it) }) return false
        val keywords = CATEGORY_KEYWORDS[category] ?: return true
        return keywords.any { t.contains(it) }
    }

    /**
     * 精准获取 MacCMS 站点某个大类下的全部叶子子分类 ID：
     * MacCMS 中 type_id=1(电影)/2(连续剧) 通常是空父容器，真实上万部影片都在动作片/喜剧片/国产剧/欧美剧等子分类中。
     */
    private fun resolveMacCmsLeafTypeIds(apiBase: String, category: String): List<String> {
        val catMap = MACCMS_CLASS_CACHE.getOrPut(siteId) {
            val map = LinkedHashMap<String, String>()
            runCatching {
                val sep = if (apiBase.contains("?")) "&" else "?"
                val (code, body) = httpGetRaw("${apiBase}${sep}ac=list&pg=1")
                if (code == 200 && body.isNotBlank()) {
                    val cls = JSONObject(body).optJSONArray("class") ?: JSONArray()
                    for (i in 0 until cls.length()) {
                        val c = cls.optJSONObject(i) ?: continue
                        val id = c.optString("type_id")
                        val name = c.optString("type_name").trim()
                        if (id.isNotBlank() && name.isNotBlank()) map[id] = name
                    }
                }
            }
            map
        }
        val parentNames = setOf("电影", "连续剧", "电视剧", "综艺", "动漫", "电影片", "电视连续剧")
        val leaves = catMap.entries.filter { (_, name) ->
            name !in parentNames && matchesCategory(name, category)
        }.map { it.key }
        if (leaves.isNotEmpty()) return leaves
        return catMap.entries.filter { (_, name) -> matchesCategory(name, category) }.map { it.key }
    }

    private fun parseMacCmsDetail(o: JSONObject, card: VodCard): VodDetail? {
        val playFroms = o.optString("vod_play_from").split("$$$")
        val playUrls = o.optString("vod_play_url").split("$$$")
        val sources = mutableListOf<SourceGroup>()
        for (i in playUrls.indices) {
            val route = playFroms.getOrNull(i)?.trim().orEmpty().ifBlank { "线路${i + 1}" }
            val rawGroup = playUrls[i].trim()
            if (rawGroup.isBlank()) continue
            val eps = rawGroup.split("#").mapIndexedNotNull { idx, seg ->
                val parts = seg.split("$", limit = 2)
                val epTitle = if (parts.size == 2) parts[0].trim().ifBlank { "第${idx + 1}集" } else "第${idx + 1}集"
                val epUrl = if (parts.size == 2) parts[1].trim() else parts[0].trim()
                if (!epUrl.startsWith("http")) return@mapIndexedNotNull null
                EpisodeItem("${idx + 1}", epTitle, epUrl, route)
            }
            if (eps.isNotEmpty()) sources.add(SourceGroup(route, eps))
        }
        if (sources.isEmpty()) return null
        sources.sortBy { sg ->
            if (DIRECT_MEDIA_RE.containsMatchIn(sg.episodes.first().playUrl)) 0 else 10
        }
        val rawDesc = o.optString("vod_content").ifBlank { o.optString("vod_blurb") }
        val cleanDesc = if (rawDesc.isNotBlank()) Jsoup.parse(rawDesc).text().replace("\u00A0", " ").trim() else ""
        return VodDetail(
            id = card.id,
            title = o.optString("vod_name").ifBlank { card.title },
            poster = resolveUrl(o.optString("vod_pic")).ifBlank { card.poster },
            remarks = o.optString("vod_remarks").ifBlank { card.remarks },
            description = cleanDesc,
            sources = sources,
            danmakuUrl = null,
            actors = o.optString("vod_actor").trim(),
            director = o.optString("vod_director").trim(),
            year = o.optString("vod_year").trim(),
            area = o.optString("vod_area").trim(),
            genre = firstNonEmpty(o.optString("vod_class"), o.optString("type_name")),
            score = firstNonEmpty(o.optString("vod_douban_score"), o.optString("vod_score")).takeIf { it != "0.0" && it != "0" }.orEmpty()
        )
    }

    fun search(keyword: String): List<VodCard> {
        val kw = keyword.trim()
        if (kw.isBlank()) return fetchHome()
        val encoded = URLEncoder.encode(kw, "UTF-8")
        val mode = schema.optString("mode", "")
        if (mode.equals("MACCMS_JSON", true)) {
            val apiBase = schema.optJSONObject("homeList")?.optString("url").orEmpty().trim()
            if (apiBase.isNotBlank()) {
                return runCatching {
                    val sep = if (apiBase.contains("?")) "&" else "?"
                    val (code, body) = httpGetRaw("${apiBase}${sep}ac=detail&wd=$encoded")
                    if (code != 200 || body.isBlank()) return@runCatching emptyList()
                    val arr = JSONObject(body).optJSONArray("list") ?: JSONArray()
                    (0 until arr.length()).mapNotNull { i ->
                        val o = arr.optJSONObject(i) ?: return@mapNotNull null
                        val vid = o.optString("vod_id")
                        val title = o.optString("vod_name")
                        if (vid.isBlank() || title.isBlank()) return@mapNotNull null
                        val card = VodCard(
                            id = vid,
                            title = title,
                            poster = resolveUrl(o.optString("vod_pic")),
                            remarks = o.optString("vod_remarks"),
                            detailUrl = "${apiBase}${sep}ac=detail&ids=$vid",
                            siteId = siteId
                        )
                        parseMacCmsDetail(o, card)?.let { det ->
                            DETAIL_CACHE["$siteId:$vid"] = (System.currentTimeMillis() + 10 * 60_000L) to det
                        }
                        card
                    }
                }.getOrDefault(emptyList())
            }
        }
        return runCatching {
            when (siteId) {
                "247kan" -> {
                    val body = httpGetRaw("https://247kan.com/api/videos?search=$encoded&limit=24").second
                    val data = JSONObject(body)
                    val arr = data.optJSONArray("data") ?: data.optJSONObject("data")?.optJSONArray("videos") ?: JSONArray()
                    (0 until arr.length()).mapNotNull { i ->
                        val o = arr.optJSONObject(i) ?: return@mapNotNull null
                        val vid = o.optString("vod_id")
                        if (vid.isBlank()) return@mapNotNull null
                        VodCard(
                            id = vid,
                            title = o.optString("vod_name"),
                            poster = resolveUrl(o.optString("vod_pic").ifBlank { o.optString("vod_tmdb_poster") }),
                            remarks = o.optString("vod_remarks"),
                            detailUrl = "https://247kan.com/detail/$vid",
                            siteId = siteId
                        )
                    }
                }
                "zip0" -> {
                    val body = httpGetRaw("https://zip0.com/api/videos/search?query=$encoded").second
                    val data = JSONObject(body)
                    val arr = data.optJSONArray("data") ?: data.optJSONArray("results") ?: data.optJSONArray("items") ?: JSONArray()
                    (0 until arr.length()).mapNotNull { i ->
                        val o = arr.optJSONObject(i) ?: return@mapNotNull null
                        val detailUrl = resolveUrl(o.optString("url").ifBlank { o.optString("href") })
                        val vid = o.optString("id").ifBlank { detailUrl.hashCode().toString() }
                        val title = o.optString("title").ifBlank { o.optString("name") }
                        if (title.isBlank()) return@mapNotNull null
                        VodCard(
                            id = vid,
                            title = title,
                            poster = resolveUrl(o.optString("poster").ifBlank { o.optString("image").ifBlank { o.optString("pic") } }),
                            remarks = o.optString("remarks").ifBlank { o.optString("category") },
                            detailUrl = detailUrl,
                            siteId = siteId
                        )
                    }
                }
                else -> fetchHome().filter { it.title.contains(kw, ignoreCase = true) }
            }
        }.getOrElse { fetchHome().filter { it.title.contains(kw, ignoreCase = true) } }
    }

    fun fetchDetail(card: VodCard): VodDetail {
        val ckey = "$siteId:${card.id}"
        DETAIL_CACHE[ckey]?.takeIf { it.first > System.currentTimeMillis() }?.let { return it.second }

        // 搜剧AI 原生直连详情与全集列表（零 WebView）
        if (siteId == "souju3") {
            val det = Souju3NativeClient.fetchDetail(client, card)
            if (det.sources.isNotEmpty()) {
                DETAIL_CACHE[ckey] = (System.currentTimeMillis() + 10 * 60_000L) to det
            }
            return det
        }

        val cfg = schema.optJSONObject("detail") ?: return VodDetail(card.id, card.title, card.poster)
        val mode = cfg.optString("mode", schema.optString("mode", "API_JSON"))
        if (mode.equals("MACCMS_JSON", true)) {
            val apiBase = schema.optJSONObject("homeList")?.optString("url").orEmpty().trim()
            val sep = if (apiBase.contains("?")) "&" else "?"
            val (c2, b2) = httpGetRaw("${apiBase}${sep}ac=detail&ids=${card.id}")
            if (c2 == 200 && b2.isNotBlank()) {
                runCatching {
                    val o = JSONObject(b2).optJSONArray("list")?.optJSONObject(0)
                    if (o != null) {
                        parseMacCmsDetail(o, card)?.let { det ->
                            DETAIL_CACHE[ckey] = (System.currentTimeMillis() + 10 * 60_000L) to det
                            return det
                        }
                    }
                }
            }
            return VodDetail(card.id, card.title, card.poster, card.remarks)
        }
        val tpl = cfg.optString("urlTemplate", "{detailUrl}")
        var url = tpl.replace("{id}", card.id).replace("{detailUrl}", card.detailUrl)
        if (!url.startsWith("http")) url = resolveUrl(url)

        var (code, body) = httpGetRaw(url)
        if ((code == 301 || code == 302) && body.contains("redirectTo")) {
            val newId = runCatching { JSONObject(body).optString("redirectTo") }.getOrDefault("")
            if (newId.isNotBlank()) {
                url = tpl.replace("{id}", newId).replace("{detailUrl}", card.detailUrl)
                val retry = httpGetRaw(url)
                code = retry.first
                body = retry.second
            }
        }

        val sources = mutableListOf<SourceGroup>()
        var title = card.title
        var rawDesc = ""
        var remarks = card.remarks
        var actors = ""
        var director = ""
        var year = ""
        var area = ""
        var genre = ""
        var score = ""
        val danmakuTpl = cfg.optString("danmakuUrlTemplate", "")
        var danmakuUrl: String? = null

        if (mode.equals("API_JSON", true) && code in 200..299 && body.trim().startsWith("{")) {
            val obj = JSONObject(body)
            val rootPath = cfg.optString("rootPath", "data")
            val root = (if (rootPath.isBlank()) obj else getByPathObj(obj, rootPath) as? JSONObject) ?: obj
            title = firstNonEmpty(root.optString("vod_name"), root.optString("title"), card.title)
            rawDesc = firstNonEmpty(root.optString("vod_content"), root.optString("description"))
            remarks = firstNonEmpty(root.optString("vod_remarks"), card.remarks)
            actors = firstNonEmpty(root.optString("vod_actor"), root.optString("actors"), root.optString("cast"))
            director = firstNonEmpty(root.optString("vod_director"), root.optString("director"))
            year = firstNonEmpty(root.optString("vod_year"), root.optString("year"))
            area = firstNonEmpty(root.optString("vod_area"), root.optString("area"), root.optString("region"))
            genre = firstNonEmpty(root.optString("vod_class"), root.optString("type_name"), root.optString("genre"))
            score = firstNonEmpty(root.optString("vod_douban_score"), root.optString("score")).takeIf { it != "0.0" && it != "0" }.orEmpty()

            val epPath = cfg.optString("episodesPath", "").ifBlank { if (root.has("episodes")) "episodes" else "" }
            if (epPath.isNotBlank()) {
                val eps = extractJsonArray(root, epPath)
                val grouped = LinkedHashMap<String, MutableList<EpisodeItem>>()
                val rField = cfg.optString("routeField", "route")
                for (i in 0 until eps.length()) {
                    val e = eps.optJSONObject(i) ?: continue
                    val rName = firstNonEmpty(e.optString(rField), e.optString("from"), "默认线路")
                    val epId = firstNonEmpty(e.optString("episode_number"), e.optString("episode"), (i + 1).toString())
                    val epTitle = firstNonEmpty(e.optString("name"), e.optString("title"), "第${epId}集")
                    val playUrl = firstNonEmpty(e.optString("url"), e.optString("play_url"))
                    grouped.getOrPut(rName) { mutableListOf() }.add(EpisodeItem(epId, epTitle, playUrl, rName))
                }
                grouped.forEach { (rName, list) -> sources.add(SourceGroup(rName, list)) }
            }
            if (danmakuTpl.isNotBlank() && !danmakuTpl.equals("null", true)) {
                danmakuUrl = danmakuTpl.replace("{id}", card.id).replace("{ep}", "1").replace("{episode}", "1")
            }
        } else {
            val m3u8Hits = M3U8_RE.findAll(body).map { it.value.replace("\\/", "/") }.distinct().take(12).toList()
            if (m3u8Hits.isNotEmpty()) {
                sources.add(SourceGroup("直连HLS", m3u8Hits.mapIndexed { idx, u -> EpisodeItem("${idx + 1}", "第${idx + 1}集", u, "直连HLS") }))
            }
            PLAYER_AAAA_RE.find(body)?.groupValues?.getOrNull(1)?.let { jsonStr ->
                runCatching {
                    val p = JSONObject(jsonStr)
                    var rawU = p.optString("url")
                    when (p.optInt("encrypt", 0)) {
                        1 -> rawU = URLDecoder.decode(rawU, "UTF-8")
                        2 -> rawU = URLDecoder.decode(String(Base64.decode(rawU, Base64.DEFAULT)), "UTF-8")
                    }
                    if (rawU.startsWith("http")) {
                        sources.add(SourceGroup(p.optString("from").ifBlank { "主线路" }, listOf(EpisodeItem("1", "第1集", rawU, "player_aaaa"))))
                    }
                }
            }
            // 若 schema 配置了 playResolve.directTemplate（如 PPnix 直连 m3u8 模板），优先解析页面内 m3u8=['1080P'] 或 m3u8=['1','2',...] 全集数组
            val directTpl = schema.optJSONObject("playResolve")?.optString("directTemplate").orEmpty()
            if (sources.isEmpty() && directTpl.isNotBlank()) {
                val arrMatch = PPNIX_M3U8_ARR_RE.find(body)?.groupValues?.getOrNull(1).orEmpty()
                val items = Regex("""['"]([^'"]+)['"]""").findAll(arrMatch)
                    .map { it.groupValues[1].trim() }
                    .filter { it.isNotBlank() }
                    .toList()
                if (items.isNotEmpty()) {
                    val eps = items.mapIndexed { idx, epKey ->
                        val epUrl = directTpl
                            .replace("{id}", card.id)
                            .replace("/1.m3u8", "/$epKey.m3u8")
                            .replace("{ep}", epKey)
                        val epTitle = if (epKey.all { it.isDigit() }) "第${epKey}集" else epKey
                        EpisodeItem("${idx + 1}", epTitle, epUrl, "direct")
                    }
                    sources.add(SourceGroup("直连高清", eps))
                } else {
                    val directUrl = directTpl.replace("{id}", card.id).replace("{ep}", "1")
                    if (directUrl.startsWith("http")) {
                        sources.add(SourceGroup("直连线路", listOf(EpisodeItem("1", "第1集", directUrl, "direct"))))
                    }
                }
            }
            // 通用两跳选集自动识别（覆盖 80%+ 苹果CMS/首涂/海螺/短剧等两跳 HTML 影视站：详情页 -> /vodplay/ 等播放页选集）
            if (sources.isEmpty() && body.isNotBlank()) {
                runCatching {
                    val dDoc = Jsoup.parse(body, url)
                    val playlistSelectors = listOf(
                        ".module-play-list-content",
                        ".module-play-list",
                        ".stui-content__playlist",
                        ".myui-content__list",
                        ".fed-play-item",
                        ".playlist",
                        ".play-list",
                        "ul[class*=play]",
                        "div[class*=play-list]",
                        "div[class*=episode]"
                    )
                    val seenGroupUrls = HashSet<String>()
                    var groupIdx = 0
                    for (sel in playlistSelectors) {
                        val containers = dDoc.select(sel)
                        for (box in containers) {
                            val links = box.select("a[href]")
                            val eps = mutableListOf<EpisodeItem>()
                            val seenEp = HashSet<String>()
                            for (a in links) {
                                val href = a.absUrl("href").trim()
                                // 过滤同页 # 锚点（如 MuteFun 的 #video-3078-source-2 线路切换 Tab）
                                if (!href.startsWith("http") || href == url || href.substringBefore("#") == url.substringBefore("#") || href.contains("javascript:") || !seenEp.add(href)) continue
                                val txt = a.text().trim().ifBlank { a.attr("title").trim() }.ifBlank { "第${eps.size + 1}集" }
                                if (txt.length > 24) continue
                                eps.add(EpisodeItem("${eps.size + 1}", txt, href, "html_play"))
                            }
                            if (eps.isNotEmpty() && seenGroupUrls.add(eps.first().playUrl)) {
                                groupIdx++
                                sources.add(SourceGroup("线路$groupIdx", eps))
                            }
                        }
                        if (sources.isNotEmpty()) break
                    }
                    // 兜底：若没有标准容器类，直接扫描页面内所有 /vodplay/ /play/ /watch /bofang /kan 或数字-数字播放链接
                    if (sources.isEmpty()) {
                        val playLinkRe = Regex("(/vodplay/|/play/|/watch/|/ep/|/episode/|/bofang/|/kan/|/\\d+-\\d+-\\d+)", RegexOption.IGNORE_CASE)
                        val eps = mutableListOf<EpisodeItem>()
                        val seenEp = HashSet<String>()
                        for (a in dDoc.select("a[href]")) {
                            if (a.closest("nav, header, footer") != null) continue
                            val href = a.absUrl("href").trim()
                            if (!href.startsWith("http") || !playLinkRe.containsMatchIn(href) || !seenEp.add(href)) continue
                            val txt = a.text().trim().ifBlank { "第${eps.size + 1}集" }.take(20)
                            eps.add(EpisodeItem("${eps.size + 1}", txt, href, "html_play"))
                            if (eps.size >= 120) break
                        }
                        if (eps.isNotEmpty()) {
                            sources.add(SourceGroup("网页播放线", eps))
                        }
                    }
                    if (sources.isNotEmpty()) {
                        AppDiagnosticLog.i(
                            LogCategory.DETAIL,
                            siteId,
                            "两跳选集识别成功：《${card.title}》共 ${sources.size} 条线路/${sources.first().episodes.size} 集",
                            detail = "detailUrl=$url ep0=${sources.first().episodes.first().playUrl}"
                        )
                    }
                }
            }
            // 若直连与两跳选集均未抓到线路且存在隐藏 WebView 环境，自动用隐藏 WebView 渲染抓流（兼容 souju3.com 等前端签名站）
            if (sources.isEmpty() && appContext != null && url.startsWith("http")) {
                val captured = runBlocking { HiddenWebViewBridge.capture(appContext, url, timeoutMs = 9500L) }
                if (captured.capturedMediaUrls.isNotEmpty()) {
                    sources.add(
                        SourceGroup(
                            "WebView嗅探",
                            captured.capturedMediaUrls.take(6).mapIndexed { idx, mUrl ->
                                EpisodeItem("${idx + 1}", "线路${idx + 1}", mUrl, "webview")
                            }
                        )
                    )
                } else {
                    AppDiagnosticLog.w(
                        LogCategory.DETAIL,
                        siteId,
                        "详情页未识别到直连流或选集链接：《${card.title}》",
                        detail = "detailUrl=$url httpCode=$code htmlLen=${body.length}",
                        faultType = "APP_PARSER"
                    )
                }
            }
            if (danmakuTpl.isNotBlank() && !danmakuTpl.equals("null", true)) {
                danmakuUrl = danmakuTpl.replace("{id}", card.id).replace("{title}", URLEncoder.encode(card.title, "UTF-8")).replace("{ep}", "1").replace("{episode}", "1")
            }
        }

        // 从 HTML 详情页补充提取导演/演员/简介（覆盖 PPnix 与任意 AI 解析站点）
        if (rawDesc.isBlank() || actors.isBlank()) {
            runCatching {
                val dDoc = Jsoup.parse(body, url)
                if (rawDesc.isBlank()) {
                    rawDesc = dDoc.selectFirst("meta[name=description]")?.attr("content").orEmpty()
                        .ifBlank { dDoc.selectFirst(".desc, .detail-desc, .vod-content, .synopsis, p")?.text().orEmpty() }
                }
                val pageText = dDoc.text()
                if (director.isBlank()) {
                    director = Regex("(?:导演|Director)[：: ]\\s*([^\\n\\r/|·]{2,36})").find(pageText)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                }
                if (actors.isBlank()) {
                    actors = Regex("(?:主演|演员|Cast)[：: ]\\s*([^\\n\\r|]{2,80})").find(pageText)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                }
                if (year.isBlank()) {
                    year = Regex("(?:年份|年代|上映)[：: ]\\s*(19\\d{2}|20\\d{2})").find(pageText)?.groupValues?.getOrNull(1).orEmpty()
                }
                if (area.isBlank()) {
                    area = Regex("(?:地区|国家)[：: ]\\s*([\\u4e00-\\u9fa5A-Za-z ]{2,14})").find(pageText)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                }
            }
        }

        // 用 Jsoup 彻底清洗 <p>&nbsp; 等 HTML 标签与实体
        val cleanDesc = if (rawDesc.isNotBlank()) Jsoup.parse(rawDesc).text().replace("\u00A0", " ").trim() else ""

        // 高速直连 .m3u8/.mp4 线路自动排最前
        sources.sortBy { sg ->
            if (sg.episodes.isEmpty()) 99
            else if (DIRECT_MEDIA_RE.containsMatchIn(sg.episodes.first().playUrl)) 0 else 10
        }
        val detail = VodDetail(
            id = card.id,
            title = title,
            poster = card.poster,
            remarks = remarks,
            description = cleanDesc,
            sources = sources,
            danmakuUrl = danmakuUrl,
            actors = actors,
            director = director,
            year = year,
            area = area,
            genre = genre,
            score = score
        )
        DETAIL_CACHE[ckey] = (System.currentTimeMillis() + 10 * 60_000L) to detail
        return detail
    }

    /** 拉取并解析真实弹幕列表（兼容 247kan / zip0 / 标准 DPlayer 格式） */
    fun fetchDanmaku(danmakuUrl: String?): List<DanmakuItem> {
        if (danmakuUrl.isNullOrBlank()) return emptyList()
        return runCatching {
            val (code, body) = httpGetRaw(danmakuUrl)
            if (code != 200 || body.isBlank()) return emptyList()
            val list = mutableListOf<DanmakuItem>()
            val obj = JSONObject(body)
            val arr = obj.optJSONArray("data")
                ?: obj.optJSONArray("messages")
                ?: obj.optJSONArray("danmuku")
                ?: obj.optJSONArray("danmaku")
                ?: return emptyList()

            for (i in 0 until arr.length()) {
                val item = arr.opt(i)
                when (item) {
                    is JSONObject -> {
                        val txt = firstNonEmpty(
                            item.optString("text"),
                            item.optString("content"),
                            item.optString("message"),
                            item.optString("msg")
                        )
                        if (txt.isBlank()) continue
                        val tSec = item.optDouble("time", item.optDouble("t", -1.0))
                        val timeMs = if (tSec >= 0.0) (tSec * 1000.0).toLong() else (i * 2500L)
                        val colorInt = parseDanmakuColor(item.opt("color"))
                        list.add(DanmakuItem(timeMs, txt, colorInt))
                    }
                    is JSONArray -> {
                        // DPlayer 格式：[timeSec, mode, colorInt, author, text]
                        if (item.length() >= 5) {
                            val tSec = item.optDouble(0, 0.0)
                            val colorInt = parseDanmakuColor(item.opt(2))
                            val txt = item.optString(4).trim()
                            if (txt.isNotBlank()) {
                                list.add(DanmakuItem((tSec * 1000.0).toLong(), txt, colorInt))
                            }
                        }
                    }
                }
            }
            list.sortedBy { it.timeMs }
        }.getOrDefault(emptyList())
    }

    /** 极速优选最快源：单一直链源 0ms 免冗余探测直通 ExoPlayer，多源并发竞速且不让弹幕阻塞起播 */
    suspend fun selectFastestSource(detail: VodDetail, episodeIndex: Int = 0): Pair<ResolvedStream?, PlaybackCapabilities> =
        withContext(Dispatchers.IO) {
            val candidates = detail.sources.take(4).mapNotNull { sg ->
                val ep = sg.episodes.getOrNull(episodeIndex) ?: sg.episodes.firstOrNull() ?: return@mapNotNull null
                sg.name to ep
            }
            val maxEps = detail.sources.maxOfOrNull { it.episodes.size } ?: 0
            val hasDanmakuHint = !detail.danmakuUrl.isNullOrBlank()

            // P0 极速起播：只要排序第 0 条已是直连 .m3u8/.mp4（MacCMS/PPnix 等均已自动将直连线排第 0），
            // 直接 0ms 放行给 ExoPlayer 立即开播，砍掉 400~1200ms 冗余 Range 探测 RTT；断流自动由 onPlayerError 秒切备线！
            if (candidates.isNotEmpty() && DIRECT_MEDIA_RE.containsMatchIn(candidates[0].second.playUrl)) {
                val (srcName, ep) = candidates[0]
                val fastStream = ResolvedStream(
                    sourceName = srcName,
                    episode = ep,
                    streamUrl = ep.playUrl,
                    headers = headers,
                    qualities = emptyList(),
                    danmakuUrl = detail.danmakuUrl,
                    ttfbMs = 0L,
                    isValid = true
                )
                val caps = PlaybackCapabilities(
                    speed = true,
                    quality = false,
                    danmaku = hasDanmakuHint,
                    switchSource = detail.sources.size >= 2,
                    episodes = maxEps >= 2
                )
                return@withContext fastStream to caps
            }

            val results = coroutineScope {
                candidates.map { (srcName, ep) ->
                    async { resolveAndProbe(srcName, ep, detail.danmakuUrl) }
                }.awaitAll()
            }
            val best = results.filter { it.isValid }.minByOrNull { it.ttfbMs } ?: results.firstOrNull()
            val caps = PlaybackCapabilities(
                speed = true,
                quality = best != null && best.qualities.size >= 2,
                danmaku = hasDanmakuHint,
                switchSource = detail.sources.size >= 2,
                episodes = maxEps >= 2
            )
            best to caps
        }

    fun resolveAndProbe(sourceName: String, ep: EpisodeItem, danmakuUrl: String?): ResolvedStream {
        var streamUrl = ep.playUrl
        val qualities = mutableListOf<QualityOption>()
        val pr = schema.optJSONObject("playResolve")
        val apiTpl = pr?.optString("apiTemplate").orEmpty()

        // 搜剧AI 原生 HMAC-SHA256 票据直连解析（1080P 官方 ByteDance MP4 / 多备用 HLS 线路，无 Referer 防盗链冲突）
        if (streamUrl.startsWith("souju3://")) {
            val t0 = System.currentTimeMillis()
            val resolved = Souju3NativeClient.resolvePlayUrl(client, streamUrl)
            if (resolved != null && resolved.first.startsWith("http")) {
                val ttfb = (System.currentTimeMillis() - t0).coerceAtLeast(50L)
                return ResolvedStream(
                    sourceName = sourceName,
                    episode = ep,
                    streamUrl = resolved.first,
                    headers = emptyMap(),
                    qualities = resolved.second,
                    danmakuUrl = danmakuUrl,
                    ttfbMs = ttfb,
                    isValid = true
                )
            }
            return ResolvedStream(sourceName, ep, streamUrl, emptyMap(), qualities, danmakuUrl, 99999L, false)
        }

        if (apiTpl.isNotBlank() && !DIRECT_MEDIA_RE.containsMatchIn(streamUrl)) {
            runCatching {
                val apiUrl = apiTpl
                    .replace("{url}", URLEncoder.encode(ep.playUrl, "UTF-8"))
                    .replace("{route}", URLEncoder.encode(ep.route, "UTF-8"))
                    .replace("{epId}", URLEncoder.encode(ep.epId, "UTF-8"))
                val body = httpGetRaw(apiUrl).second
                val obj = JSONObject(body)
                val root = (getByPathObj(obj, pr?.optString("rootPath", "data").orEmpty()) as? JSONObject) ?: obj
                streamUrl = firstNonEmpty(root.optString("relayUrl"), root.optString("url"), root.optString("directUrl"), streamUrl)
                root.optJSONArray("qualities")?.let { qArr ->
                    for (i in 0 until qArr.length()) {
                        val q = qArr.optJSONObject(i) ?: continue
                        val qu = firstNonEmpty(q.optString("relayUrl"), q.optString("url"))
                        if (qu.isNotBlank()) {
                            qualities.add(QualityOption(firstNonEmpty(q.optString("name"), q.optString("resolution"), "默认"), qu))
                        }
                    }
                }
            }
        }

        // 通用两跳播放页解析：当 ep.playUrl 是网页播放页（如 /vodplay/123-1-1.html）而非直连流时，
        // 先极速 HTTP 提取 player_aaaa（支持 0/1/2 三种加密）或 .m3u8/.mp4 正则，失败再用隐藏 WebView 嗅探播放页真实流！
        if (apiTpl.isBlank() && streamUrl.startsWith("http") && !DIRECT_MEDIA_RE.containsMatchIn(streamUrl)) {
            val playPageUrl = streamUrl
            var extracted = ""
            runCatching {
                val (pCode, pBody) = httpGetRaw(playPageUrl)
                if (pCode in 200..299 && pBody.isNotBlank()) {
                    PLAYER_AAAA_RE.find(pBody)?.groupValues?.getOrNull(1)?.let { jsonStr ->
                        runCatching {
                            val p = JSONObject(jsonStr)
                            var rawU = p.optString("url")
                            when (p.optInt("encrypt", 0)) {
                                1 -> rawU = URLDecoder.decode(rawU, "UTF-8")
                                2 -> rawU = URLDecoder.decode(String(Base64.decode(rawU, Base64.DEFAULT)), "UTF-8")
                            }
                            if (rawU.startsWith("http") && DIRECT_MEDIA_RE.containsMatchIn(rawU)) {
                                extracted = rawU
                                AppDiagnosticLog.i(LogCategory.PLAY, siteId, "两跳播放页 player_aaaa 解流成功", detail = extracted.take(100))
                            }
                        }
                    }
                    if (extracted.isBlank()) {
                        M3U8_RE.find(pBody)?.value?.replace("\\/", "/")?.let { hit ->
                            extracted = hit
                            AppDiagnosticLog.i(LogCategory.PLAY, siteId, "两跳播放页正则提取 .m3u8 成功", detail = extracted.take(100))
                        }
                    }
                    // 海洋CMS (OceanCMS) 兼容：提取 var now="https://..."（可能是直链 .m3u8，也可能是第三方播放器页如 vv.jisuzyv.com/play/...）
                    if (extracted.isBlank()) {
                        val nowUrl = Regex("""var\s+now\s*=\s*['"](https?://[^'"]+)['"]""", RegexOption.IGNORE_CASE)
                            .find(pBody)?.groupValues?.getOrNull(1)?.replace("\\/", "/")?.trim().orEmpty()
                        if (nowUrl.startsWith("http")) {
                            if (DIRECT_MEDIA_RE.containsMatchIn(nowUrl)) {
                                extracted = nowUrl
                                AppDiagnosticLog.i(LogCategory.PLAY, siteId, "两跳播放页 OceanCMS var now 直出流", detail = extracted.take(100))
                            } else {
                                // 二级穿透第三方播放页：先尝试 HTTP 正则取 .m3u8，否则交给隐藏 WebView 嗅探该播放页
                                val (_, nowBody) = runCatching { httpGetRaw(nowUrl) }.getOrDefault(0 to "")
                                val m3 = M3U8_RE.find(nowBody)?.value?.replace("\\/", "/")
                                if (!m3.isNullOrBlank()) {
                                    extracted = m3
                                    AppDiagnosticLog.i(LogCategory.PLAY, siteId, "OceanCMS 播放器页正则提取 .m3u8 成功", detail = extracted.take(100))
                                } else if (appContext != null) {
                                    val cap = runBlocking { HiddenWebViewBridge.capture(appContext, nowUrl, timeoutMs = 9500L) }
                                    val sn = cap.capturedMediaUrls.firstOrNull { it.startsWith("http") }
                                    if (!sn.isNullOrBlank()) {
                                        extracted = sn
                                        AppDiagnosticLog.i(LogCategory.PLAY, siteId, "OceanCMS 播放器页 WebView 嗅探成功", detail = extracted.take(100))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (extracted.isBlank() && appContext != null) {
                val captured = runBlocking { HiddenWebViewBridge.capture(appContext, playPageUrl, timeoutMs = 9500L) }
                val sniffed = captured.capturedMediaUrls.firstOrNull { it.startsWith("http") }
                if (!sniffed.isNullOrBlank()) {
                    extracted = sniffed
                    AppDiagnosticLog.i(LogCategory.PLAY, siteId, "两跳播放页 WebView 嗅探成功", detail = extracted.take(100))
                } else {
                    AppDiagnosticLog.w(
                        LogCategory.PLAY,
                        siteId,
                        "两跳播放页未能解析出视频流",
                        detail = "playPageUrl=$playPageUrl capturedApis=${captured.capturedApis.size}",
                        faultType = "APP_PARSER"
                    )
                }
            }
            if (extracted.isNotBlank()) {
                streamUrl = extracted
            }
        }

        if (!streamUrl.startsWith("http")) {
            return ResolvedStream(sourceName, ep, streamUrl, headers, qualities, danmakuUrl, 99999L, false)
        }
        val t0 = System.currentTimeMillis()
        return runCatching {
            val rb = Request.Builder().url(streamUrl).header("Range", "bytes=0-2047")
            headers.forEach { (k, v) -> rb.header(k, v) }
            client.newCall(rb.build()).execute().use { resp ->
                val ttfb = System.currentTimeMillis() - t0
                val ct = resp.header("Content-Type").orEmpty().lowercase()
                val valid = resp.code in listOf(200, 206) && !ct.contains("text/html")
                ResolvedStream(sourceName, ep, streamUrl, headers, qualities, danmakuUrl, ttfb, valid)
            }
        }.getOrElse {
            ResolvedStream(sourceName, ep, streamUrl, headers, qualities, danmakuUrl, 99999L, false)
        }
    }

    private fun probeDanmaku(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return runCatching {
            val rb = Request.Builder().url(url)
            headers.forEach { (k, v) -> rb.header(k, v) }
            client.newCall(rb.build()).execute().use { it.code == 200 }
        }.getOrDefault(false)
    }

    private fun httpGetRaw(url: String): Pair<Int, String> {
        val rb = Request.Builder().url(url)
        headers.forEach { (k, v) -> rb.header(k, v) }
        client.newCall(rb.build()).execute().use { resp ->
            val rawBytes = resp.body?.bytes() ?: ByteArray(0)
            val ct = resp.header("Content-Type").orEmpty()
            val headProbe = String(rawBytes, 0, minOf(rawBytes.size, 1500), Charsets.ISO_8859_1).lowercase()
            val isGbk = ct.contains("gb", true) || headProbe.contains("charset=gb") || headProbe.contains("charset=\"gb")
            val text = if (isGbk) String(rawBytes, java.nio.charset.Charset.forName("GB18030")) else String(rawBytes, Charsets.UTF_8)
            return resp.code to text
        }
    }

    private fun resolveUrl(raw: String): String {
        if (raw.isBlank()) return ""
        if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) return raw
        return runCatching { URI.create("$baseUrl/").resolve(raw).toString() }.getOrDefault(raw)
    }

    companion object {
        private const val UA = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        private val M3U8_RE = Regex("""https?://[^"'\\\s<>]+\.m3u8[^"'\\\s<>]*""")
        private val PLAYER_AAAA_RE = Regex("""var\s+player_aaaa\s*=\s*(\{[\s\S]*?\})\s*</script>""")
        private val PPNIX_M3U8_ARR_RE = Regex("""m3u8\s*=\s*\[([^\]]+)\]""")
        private val DIRECT_MEDIA_RE = Regex("""\.(m3u8|mp4)(\?|$)""", RegexOption.IGNORE_CASE)
        private val BG_IMG_URL_RE = Regex("""url\(['"]?(https?://[^'")\s]+|/[^'")\s]+)['"]?\)""", RegexOption.IGNORE_CASE)
        private val HOME_CACHE = ConcurrentHashMap<String, Pair<Long, List<VodCard>>>()
        private val DETAIL_CACHE = ConcurrentHashMap<String, Pair<Long, VodDetail>>()
        private val MACCMS_CLASS_CACHE = ConcurrentHashMap<String, Map<String, String>>()
        private val CATEGORY_CACHE = ConcurrentHashMap<String, List<SiteCategory>>()

        fun getCachedCategories(siteId: String): List<SiteCategory> = CATEGORY_CACHE[siteId].orEmpty()

        /** P2 纯内存 0ms 查询（仅读 ConcurrentHashMap，严禁在主线程触碰磁盘 I/O；自动丢弃含乱码替换符的旧缓存） */
        fun getMemoryCachedHome(siteId: String, category: String): Pair<List<VodCard>, Boolean>? {
            val key = "$siteId:$category:p1"
            HOME_CACHE[key]?.let { (exp, list) ->
                if (list.isNotEmpty() && list.none { it.title.contains('\uFFFD') }) return list to (exp > System.currentTimeMillis())
            }
            return null
        }

        /** 读取内存或本地磁盘缓存（应在 Dispatchers.IO 调用磁盘路径） */
        fun getCachedHome(siteId: String, category: String, context: Context?): Pair<List<VodCard>, Boolean>? {
            getMemoryCachedHome(siteId, category)?.let { return it }
            if (context == null) return null
            val disk = readDiskHomeCache(context, siteId, category)
            if (disk.isNotEmpty()) {
                HOME_CACHE["$siteId:$category:p1"] = (System.currentTimeMillis() + 60_000L) to disk
                return disk to false
            }
            return null
        }

        private fun diskCacheFile(context: Context, siteId: String, category: String): File {
            val dir = File(context.cacheDir, "home_cache_v2").apply { if (!exists()) mkdirs() }
            val safeName = "${siteId}_${category}".replace(Regex("[^a-zA-Z0-9_\\u4e00-\\u9fa5-]"), "_")
            return File(dir, "$safeName.json")
        }

        private fun saveDiskHomeCache(context: Context, siteId: String, category: String, cards: List<VodCard>) {
            runCatching {
                val arr = JSONArray()
                cards.take(24).forEach { c ->
                    arr.put(JSONObject().apply {
                        put("id", c.id)
                        put("title", c.title)
                        put("poster", c.poster)
                        put("remarks", c.remarks)
                        put("detailUrl", c.detailUrl)
                        put("siteId", c.siteId)
                    })
                }
                diskCacheFile(context, siteId, category).writeText(arr.toString(), Charsets.UTF_8)
            }
        }

        private fun readDiskHomeCache(context: Context, siteId: String, category: String): List<VodCard> {
            return runCatching {
                val f = diskCacheFile(context, siteId, category)
                if (!f.exists()) return emptyList()
                val arr = JSONArray(f.readText(Charsets.UTF_8))
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    VodCard(
                        id = o.optString("id"),
                        title = o.optString("title"),
                        poster = o.optString("poster"),
                        remarks = o.optString("remarks"),
                        detailUrl = o.optString("detailUrl"),
                        siteId = o.optString("siteId").ifBlank { siteId }
                    )
                }
            }.getOrDefault(emptyList())
        }

        private val CATEGORY_KEYWORDS = mapOf(
            "电影" to listOf("电影", "动作片", "喜剧片", "科幻片", "恐怖片", "剧情片", "爱情片", "战争片", "纪录片", "悬疑片", "犯罪片", "灾难片", "惊悚片", "奇幻片", "movie", "film", "院线"),
            "电视剧" to listOf("电视剧", "剧集", "连续剧", "国产剧", "大陆剧", "内地剧", "韩剧", "韩国剧", "美剧", "欧美剧", "日剧", "日本剧", "港剧", "香港剧", "台剧", "台湾剧", "泰剧", "海外剧", "短剧", "drama"),
            "动漫" to listOf("动漫", "动画", "番剧", "国漫", "日漫", "二次元", "少儿", "anime", "cartoon"),
            "综艺" to listOf("综艺", "真人秀", "脱口秀", "晚会", "variety")
        )

        private val CATEGORY_EXCLUDES = mapOf(
            "电影" to listOf("动画", "动漫", "综艺", "伦理", "福利", "解说", "预告"),
            "电视剧" to listOf("动画", "动漫", "综艺", "伦理", "福利"),
            "动漫" to listOf("伦理", "福利"),
            "综艺" to listOf("伦理", "福利")
        )

        private fun parseDanmakuColor(raw: Any?): Int {
            if (raw == null) return 0xFFFFFFFF.toInt()
            return runCatching {
                when (raw) {
                    is Number -> (0xFF000000L or (raw.toLong() and 0xFFFFFFL)).toInt()
                    is String -> {
                        val s = raw.trim().removePrefix("#")
                        if (s.length == 6) (0xFF000000L or s.toLong(16)).toInt()
                        else 0xFFFFFFFF.toInt()
                    }
                    else -> 0xFFFFFFFF.toInt()
                }
            }.getOrDefault(0xFFFFFFFF.toInt())
        }

        private fun getByPathObj(data: Any?, path: String): Any? {
            if (path.isBlank() || data == null) return data
            var cur: Any? = data
            for (part in path.split(".")) {
                cur = when {
                    cur is JSONObject -> cur.opt(part)
                    cur is JSONArray && part.all { it.isDigit() } -> cur.opt(part.toInt())
                    else -> return null
                }
            }
            return cur
        }

        private fun getByPathStr(obj: JSONObject, path: String): String {
            val v = getByPathObj(obj, path)
            return if (v == null || v === JSONObject.NULL) "" else v.toString().trim()
        }

        private fun extractJsonArray(root: Any, path: String): JSONArray {
            if (path.isBlank()) return root as? JSONArray ?: JSONArray()
            if (path.contains(".*.")) {
                val (prefix, suffix) = path.split(".*.", limit = 2)
                val groups = getByPathObj(root, prefix) as? JSONArray ?: return JSONArray()
                val merged = JSONArray()
                for (i in 0 until groups.length()) {
                    val sub = getByPathObj(groups.opt(i), suffix) as? JSONArray ?: continue
                    for (j in 0 until sub.length()) merged.put(sub.opt(j))
                }
                return merged
            }
            return getByPathObj(root, path) as? JSONArray ?: JSONArray()
        }

        private fun firstNonEmpty(vararg vals: String): String =
            vals.firstOrNull { it.isNotBlank() && !it.equals("null", true) }?.trim().orEmpty()
    }
}
