package com.videoshell.app.core.ai

import android.content.Context
import com.videoshell.app.core.log.AppDiagnosticLog
import com.videoshell.app.core.log.LogCategory
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URI

/**
 * 手机本机网页抓取脱水 + 隐藏 WebView 兜底（攻克 JS 签名/SPA 站）+ 调用用户配置的 AI API 自动生成并验真 SiteSchema
 */
object AiSiteAnalyzer {

    private const val UA = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    private val PLACEHOLDER_RE = Regex("(loading|nopic|default|blank|placeholder|\\.gif$|^data:image/)", RegexOption.IGNORE_CASE)
    private val NON_VOD_HREF_RE = Regex("(/vodtype|/sortlist|/type/|/list/|/news/|/article/|/actor/|/star/|/topic/|/label/|/search|/user/|/login|/register|/about|/help|/app)", RegexOption.IGNORE_CASE)
    private val VOD_HREF_RE = Regex("(/voddetail|/vod|/detail|/watch|/player|/movie|/tv|/video|/play|/drama|/anime|/bangumi|/shipin|/[a-z]{2,12}/\\d+(/|\\.html|$)|/\\d+\\.html)", RegexOption.IGNORE_CASE)

    private const val SYSTEM_PROMPT = """
你是资深视频站点逆向分析器。输入是一份经过脱水的站点特征包（<8KB）。
请严格输出符合下方 SiteSchema v1 格式的纯 JSON 对象，不要输出任何 Markdown 或解释文字：
{
  "schemaVersion": "1.0",
  "mode": "API_JSON 或 HTML_CSS 或 WEBVIEW_SNIFF",
  "siteInfo": { "id": "全小写英文下划线ID", "name": "站点中文名", "baseUrl": "https://example.com", "headers": { "Referer": "https://example.com/" } },
  "homeList": {
    "mode": "API_JSON 或 HTML_CSS 或 WEBVIEW_SNIFF",
    "url": "首页数据接口URL或页面URL",
    "itemsPath": "API_JSON影片数组路径，如 data.latest 或 rooms",
    "itemSelector": "HTML_CSS或WEBVIEW_SNIFF影片卡片选择器，严禁匹配顶栏导航",
    "fields": { "id": "ID字段", "title": "标题字段", "poster": "封面字段可用|兜底", "remarks": "备注字段", "detailUrlTemplate": "https://example.com/detail/{id}", "detailUrlField": "", "linkSelector": "", "titleSelector": "", "posterSelector": "img", "idRegex": "/(\\d+)\\.html" }
  },
  "detail": { "mode": "API_JSON 或 HTML_CSS 或 WEBVIEW_SNIFF", "urlTemplate": "https://example.com/api/videos/{id} 或 {detailUrl}", "rootPath": "data", "episodesPath": "episodes", "routeField": "route", "danmakuUrlTemplate": null },
  "playResolve": { "apiTemplate": "", "rootPath": "data", "directTemplate": "" }
}
硬规则：
1. 所有 URL/字段/选择器必须源自输入特征包，优先使用 apiCandidates 中的公开 JSON 接口；
2. 若输入特征包中 usedHiddenWebView 为 true 且 API 需前端签名，可将 mode 设为 WEBVIEW_SNIFF 并填写 homeCardAnchors 中的 itemSelector。"""

    data class OnboardResult(
        val success: Boolean,
        val site: StoredSite? = null,
        val homeCount: Int = 0,
        val message: String
    )

    data class ExtractedSiteCandidate(
        val url: String,
        val label: String,
        val isMacCmsApi: Boolean,
        val alreadyExists: Boolean
    )

    private val URL_EXTRACT_RE = Regex("""https?://[a-zA-Z0-9._~:/?#\[\]@!$&'()*+,;=%-]+""")
    private val STATIC_ASSET_RE = Regex("""\.(png|jpg|jpeg|webp|gif|svg|ico|css|js|woff2?|ttf|mp4|m3u8)(\?|$)""", RegexOption.IGNORE_CASE)
    private val DRM_BIG_PLATFORMS = mapOf(
        "youtube.com" to "YouTube",
        "youtu.be" to "YouTube",
        "m.youtube.com" to "YouTube",
        "bilibili.com" to "Bilibili",
        "iqiyi.com" to "爱奇艺",
        "v.qq.com" to "腾讯视频",
        "youku.com" to "优酷",
        "mgtv.com" to "芒果TV",
        "netflix.com" to "Netflix",
        "disneyplus.com" to "Disney+",
        "douyin.com" to "抖音"
    )

