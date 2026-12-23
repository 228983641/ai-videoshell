package com.videoshell.app.core.ai

/**
 * 跨站换源/自动秒切 严格同名校验器：
 * 杜绝“搜不到或模糊搜索返回毫不相干影片时，跨站切到另一部片子”的严重 Bug。
 */
object CrossSiteTitleMatcher {

    private val BRACKET_NOISE_RE = Regex("([【\\[(（][^】\\])）]{1,18}[】\\])）])")
    private val EXTRA_TAG_RE = Regex(
        "(解说|预告|花絮|彩蛋|特辑|幕后|番外|合集|盘点|剪辑|抢先看|先导片|发布会|采访|MV|OST)",
        RegexOption.IGNORE_CASE
    )
    private val QUALITY_NOISE_RE = Regex(
        "(1080p|720p|4k|2160p|hd|tc|ts|bd|uhd|hdr|web-?dl|dvd|国语|粤语|中字|双语|中英双字|蓝光|高清|超清|抢先版|完整版|未删减版|导演剪辑版|加长版|修复版|重制版|全集)$",
        RegexOption.IGNORE_CASE
    )
    private val SEASON_CN_RE = Regex("第\\s*([一二三四五六七八九十百\\d]+)\\s*[季部辑]")
    private val SEASON_EN_RE = Regex("(?:season|s)\\s*0?(\\d{1,2})\\b", RegexOption.IGNORE_CASE)
    private val PUNCT_SPACE_RE = Regex("[\\s\\p{P}\\p{S}]+")

    private val CN_NUM_MAP = mapOf(
        "一" to 1, "二" to 2, "两" to 2, "三" to 3, "四" to 4, "五" to 5,
        "六" to 6, "七" to 7, "八" to 8, "九" to 9, "十" to 10,
        "十一" to 11, "十二" to 12, "十三" to 13, "十四" to 14, "十五" to 15
    )

    private data class ParsedTitle(
        val core: String,
        val season: Int?,
        val isExtra: Boolean
    )

    /** 构造干净的跨站搜索词（去掉括号标签、画质后缀，避免污染站内搜索） */
    fun buildSearchKeyword(rawTitle: String): String {
        val cleaned = rawTitle
            .replace(BRACKET_NOISE_RE, " ")
            .replace(QUALITY_NOISE_RE, "")
            .replace(Regex("\\s+"), " ")
            .trim()
        return (cleaned.ifBlank { rawTitle.trim() }).take(20)
    }

    /**
     * 计算候选影片与目标影片的“同一部片”匹配分（0..100）：
     * - 100：核心片名完全一致 + 季数完全一致 + 非解说/预告错配
     * - 90 ：仅在无季数冲突下存在副标题包含且长度比 >= 0.85
     * - 0  ：不同影片 / 季数不一致 / 正片撞解说预告 / 搜索站返回无关热榜兜底
     */
    fun matchScore(targetTitle: String, candidateTitle: String): Int {
        val t = parse(targetTitle)
        val c = parse(candidateTitle)
        if (t.core.isBlank() || c.core.isBlank()) return 0

        // 1. 正片绝不匹配解说/预告/花絮/特辑
        if (t.isExtra != c.isExtra) return 0

        // 2. 季数强校验：如“庆余年第二季”绝不匹配“庆余年(第一季)”或“庆余年第三季”
        if (t.season != null || c.season != null) {
            val ts = t.season ?: 1
            val cs = c.season ?: 1
            if (ts != cs) return 0
        }

        // 3. 核心规范名精确一致
        if (t.core == c.core) return 100

        // 4. 严格副标题容差（例如一方带年份/简短副标），长度比需 >= 0.85 且至少 4 字符
        val shorter = minOf(t.core.length, c.core.length)
        val longer = maxOf(t.core.length, c.core.length)
        if (shorter >= 4 && shorter.toFloat() / longer >= 0.85f) {
            if (t.core.startsWith(c.core) || c.core.startsWith(t.core)) {
                return 90
            }
        }
        return 0
    }

    /**
     * 从某个站点的搜索结果中挑选最匹配的一部影片：
     * @param strictAutoFailover true = 自动跨站秒切（必须 100 分完全同名，宁可不切也绝不切错片）；
     *                           false = 手动换源列表（允许 >= 90 分高置信度匹配）
     */
    fun pickBestMatch(
        targetTitle: String,
        candidates: List<VodCard>,
        strictAutoFailover: Boolean
    ): VodCard? {
        val threshold = if (strictAutoFailover) 100 else 90
        return candidates
            .map { card -> card to matchScore(targetTitle, card.title) }
            .filter { (_, score) -> score >= threshold }
            .maxByOrNull { (_, score) -> score }
            ?.first
    }

    /** 手动跨站换源列表过滤与排序（只保留 >= 90 分同名片，按匹配度降序） */
    fun filterMatches(targetTitle: String, candidates: List<VodCard>): List<VodCard> {
        return candidates
            .map { card -> card to matchScore(targetTitle, card.title) }
            .filter { (_, score) -> score >= 90 }
            .sortedByDescending { (_, score) -> score }
            .map { it.first }
    }

    private fun parse(raw: String): ParsedTitle {
        val isExtra = EXTRA_TAG_RE.containsMatchIn(raw)
        var s = raw.trim()
        var season: Int? = null

        // 提取季数
        SEASON_CN_RE.find(s)?.let { m ->
            val token = m.groupValues[1]
            season = token.toIntOrNull() ?: CN_NUM_MAP[token]
            s = s.removeRange(m.range)
        }
        if (season == null) {
            SEASON_EN_RE.find(s)?.let { m ->
                season = m.groupValues[1].toIntOrNull()
                s = s.removeRange(m.range)
            }
        }

        // 剥离括号内版本/年份/解说标签与尾部画质词
        s = s.replace(BRACKET_NOISE_RE, "")
        var prev: String
        do {
            prev = s
            s = s.trim().replace(QUALITY_NOISE_RE, "").trim()
        } while (s != prev)

        // 统一繁简常见字差异并去除所有标点空白
        val core = normalizeVariants(s)
            .replace(PUNCT_SPACE_RE, "")
            .lowercase()
        return ParsedTitle(core = core, season = season, isExtra = isExtra)
    }

    private fun normalizeVariants(input: String): String {
        // 常见影视片名繁简/罗马数字统一（极轻量零依赖）
        return input
            .replace("Ⅱ", "2")
            .replace("Ⅲ", "3")
            .replace("Ⅳ", "4")
            .replace("Ⅴ", "5")
            .replace("傳", "传")
            .replace("記", "记")
            .replace("戰", "战")
            .replace("龍", "龙")
            .replace("國", "国")
            .replace("愛", "爱")
            .replace("風", "风")
            .replace("雲", "云")
            .replace("劍", "剑")
            .replace("俠", "侠")
            .replace("夢", "梦")
            .replace("開", "开")
            .replace("關", "关")
            .replace("無", "无")
            .replace("與", "与")
            .replace("雙", "双")
            .replace("萬", "万")
            .replace("東", "东")
            .replace("車", "车")
            .replace("馬", "马")
            .replace("魚", "鱼")
            .replace("鳥", "鸟")
            .replace("齊", "齐")
            .replace("齋", "斋")
    }
}