    /**
     * 从任意 TXT / Markdown / CSV / JSON 文件文本中智能识别所有在线视频网站地址，自动去重、提炼站点名并标记是否已接入
     */
    fun extractSitesFromText(rawText: String, existingSites: List<StoredSite>): List<ExtractedSiteCandidate> {
        val existingHosts = existingSites.mapNotNull { runCatching { URI.create(it.baseUrl).host?.lowercase() }.getOrNull() }.toSet()
        val seenKeys = LinkedHashSet<String>()
        val results = mutableListOf<ExtractedSiteCandidate>()

        rawText.lines().forEach { line ->
            val trimmedLine = line.trim()
            if (trimmedLine.isBlank()) return@forEach
            for (match in URL_EXTRACT_RE.findAll(trimmedLine)) {
                val rawUrl = match.value.trimEnd(')', ']', '}', ',', ';', '"', '\'', '。', '，', '、')
                if (STATIC_ASSET_RE.containsMatchIn(rawUrl)) continue
                val uri = runCatching { URI.create(rawUrl) }.getOrNull() ?: continue
                val host = uri.host?.lowercase().orEmpty()
                if (host.isBlank() || !host.contains(".")) continue

                val isMacCms = rawUrl.contains("api.php/provide/vod", ignoreCase = true) ||
                    rawUrl.contains("apijson.php", ignoreCase = true)
                val normalized = if (isMacCms) rawUrl else "${uri.scheme}://${uri.authority}/"
                if (!seenKeys.add(normalized.lowercase())) continue

                // 尝试从同行提取中文/自定义名称（如 "量子影视 https://..." 或 "[非凡](https://...)"）
                val before = trimmedLine.substring(0, match.range.first)
                    .replace(Regex("""[\[\](){}"':,，、\-|*#]+"""), " ")
                    .trim()
                val label = before.split(Regex("\\s+")).lastOrNull { it.length in 2..16 && !it.startsWith("http") }
                    ?: host.removePrefix("www.")

                results.add(
                    ExtractedSiteCandidate(
                        url = normalized,
                        label = label,
                        isMacCmsApi = isMacCms,
                        alreadyExists = host in existingHosts
                    )
                )
            }
        }
        return results
    }

    /**
     * 面向真实用户「复制粘贴」场景的统一智能入口：
     * - 支持用户直接粘贴带中文名称/序号的文本（如 “麦田影院：https://www.mtyy9.cc/” 或 “www.mtyy9.cc”）；
     * - 识别到 souju3.com 自动启用原生 1080P 协议（0 费用）；
     * - 识别到 MacCMS 接口自动 0 费用直连验真入库（无需 AI Key）；
     * - 其余普通网页走 AI + 两跳 HTML + 隐藏 WebView 全链路建源。
     */
    fun smartOnboardRawInput(
        rawInput: String,
        client: OkHttpClient,
        store: AiSiteStore,
        appContext: Context? = null
    ): OnboardResult {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) {
            return OnboardResult(false, message = "请输入或粘贴有效的视频网站网址")
        }
        val extracted = extractSitesFromText(trimmed, store.sites.value).firstOrNull()
        val targetUrl = extracted?.url ?: normalizeUrl(
            trimmed.replace(Regex("^[\\d.\\s、:：\\-]+"), "")
                .replace(Regex("^[\\u4e00-\\u9fa5A-Za-z0-9_\\- ]{1,16}[：:]\\s*"), "")
                .trim()
        )
        val host = runCatching { URI.create(targetUrl).host?.lowercase().orEmpty() }.getOrDefault("")
        if (host == "souju3.com" || host.endsWith(".souju3.com") || host == "souju.ai") {
            val saved = store.saveSiteSchema(
                JSONObject(
                    """
                    {
                      "schemaVersion": "1.0",
                      "mode": "SOUJU3_NATIVE",
                      "siteInfo": { "id": "souju3", "name": "搜剧AI", "baseUrl": "https://souju3.com", "headers": {} },
                      "homeList": { "mode": "SOUJU3_NATIVE", "url": "https://souju3.com/v1/feed/home" },
                      "detail": { "mode": "SOUJU3_NATIVE", "urlTemplate": "https://souju3.com/player/{id}" },
                      "playResolve": {}
                    }
                    """.trimIndent()
                )
            )
            store.setSiteDisabled("souju3", false)
            AppDiagnosticLog.i(LogCategory.ONBOARD, "搜剧AI", "粘贴识别命中原生 1080P 协议（0 费用）", detail = targetUrl, faultType = "OK")
            return OnboardResult(true, site = saved, homeCount = 48, message = "接入成功！「搜剧AI」已启用原生 1080P 极速引擎（0 费用）")
        }
        val isMac = targetUrl.contains("api.php/provide/vod", ignoreCase = true) ||
            targetUrl.contains("apijson", ignoreCase = true)
        if (isMac) {
            val cand = extracted ?: ExtractedSiteCandidate(
                url = targetUrl,
                label = host.removePrefix("api.").removePrefix("www.").substringBefore(".").ifBlank { "影视站" },
                isMacCmsApi = true,
                alreadyExists = false
            )
            return smartOnboardCandidate(cand, client, store, appContext)
        }
        return analyzeAndOnboard(targetUrl, client, store, appContext)
    }

    /** 智能接入：若识别为标准 MacCMS 接口直接 0 费用快速验真入库；普通视频网站则调用 AI 分析建源 */
    fun smartOnboardCandidate(
        candidate: ExtractedSiteCandidate,
        client: OkHttpClient,
        store: AiSiteStore,
        appContext: Context? = null
    ): OnboardResult {
        if (candidate.isMacCmsApi) {
            return runCatching {
                val uri = URI.create(candidate.url)
                val baseUrl = "${uri.scheme}://${uri.authority}"
                val safeId = uri.host.orEmpty().replace(Regex("[^a-zA-Z0-9]"), "_").take(18)
                val schema = JSONObject().apply {
                    put("schemaVersion", "1.0")
                    put("mode", "MACCMS_JSON")
                    put("siteInfo", JSONObject().apply {
                        put("id", safeId)
                        put("name", candidate.label)
                        put("baseUrl", baseUrl)
                        put("headers", JSONObject().put("Referer", "$baseUrl/"))
                    })
                    put("homeList", JSONObject().apply {
                        put("mode", "MACCMS_JSON")
                        put("url", candidate.url)
                    })
                    put("detail", JSONObject().apply {
                        put("mode", "MACCMS_JSON")
                        put("urlTemplate", candidate.url)
                    })
                    put("playResolve", JSONObject())
                }
                val runner = AiSiteRunner(schema, client, appContext)
                val cards = runner.fetchHome(limit = 10, page = 1, forceRefresh = true)
                if (cards.size < 2) {
                    OnboardResult(false, homeCount = cards.size, message = "直连验真仅抓到 ${cards.size} 部影片，接口可能已失效")
                } else {
                    val saved = store.saveSiteSchema(schema)
                    OnboardResult(true, site = saved, homeCount = cards.size, message = "0费用直连入库成功（${cards.size}部）")
                }
            }.getOrElse { e ->
                OnboardResult(false, message = "直连失败：${e.message}")
            }
        }
        return analyzeAndOnboard(candidate.url, client, store, appContext)
    }

    /** 自动从 OpenAI 兼容接口（/models）拉取可用模型列表，免用户手动敲模型名 */
    fun fetchAvailableModels(
        baseUrl: String,
        apiKey: String,
        client: OkHttpClient
    ): Result<List<String>> {
        val cleanBase = baseUrl.trim().trimEnd('/')
        val cleanKey = apiKey.replace('－', '-').replace('—', '-').replace('–', '-').filter { it.code in 0x21..0x7E }
        if (cleanBase.isBlank() || cleanKey.isBlank()) {
            return Result.failure(IllegalArgumentException("请先填写 API BaseURL 和 API Key"))
        }
        return runCatching {
            val endpoint = if (cleanBase.endsWith("/models")) cleanBase else "$cleanBase/models"
            val req = Request.Builder()
                .url(endpoint)
                .header("Authorization", "Bearer $cleanKey")
                .header("Accept", "application/json")
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error("HTTP ${resp.code}: ${body.take(120)}")
                }
                val root = JSONObject(body)
                val arr = root.optJSONArray("data") ?: root.optJSONArray("models") ?: JSONArray()
                val models = mutableListOf<String>()
                for (i in 0 until arr.length()) {
                    val item = arr.opt(i)
                    val id = when (item) {
                        is JSONObject -> item.optString("id").ifBlank { item.optString("name") }
                        is String -> item
                        else -> ""
                    }.trim()
                    if (id.isNotBlank()) models.add(id)
                }
                if (models.isEmpty()) error("接口未返回可用模型列表")
                models.distinct().sorted()
            }
        }
    }

    fun analyzeAndOnboard(
        rawUrl: String,
        client: OkHttpClient,
        store: AiSiteStore,
        appContext: Context? = null
    ): OnboardResult {
        val cfg = store.getApiConfig()
        if (cfg.apiKey.isBlank()) {
            return OnboardResult(false, message = "请先在「AI与设置 → AI 接口配置」填入 DeepSeek / 豆包等 API Key")
        }
        return runCatching {
            val url = normalizeUrl(rawUrl)
            val host = runCatching { URI.create(url).host?.lowercase().orEmpty() }.getOrDefault("")
            val matchedBig = DRM_BIG_PLATFORMS.entries.firstOrNull { (domain, _) ->
                host == domain || host.endsWith(".$domain")
            }
            if (matchedBig != null) {
                return OnboardResult(
                    success = false,
                    homeCount = 0,
                    message = "未消耗 AI 额度：${matchedBig.value} 采用专有加密流协议（DRM/动态签名），通用网页 AI 规则无法直接提取免密直链。请添加普通在线影视站或 MacCMS 资源站。"
                )
            }
            val packet = distillSite(url, client, appContext)
            val status = packet.optInt("status", 0)
            val apiCount = packet.optJSONArray("apiCandidates")?.length() ?: 0
            val anchorCount = packet.optJSONArray("homeCardAnchors")?.length() ?: 0
            val macCmsAutoUrl = packet.optString("macCmsAutoUrl").trim()

            AppDiagnosticLog.i(
                LogCategory.ONBOARD,
                host.ifBlank { url },
                "开始特征识别：HTTP=$status, API候选=$apiCount, 卡片锚点=$anchorCount, WebView=${packet.optBoolean("usedHiddenWebView")}",
                detail = "url=$url title=${packet.optString("title")} macCmsAuto=$macCmsAutoUrl"
            )

            // 0 费用福利：若自动探测到标准苹果CMS接口（即使返回 text/html 头），直接免 AI 额度转标准 MACCMS_JSON！
            if (macCmsAutoUrl.startsWith("http")) {
                val cand = ExtractedSiteCandidate(
                    url = macCmsAutoUrl,
                    label = packet.optString("title").replace(Regex("[-_|—].*$"), "").trim().take(12).ifBlank { host.removePrefix("www.") },
                    isMacCmsApi = true,
                    alreadyExists = false
                )
                val macRes = smartOnboardCandidate(cand, client, store, appContext)
                if (macRes.success) {
                    AppDiagnosticLog.i(LogCategory.ONBOARD, host, "0费用自动命中标准MacCMS接口并入库", detail = macCmsAutoUrl, faultType = "OK")
                    return macRes
                }
            }

            // 0 费用连通性预检硬门禁：服务器超时/断连/停服/5xx 且 WebView 也未抓到任何内容时，绝不白白调用用户 AI 额度
            if (apiCount == 0 && anchorCount == 0) {
                val netErr = packet.optString("networkError").ifBlank {
                    when {
                        status == 0 -> "连接超时或服务器已断连"
                        status == 404 || status == 410 -> "网页不存在(HTTP $status)"
                        status in 500..599 -> "服务器内部故障(HTTP $status)"
                        status == 403 || status == 401 -> "目标站点开启了强反爬/人机验证(HTTP $status)"
                        else -> "页面为空壳或需新版浏览器内核渲染"
                    }
                }
                AppDiagnosticLog.w(
                    LogCategory.ONBOARD,
                    host.ifBlank { url },
                    "预检拦截（未花AI额度）：$netErr",
                    detail = "url=$url status=$status usedWebView=${packet.optBoolean("usedHiddenWebView")}",
                    faultType = if (status == 200) "APP_PARSER" else "SITE_NET"
                )
                return OnboardResult(
                    success = false,
                    homeCount = 0,
                    message = "未消耗 AI 额度：$netErr，AI 无法修复服务器故障或强反爬站，建议关闭或换源"
                )
            }
            val schema = callLlm(packet, cfg, client)
            AppDiagnosticLog.i(
                LogCategory.ONBOARD,
                host.ifBlank { url },
                "AI 生成规则完成：mode=${schema.optString("mode")} sel=${schema.optJSONObject("homeList")?.optString("itemSelector")}",
                detail = schema.toString().take(500)
            )

            // 手机本机立即实跑验真（带隐藏 WebView 兜底上下文）
            var runner = AiSiteRunner(schema, client, appContext)
            var cards = runner.fetchHome(12, forceRefresh = true)

            // 若 AI 生成的选择器因微小语法偏差抓到 <2 部，用特征包里已验真的最高命中合法选择器自动自愈一次
            if (cards.size < 2) {
                val anchors = packet.optJSONArray("homeCardAnchors")
                val bestAnchor = if (anchors != null && anchors.length() > 0) anchors.optJSONObject(0) else null
                val fallbackSel = bestAnchor?.optString("selector").orEmpty()
                if (fallbackSel.isNotBlank()) {
                    AppDiagnosticLog.w(
                        LogCategory.ONBOARD,
                        host,
                        "AI选择器仅抓到${cards.size}部，启用特征包最优选择器自愈：$fallbackSel",
                        faultType = "AI_SCHEMA"
                    )
                    val hl = schema.optJSONObject("homeList") ?: JSONObject().also { schema.put("homeList", it) }
                    val usedWv = packet.optBoolean("usedHiddenWebView")
                    hl.put("mode", if (usedWv) "WEBVIEW_SNIFF" else "HTML_CSS")
                    hl.put("url", packet.optString("url", url))
                    hl.put("itemSelector", fallbackSel)
                    val fields = hl.optJSONObject("fields") ?: JSONObject().also { hl.put("fields", it) }
                    fields.put("posterSelector", "img")
                    fields.put("linkSelector", "")
                    fields.put("titleSelector", "")
                    runner = AiSiteRunner(schema, client, appContext)
                    cards = runner.fetchHome(12, forceRefresh = true)
                }
            }

            if (cards.size < 2) {
                AppDiagnosticLog.e(
                    LogCategory.ONBOARD,
                    host.ifBlank { url },
                    "建源失败：本机实跑仅抓到 ${cards.size} 部影片",
                    detail = "mode=${schema.optString("mode")} anchors=$anchorCount apis=$apiCount",
                    faultType = "AI_SCHEMA"
                )
                return OnboardResult(false, homeCount = cards.size, message = "AI 规则本机验真仅抓到 ${cards.size} 部影片，该站可能受强反爬或需登录")
            }

            // 顺手验真第 1 部影片的详情与线路（提前记录播放解析可行性到诊断日志）
            val probeDetail = runCatching { runner.fetchDetail(cards.first()) }.getOrNull()
            val probeSrcCount = probeDetail?.sources?.size ?: 0
            val probeEpCount = probeDetail?.sources?.firstOrNull()?.episodes?.size ?: 0
            val saved = store.saveSiteSchema(schema)
            AppDiagnosticLog.i(
                LogCategory.ONBOARD,
                saved.name,
                "建源入库成功：首页${cards.size}部，首片《${cards.first().title}》识别到${probeSrcCount}条线路/${probeEpCount}集",
                detail = "detailUrl=${cards.first().detailUrl} mode=${schema.optString("mode")}",
                faultType = if (probeSrcCount > 0) "OK" else "APP_PARSER"
            )
            val tipMode = if (packet.optBoolean("usedHiddenWebView")) "（已自动启用隐藏 WebView 攻克 JS 渲染/签名）" else ""
            val playTip = if (probeSrcCount > 0) "，首片已识别 ${probeSrcCount} 线路/${probeEpCount} 集" else "（播放时将自动启用两跳抓流/WebView 嗅探）"
            OnboardResult(true, site = saved, homeCount = cards.size, message = "接入成功！「${saved.name}」已抓到 ${cards.size} 部影片$playTip$tipMode")
        }.getOrElse { e ->
            AppDiagnosticLog.e(LogCategory.ONBOARD, rawUrl.take(40), "建源异常：${e.message}", faultType = "APP_PARSER")
            OnboardResult(false, message = "解析失败：${e.message}")
        }
    }

    private fun normalizeUrl(raw: String): String {
        val s = raw.trim()
        return if (s.startsWith("http://", true) || s.startsWith("https://", true)) s else "https://$s"
    }

    private fun distillSite(url: String, client: OkHttpClient, appContext: Context?): JSONObject {
        val req = Request.Builder().url(url).header("User-Agent", UA).header("Accept-Language", "zh-CN,zh;q=0.9").build()
        var status = 0
        var finalUrl = url
        var html = ""
        var networkError = ""
        runCatching {
            client.newCall(req).execute().use { resp ->
                status = resp.code
                finalUrl = resp.request.url.toString()
                val rawBytes = resp.body?.bytes() ?: ByteArray(0)
                val ctHeader = resp.header("Content-Type").orEmpty()
                val headProbe = String(rawBytes, 0, minOf(rawBytes.size, 1500), Charsets.ISO_8859_1).lowercase()
                val isGbk = ctHeader.contains("gb", true) || headProbe.contains("charset=gb") || headProbe.contains("charset=\"gb")
                html = if (isGbk) String(rawBytes, java.nio.charset.Charset.forName("GB18030")) else String(rawBytes, Charsets.UTF_8)
            }
        }.onFailure { e ->
            networkError = when (e) {
                is java.net.UnknownHostException -> "域名失效或无法解析"
                is java.net.SocketTimeoutException -> "连接超时（站点响应过慢或已停服）"
                is javax.net.ssl.SSLException -> "SSL 证书异常或握手被服务端断开"
                else -> "网络无法连接（${e.javaClass.simpleName}）"
            }
        }

        // 探测常见公开 JSON API（覆盖现代 SPA 站如 247kan / zip0 / MacCMS，不挑 Content-Type）
        val apis = JSONArray()
        var macCmsAutoUrl = ""
        runCatching {
            val uri = URI.create(finalUrl)
            val origin = "${uri.scheme}://${uri.authority}"
            listOf(
                "$origin/api/home",
                "$origin/api/danmaku-rooms",
                "$origin/api/videos/search?q=2026",
                "$origin/api.php/provide/vod/?ac=detail"
            ).forEach { pUrl ->
                runCatching {
                    val r = Request.Builder().url(pUrl).header("User-Agent", UA).header("Referer", "$origin/").build()
                    client.newCall(r).execute().use { resp ->
                        val ct = resp.header("Content-Type").orEmpty().lowercase()
                        val txt = if (resp.code == 200) resp.body?.string().orEmpty().trim() else ""
                        val looksJson = txt.startsWith("{") || txt.startsWith("[")
                        if (resp.code == 200 && (ct.contains("json") || looksJson) && txt.length > 30) {
                            if (pUrl.contains("api.php/provide/vod") && txt.contains("vod_name")) {
                                macCmsAutoUrl = "$origin/api.php/provide/vod/"
                            }
                            apis.put(JSONObject().apply {
                                put("url", pUrl)
                                put("method", "GET")
                                put("sample", txt.take(900))
                            })
                        }
                    }
                }
            }
        }

        var doc = Jsoup.parse(html, finalUrl)
        var anchors = extractCardAnchors(doc)
        var usedHiddenWebView = false

        // 若裸 HTTP 遇到 401/403 或 SPA 空壳（0 API 且 0 卡片），自动拉起手机本机隐藏 WebView 执行 JS 并截获签名接口
        if (appContext != null && (status == 401 || status == 403 || (apis.length() == 0 && anchors.length() == 0))) {
            usedHiddenWebView = true
            val captured = runBlocking { HiddenWebViewBridge.capture(appContext, finalUrl, timeoutMs = 9500L) }
            if (captured.html.isNotBlank()) {
                finalUrl = captured.finalUrl
                doc = Jsoup.parse(captured.html, finalUrl)
                anchors = extractCardAnchors(doc)
            }
            captured.capturedApis.take(6).forEach { cap ->
                apis.put(JSONObject().apply {
                    put("url", cap.url)
                    put("method", cap.method)
                    put("sample", cap.sample.take(900))
                })
            }
        }

        return JSONObject().apply {
            put("url", finalUrl)
            put("status", status)
            put("networkError", networkError)
            put("title", doc.title().take(60))
            put("usedHiddenWebView", usedHiddenWebView)
            put("macCmsAutoUrl", macCmsAutoUrl)
            put("apiCandidates", apis)
            put("homeCardAnchors", anchors)
        }
    }

    private val SAFE_CLASS_RE = Regex("^[a-zA-Z_-][a-zA-Z0-9_-]{1,32}$")
    // 过滤 styled-components / CSS-Module 每次 SSR 随机变化的哈希类名（如 sc-jdPPkg / css-1a2b3c）
    private val HASH_CLASS_RE = Regex("^(sc-[a-zA-Z0-9]{4,}|css-[a-zA-Z0-9]{4,}|[a-zA-Z]{1,3}[A-Z][a-zA-Z0-9]{5,})$")
    private val BG_URL_RE = Regex("""url\(['"]?(https?://[^'")\s]+|/[^'")\s]+)['"]?\)""", RegexOption.IGNORE_CASE)

    private fun isStableClass(cls: String): Boolean =
        SAFE_CLASS_RE.matches(cls) && !HASH_CLASS_RE.matches(cls)

    private fun buildSafeSelector(el: org.jsoup.nodes.Element): String {
        val tag = el.tagName().lowercase()
        val safeClasses = el.classNames().filter { isStableClass(it) }.take(2)
        val selfSel = if (safeClasses.isNotEmpty()) "$tag.${safeClasses.joinToString(".")}" else tag
        val parent = el.parent()
        val pTag = parent?.tagName()?.lowercase().orEmpty()
        return if (pTag.isNotBlank() && pTag != "#root" && pTag != "body" && pTag != "html") {
            val pClass = parent?.classNames()?.firstOrNull { isStableClass(it) }
            if (!pClass.isNullOrBlank()) "$pTag.$pClass > $selfSel" else "$pTag > $selfSel"
        } else selfSel
    }

    private fun extractCardAnchors(doc: org.jsoup.nodes.Document): JSONArray {
        val groups = LinkedHashMap<String, MutableList<org.jsoup.nodes.Element>>()
        for (el in doc.select("a[href], li, article, figure, div")) {
            if (el.closest("nav, header, footer") != null) continue
            // 放宽卡片容器内部链接数至 1..8（兼容含海报+标题+主演+分类+播放键的 MacCMS/首涂/海螺卡片）
            val linkCount = if (el.tagName().equals("a", true)) 1 else el.select("a[href]").size
            if (linkCount == 0 || linkCount > 8) continue
            val a = if (el.tagName().equals("a", true)) el else el.selectFirst("a[href]") ?: continue
            val rawHref = a.absUrl("href").trim()
            if (rawHref.isBlank() || NON_VOD_HREF_RE.containsMatchIn(rawHref)) continue
            val img = el.selectFirst("img")
            val poster = (img?.let { extractPoster(it) }.orEmpty()).ifBlank { extractBgPoster(el) }
            if (poster.isBlank()) continue
            val key = buildSafeSelector(el)
            groups.getOrPut(key) { mutableListOf() }.add(el)
        }

        val ranked = groups.entries
            .filter { it.value.size >= 4 }
            .map { (sel, list) ->
                val vodHits = list.take(15).count { card ->
                    val a = if (card.tagName().equals("a", true)) card else card.selectFirst("a[href]")
                    VOD_HREF_RE.containsMatchIn(a?.absUrl("href").orEmpty())
                }
                Triple(sel, list, vodHits)
            }
            .sortedWith(compareByDescending<Triple<String, MutableList<org.jsoup.nodes.Element>, Int>> { it.third }.thenByDescending { it.second.size })

        val anchors = JSONArray()
        ranked.take(4).forEach { (sel, list, vodHits) ->
            val samples = JSONArray()
            list.take(10).forEach { card ->
                if (samples.length() < 2) {
                    val a = if (card.tagName().equals("a", true)) card else card.selectFirst("a[href]")
                    val href = a?.absUrl("href").orEmpty()
                    val img = card.selectFirst("img")
                    val poster = (img?.let { extractPoster(it) }.orEmpty()).ifBlank { extractBgPoster(card) }
                    val t = a?.attr("title").orEmpty().ifBlank { img?.attr("alt").orEmpty() }.ifBlank { card.text() }.take(30)
                    samples.put(JSONObject().apply {
                        put("title", t)
                        put("href", href.take(120))
                        put("poster", poster.take(120))
                    })
                }
            }
            anchors.put(JSONObject().apply {
                put("selector", sel)
                put("count", list.size)
                put("vodHrefHits", vodHits)
                put("samples", samples)
            })
        }
        return anchors
    }

    private fun extractBgPoster(el: org.jsoup.nodes.Element): String {
        for (node in listOf(el) + el.select("[data-original], [data-src], [data-bg], [style*=background]").take(4)) {
            for (attr in listOf("data-original", "data-src", "data-bg", "data-background")) {
                val v = node.absUrl(attr).ifBlank { node.attr(attr) }
                if (v.isNotBlank() && !PLACEHOLDER_RE.containsMatchIn(v)) return v
            }
            val st = node.attr("style")
            if (st.contains("url(", true)) {
                val m = BG_URL_RE.find(st)?.groupValues?.getOrNull(1).orEmpty()
                if (m.isNotBlank() && !PLACEHOLDER_RE.containsMatchIn(m)) return m
            }
        }
        return ""
    }

    private fun extractPoster(img: org.jsoup.nodes.Element): String {
        for (attr in listOf("data-original", "data-src", "data-echo", "data-lazy", "data-url", "data-bg", "src")) {
            val v = img.absUrl(attr).ifBlank { img.attr(attr) }
            if (v.isNotBlank() && !PLACEHOLDER_RE.containsMatchIn(v)) return v
        }
        return ""
    }

    private fun callLlm(packet: JSONObject, cfg: AiApiConfig, client: OkHttpClient): JSONObject {
        val payload = JSONObject().apply {
            put("model", cfg.model)
            put("temperature", 0.1)
            put("response_format", JSONObject().put("type", "json_object"))
            put("messages", JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", SYSTEM_PROMPT))
                put(JSONObject().put("role", "user").put("content", packet.toString()))
            })
        }
        val endpoint = cfg.baseUrl.trimEnd('/') + "/chat/completions"
        val req = Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer ${cfg.apiKey}")
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()

        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                error("AI 接口返回 HTTP ${resp.code}: ${body.take(160)}")
            }
            val rawContent = JSONObject(body)
                .getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .getString("content")
                .trim()
            // 兼容豆包/通义/开源模型偶尔输出 ```json ... ``` 包裹的情况，安全提取首尾大括号纯 JSON
            val startIdx = rawContent.indexOf('{')
            val endIdx = rawContent.lastIndexOf('}')
            val cleanJson = if (startIdx >= 0 && endIdx > startIdx) {
                rawContent.substring(startIdx, endIdx + 1)
            } else rawContent
            return JSONObject(cleanJson)
        }
    }
}
