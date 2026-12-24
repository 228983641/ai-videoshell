package com.videoshell.app.core.ai

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class AiApiConfig(
    val baseUrl: String = "https://api.deepseek.com/v1",
    val apiKey: String = "",
    val model: String = "deepseek-chat"
)

data class StoredSite(
    val id: String,
    val name: String,
    val baseUrl: String,
    val schema: JSONObject
)

data class SkipConfig(
    val introSec: Int = 0,
    val outroSec: Int = 0,
    val lastEpIdx: Int = 0
)

data class DanmakuSettings(
    val fontScale: Float = 1.0f,
    val alpha: Float = 0.9f,
    val scrollDurationMs: Long = 7500L,
    val areaRatio: Float = 0.58f
)

data class SiteSpeedResult(
    val latencyMs: Long,
    val available: Boolean,
    val videoStartupMs: Long = 0L,
    val streamMbps: Float = 0f,
    val isVideoMeasured: Boolean = false,
    val failReason: String = "",
    val failStreak: Int = 0,
    val playSuccessCount: Int = 0,
    val playFailCount: Int = 0,
    val consecutivePlayFails: Int = 0,
    /** 水印纯净度状态：0=未检测，1=纯净无广（加权优先），2=含赌博/直播硬水印（降权沉底） */
    val watermarkState: Int = 0,
    val watermarkNote: String = ""
) {
    /** 拉普拉斯平滑真实可播率（0..1，防冷启动误伤；放5个全挂跌至 0.28，放1个成1个保持 1.0） */
    val reliability: Float
        get() = (playSuccessCount + 2f) / (playSuccessCount + playFailCount + 2f)

    /** 真实播放成功率百分比（仅在有播放记录时用于展示） */
    val playSuccessRatePct: Int
        get() {
            val total = playSuccessCount + playFailCount
            return if (total <= 0) 100 else ((playSuccessCount * 100f) / total).toInt().coerceIn(0, 100)
        }

    /** 综合权重排序分（越低越优排越前）：加载速度 × 可播率权重 × 水印纯净度权重（纯净加权优先、含赌博/直播水印自动降权沉底） */
    val sortScore: Long
        get() = when {
            !available -> 999_999L
            else -> {
                val baseMs = when {
                    isVideoMeasured && videoStartupMs > 0L -> videoStartupMs
                    else -> latencyMs + 50_000L
                }
                val rel = reliability.coerceIn(0.15f, 1.0f)
                val relWeighted = (baseMs / (rel * rel)).toLong()
                val wmAdjusted = when (watermarkState) {
                    1 -> (relWeighted * 0.72f).toLong().coerceAtLeast(50L) // 纯净无广加权优先
                    2 -> (relWeighted * 2.8f).toLong() + 8_000L            // 含棋牌/直播硬水印重罚沉底
                    else -> relWeighted
                }
                wmAdjusted + consecutivePlayFails * 5_000L
            }
        }
}

/**
 * 纯单机本地配置、AI 站点规则仓库、跳过片头尾记忆、弹幕偏好、无痕/DoH 开关与备份恢复
 */
class AiSiteStore(context: Context) {

    private val prefs = context.getSharedPreferences("ai_vod_prefs", Context.MODE_PRIVATE)
    private val sitesDir = File(context.filesDir, "ai_sites").apply { if (!exists()) mkdirs() }

    private val speedLock = Any()

    private val _sites = MutableStateFlow<List<StoredSite>>(emptyList())
    val sites: StateFlow<List<StoredSite>> = _sites.asStateFlow()

    private val _disabledSiteIds = MutableStateFlow<Set<String>>(emptySet())
    val disabledSiteIds: StateFlow<Set<String>> = _disabledSiteIds.asStateFlow()

    private val _siteSpeeds = MutableStateFlow<Map<String, SiteSpeedResult>>(emptyMap())
    val siteSpeeds: StateFlow<Map<String, SiteSpeedResult>> = _siteSpeeds.asStateFlow()

    private val _testingSpeed = MutableStateFlow(false)
    val testingSpeed: StateFlow<Boolean> = _testingSpeed.asStateFlow()

    private val _danmakuSettings = MutableStateFlow(loadDanmakuSettings())
    val danmakuSettings: StateFlow<DanmakuSettings> = _danmakuSettings.asStateFlow()

    private val _incognitoMode = MutableStateFlow(prefs.getBoolean("incognito_mode", false))
    val incognitoMode: StateFlow<Boolean> = _incognitoMode.asStateFlow()

    private val _dohEnabled = MutableStateFlow(prefs.getBoolean("doh_enabled_v2", false))
    val dohEnabled: StateFlow<Boolean> = _dohEnabled.asStateFlow()

    private val _autoSkipIntroOutro = MutableStateFlow(prefs.getBoolean("auto_skip_intro_outro", true))
    val autoSkipIntroOutro: StateFlow<Boolean> = _autoSkipIntroOutro.asStateFlow()

    private val _watermarkOcrEnabled = MutableStateFlow(prefs.getBoolean("watermark_ocr_enabled", true))
    val watermarkOcrEnabled: StateFlow<Boolean> = _watermarkOcrEnabled.asStateFlow()

    private val _watermarkKeywords = MutableStateFlow(loadWatermarkKeywords())
    val watermarkKeywords: StateFlow<List<String>> = _watermarkKeywords.asStateFlow()

    private fun loadWatermarkKeywords(): List<String> {
        val raw = prefs.getString("watermark_ocr_keywords_v1", null) ?: return DEFAULT_WATERMARK_KEYWORDS
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf { w -> w.isNotBlank() } }
        }.getOrElse { DEFAULT_WATERMARK_KEYWORDS }
    }

    private fun saveWatermarkKeywords(list: List<String>) {
        val deduped = list.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val arr = JSONArray()
        deduped.forEach { arr.put(it) }
        prefs.edit().putString("watermark_ocr_keywords_v1", arr.toString()).apply()
        _watermarkKeywords.value = deduped
    }

    /** 批量添加自定义广告水印识别词（支持逗号、顿号、分号、换行一次添加多个） */
    fun addWatermarkKeywords(rawInput: String): Int {
        val incoming = rawInput
            .split(Regex("[,，、;；\\n\\r]+"))
            .map { it.trim() }
            .filter { it.length >= 2 }
        if (incoming.isEmpty()) return 0
        val current = _watermarkKeywords.value
        val added = incoming.filter { kw -> current.none { it.equals(kw, ignoreCase = true) } }
        if (added.isNotEmpty()) {
            saveWatermarkKeywords(added + current)
        }
        return added.size
    }

    fun removeWatermarkKeyword(word: String) {
        saveWatermarkKeywords(_watermarkKeywords.value.filterNot { it.equals(word, ignoreCase = true) })
    }

    fun resetWatermarkKeywords() {
        saveWatermarkKeywords(DEFAULT_WATERMARK_KEYWORDS)
    }

    init {
        ensureAllDiscoveredSitesImported()
        loadDisabledSites()
        migrateSouju3NativeOnce()
        reloadSites()
        loadPersistedSpeeds()
    }

    /** 升级到搜剧AI原生 HMAC-SHA256 引擎后，自动解除旧版 WebView 失败导致的禁用状态并刷新规则 */
    private fun migrateSouju3NativeOnce() {
        if (!prefs.getBoolean("souju3_native_migrated_v1", false)) {
            saveSiteSchema(JSONObject(SAMPLE_SOUJU3))
            setSiteDisabled("souju3", false)
            prefs.edit()
                .putBoolean("souju3_native_migrated_v1", true)
                .putInt("play_cfail_souju3", 0)
                .putInt("vspeed_streak_souju3", 0)
                .remove("vspeed_reason_souju3")
                .apply()
        }
        // 自动增量导入全网新挖掘并穿透 TS 验真的 14 个新站（总计 36 站），不覆盖用户自定义站点
        if (!prefs.getBoolean("discovered_sites_v36_migrated", false)) {
            VERIFIED_MACCMS_SITES.forEach { (id, name, apiUrl) ->
                val f = File(sitesDir, "$id.json")
                if (!f.exists()) {
                    f.writeText(buildMacCmsSchema(id, name, apiUrl).toString(2), Charsets.UTF_8)
                }
            }
            prefs.edit().putBoolean("discovered_sites_v36_migrated", true).apply()
        }
        // v3.3.2 修复测速 3 大误杀 Bug 后，自动解禁此前被误判为「视频分片不可达」的站点并清空过期流缓存重新测速
        if (!prefs.getBoolean("v332_unban_false_positives", false)) {
            val disabledCopy = _disabledSiteIds.value.toList()
            val editor = prefs.edit()
            disabledCopy.forEach { sid ->
                val reason = prefs.getString("vspeed_reason_$sid", "").orEmpty()
                if (reason.contains("分片不可达") || sid in setOf("zdzy", "okzy", "zy360", "ffzy2", "ffzy3", "snzy", "sdzy", "souju3")) {
                    setSiteDisabled(sid, false)
                    editor.remove("last_stream_$sid")
                        .putInt("vspeed_streak_$sid", 0)
                        .remove("vspeed_reason_$sid")
                }
            }
            editor.putLong("last_video_bench_at", 0L)
                .putBoolean("v332_unban_false_positives", true)
                .apply()
        }
    }

    private fun loadDisabledSites() {
        val raw = prefs.getString("disabled_sites", "").orEmpty()
        _disabledSiteIds.value = raw.split(",").filter { it.isNotBlank() }.toSet()
    }

    fun setSiteDisabled(siteId: String, disabled: Boolean, reason: String = "") {
        synchronized(speedLock) {
            val next = _disabledSiteIds.value.toMutableSet()
            if (disabled) next.add(siteId) else next.remove(siteId)
            _disabledSiteIds.value = next
            prefs.edit().putString("disabled_sites", next.joinToString(",")).apply()
            if (!disabled) {
                prefs.edit().putInt("vspeed_streak_$siteId", 0).remove("vspeed_reason_$siteId").apply()
            } else if (reason.isNotBlank()) {
                prefs.edit().putString("vspeed_reason_$siteId", reason).apply()
            }
        }
    }

    private fun loadPersistedSpeeds() {
        val snapRaw = prefs.getString("site_speeds_snapshot_v1", null)
        val map = mutableMapOf<String, SiteSpeedResult>()
        if (!snapRaw.isNullOrBlank()) {
            runCatching {
                val root = JSONObject(snapRaw)
                val keys = root.keys()
                while (keys.hasNext()) {
                    val id = keys.next()
                    val o = root.optJSONObject(id) ?: continue
                    map[id] = SiteSpeedResult(
                        latencyMs = o.optLong("l", 1L).coerceAtLeast(1L),
                        available = o.optBoolean("a", true),
                        videoStartupMs = o.optLong("v", 0L),
                        streamMbps = o.optDouble("m", 0.0).toFloat(),
                        isVideoMeasured = o.optBoolean("iv", false),
                        failReason = o.optString("fr", ""),
                        failStreak = o.optInt("fs", 0),
                        playSuccessCount = o.optInt("po", 0),
                        playFailCount = o.optInt("pf", 0),
                        consecutivePlayFails = o.optInt("pc", 0),
                        watermarkState = o.optInt("ws", 0),
                        watermarkNote = o.optString("wn", "")
                    )
                }
            }
        }
        if (map.isEmpty()) {
            _sites.value.forEach { s ->
                val vMs = prefs.getLong("vspeed_ms_${s.id}", 0L)
                val mbps = prefs.getFloat("vspeed_mbps_${s.id}", 0f)
                val ok = prefs.getBoolean("vspeed_ok_${s.id}", true)
                val isVid = prefs.getBoolean("vspeed_isvid_${s.id}", vMs > 0L)
                val reason = prefs.getString("vspeed_reason_${s.id}", "").orEmpty()
                val streak = prefs.getInt("vspeed_streak_${s.id}", 0)
                val pOk = prefs.getInt("play_ok_${s.id}", 0)
                val pFail = prefs.getInt("play_fail_${s.id}", 0)
                val pConsecFail = prefs.getInt("play_cfail_${s.id}", 0)
                val wmState = prefs.getInt("wm_state_${s.id}", 0)
                val wmNote = prefs.getString("wm_note_${s.id}", "").orEmpty()
                if (vMs > 0L || !ok || pOk > 0 || pFail > 0 || wmState > 0) {
                    map[s.id] = SiteSpeedResult(
                        latencyMs = vMs.coerceAtLeast(1L),
                        available = ok,
                        videoStartupMs = if (isVid) vMs else 0L,
                        streamMbps = mbps,
                        isVideoMeasured = isVid,
                        failReason = reason,
                        failStreak = streak,
                        playSuccessCount = pOk,
                        playFailCount = pFail,
                        consecutivePlayFails = pConsecFail,
                        watermarkState = wmState,
                        watermarkNote = wmNote
                    )
                }
            }
            if (map.isNotEmpty()) saveSpeedsSnapshot(map)
        }
        if (map.isNotEmpty()) {
            _siteSpeeds.value = map
            resortByCurrentSpeeds()
        }
    }

    /** S2 单键紧凑快照持久化：冷启 1 次读取替代 360 次 SharedPreferences 查找 */
    private fun saveSpeedsSnapshot(map: Map<String, SiteSpeedResult>) {
        runCatching {
            val root = JSONObject()
            map.forEach { (id, r) ->
                root.put(id, JSONObject().apply {
                    put("l", r.latencyMs)
                    put("a", r.available)
                    put("v", r.videoStartupMs)
                    put("m", r.streamMbps.toDouble())
                    put("iv", r.isVideoMeasured)
                    if (r.failReason.isNotBlank()) put("fr", r.failReason)
                    if (r.failStreak > 0) put("fs", r.failStreak)
                    if (r.playSuccessCount > 0) put("po", r.playSuccessCount)
                    if (r.playFailCount > 0) put("pf", r.playFailCount)
                    if (r.consecutivePlayFails > 0) put("pc", r.consecutivePlayFails)
                    if (r.watermarkState > 0) put("ws", r.watermarkState)
                    if (r.watermarkNote.isNotBlank()) put("wn", r.watermarkNote)
                })
            }
            prefs.edit().putString("site_speeds_snapshot_v1", root.toString()).apply()
        }
    }

    /** 每次真实起播视频后自动记录成功战绩 + 首帧起播耗时（ms），提升权重并按「可播权重 × 加载速度」重排 */
    fun recordRealVideoStartup(siteId: String, startupMs: Long, streamUrl: String) {
        if (startupMs <= 0L) return
        val prev = _siteSpeeds.value[siteId]
        val smoothedMs = if (prev != null && prev.isVideoMeasured && prev.videoStartupMs > 0L) {
            (prev.videoStartupMs * 0.4 + startupMs * 0.6).toLong()
        } else startupMs
        val nextOk = (prev?.playSuccessCount ?: prefs.getInt("play_ok_$siteId", 0)) + 1
        val curFail = prev?.playFailCount ?: prefs.getInt("play_fail_$siteId", 0)

        prefs.edit()
            .putLong("vspeed_ms_$siteId", smoothedMs)
            .putBoolean("vspeed_ok_$siteId", true)
            .putBoolean("vspeed_isvid_$siteId", true)
            .putInt("play_ok_$siteId", nextOk)
            .putInt("play_cfail_$siteId", 0)
            .apply {
                if (streamUrl.startsWith("http")) putString("last_stream_$siteId", streamUrl)
            }
            .apply()

        synchronized(speedLock) {
            val updated = _siteSpeeds.value.toMutableMap()
            updated[siteId] = SiteSpeedResult(
                latencyMs = prev?.latencyMs ?: smoothedMs,
                available = true,
                videoStartupMs = smoothedMs,
                streamMbps = prev?.streamMbps ?: 0f,
                isVideoMeasured = true,
                playSuccessCount = nextOk,
                playFailCount = curFail,
                consecutivePlayFails = 0,
                watermarkState = prev?.watermarkState ?: prefs.getInt("wm_state_$siteId", 0),
                watermarkNote = prev?.watermarkNote ?: prefs.getString("wm_note_$siteId", "").orEmpty()
            )
            _siteSpeeds.value = updated
            resortByCurrentSpeeds()
        }
    }

    /** 记录端侧 OCR 画面水印检测结果：含棋牌/直播广告水印自动备注并降权，纯净无广则加权提升排名 */
    fun recordWatermarkAudit(siteId: String, hasAd: Boolean, matchedTag: String = "") {
        val prev = _siteSpeeds.value[siteId]
        val newState = if (hasAd) 2 else 1
        val newNote = if (hasAd) "含${matchedTag.ifBlank { "广告" }}水印" else "纯净无广"
        // 若曾确认为含广告水印，除非用户手动清空，不被单次干净帧轻易洗白
        val prevState = prev?.watermarkState ?: prefs.getInt("wm_state_$siteId", 0)
        if (prevState == 2 && !hasAd) return

        prefs.edit()
            .putInt("wm_state_$siteId", newState)
            .putString("wm_note_$siteId", newNote)
            .apply()

        synchronized(speedLock) {
            val updated = _siteSpeeds.value.toMutableMap()
            updated[siteId] = (prev ?: SiteSpeedResult(latencyMs = 1500L, available = true)).copy(
                watermarkState = newState,
                watermarkNote = newNote
            )
            _siteSpeeds.value = updated
            resortByCurrentSpeeds()
        }
    }

    fun setWatermarkOcrEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("watermark_ocr_enabled", enabled).apply()
        _watermarkOcrEnabled.value = enabled
    }

    /**
     * 人工标注站点是否有广告 / 纯净无广（支持覆盖自动 OCR 结果，并立即同步权重排序与持久化快照）：
     * @param state 0=清除标注, 1=纯净无广(提权), 2=含广告水印(降权)
     * @param customNote 自定义备注（如“片头贴片”“棋牌跑马灯”等）
     */
    fun setManualWatermarkTag(siteId: String, state: Int, customNote: String = "") {
        val cleanState = state.coerceIn(0, 2)
        val note = when (cleanState) {
            1 -> customNote.trim().ifBlank { "纯净无广" }
            2 -> customNote.trim().ifBlank { "含广告水印" }
            else -> ""
        }
        prefs.edit()
            .putInt("wm_state_$siteId", cleanState)
            .putString("wm_note_$siteId", note)
            .apply()

        synchronized(speedLock) {
            val updated = _siteSpeeds.value.toMutableMap()
            val prev = updated[siteId] ?: SiteSpeedResult(latencyMs = 1500L, available = true)
            updated[siteId] = prev.copy(
                watermarkState = cleanState,
                watermarkNote = note
            )
            _siteSpeeds.value = updated
            resortByCurrentSpeeds()
        }
    }

    /** 每次真实播放出错（含触发跨站秒切）记录失败战绩：降低该站点权重沉底，连续失败 >= 5 次自动关闭 */
    fun recordRealPlayFailure(siteId: String, reason: String = "播放失败") {
        val prev = _siteSpeeds.value[siteId]
        val curOk = prev?.playSuccessCount ?: prefs.getInt("play_ok_$siteId", 0)
        val nextFail = (prev?.playFailCount ?: prefs.getInt("play_fail_$siteId", 0)) + 1
        val nextConsec = (prev?.consecutivePlayFails ?: prefs.getInt("play_cfail_$siteId", 0)) + 1

        prefs.edit()
            .putInt("play_fail_$siteId", nextFail)
            .putInt("play_cfail_$siteId", nextConsec)
            .apply()

        val shouldDisable = nextConsec >= 5
        if (shouldDisable) {
            setSiteDisabled(siteId, true, "连续播放失败(${nextConsec}次)")
        }

        synchronized(speedLock) {
            val updated = _siteSpeeds.value.toMutableMap()
            updated[siteId] = (prev ?: SiteSpeedResult(latencyMs = 2000L, available = true)).copy(
                available = !shouldDisable && (prev?.available ?: true),
                failReason = if (shouldDisable) "连续播放失败(${nextConsec}次)" else reason,
                playSuccessCount = curOk,
                playFailCount = nextFail,
                consecutivePlayFails = nextConsec
            )
            _siteSpeeds.value = updated
            resortByCurrentSpeeds()
        }
    }

    private fun resortByCurrentSpeeds() {
        val speeds = _siteSpeeds.value
        val reordered = _sites.value.sortedWith(
            compareBy<StoredSite> { speeds[it.id]?.sortScore ?: 500_000L }
        )
        _sites.value = reordered
        prefs.edit().putString("site_order", reordered.joinToString(",") { it.id }).apply()
        saveSpeedsSnapshot(speeds)
    }

    /** 首次升级自动把已验真穿透 TS 的 22 个高速站点导入，并自动清理已知断连/403/TS挂掉的旧坏站 */
    private fun ensureAllDiscoveredSitesImported() {
        val v = prefs.getInt("builtin_sites_ver", 0)
        if (v < 6) {
            // 清理明确断连/403/SSL异常/TS分片不可达的坏站（含金鹰/虎牙）
            listOf("iqiyi", "ikun", "ckzy", "wjzy2", "jyzy", "hyzy").forEach { deadId ->
                File(sitesDir, "$deadId.json").delete()
            }
            importVerifiedSamples()
            prefs.edit().putInt("builtin_sites_ver", 6).apply()
        }
    }

    private fun sanitizeApiKey(raw: String): String =
        raw.replace('－', '-')
            .replace('—', '-')
            .replace('–', '-')
            .replace(" ", "")
            .filter { it.code in 0x21..0x7E }

    fun getApiConfig(): AiApiConfig = AiApiConfig(
        baseUrl = prefs.getString("base_url", "https://api.deepseek.com/v1").orEmpty().ifBlank { "https://api.deepseek.com/v1" },
        apiKey = sanitizeApiKey(prefs.getString("api_key", "").orEmpty()),
        model = prefs.getString("model", "deepseek-chat").orEmpty().ifBlank { "deepseek-chat" }
    )

    fun saveApiConfig(baseUrl: String, apiKey: String, model: String) {
        prefs.edit()
            .putString("base_url", baseUrl.trim().ifBlank { "https://api.deepseek.com/v1" })
            .putString("api_key", sanitizeApiKey(apiKey))
            .putString("model", model.trim().ifBlank { "deepseek-chat" })
            .apply()
    }

    fun setIncognitoMode(enabled: Boolean) {
        prefs.edit().putBoolean("incognito_mode", enabled).apply()
        _incognitoMode.value = enabled
    }

    fun setDohEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("doh_enabled_v2", enabled).apply()
        _dohEnabled.value = enabled
    }

    fun setAutoSkipIntroOutro(enabled: Boolean) {
        prefs.edit().putBoolean("auto_skip_intro_outro", enabled).apply()
        _autoSkipIntroOutro.value = enabled
    }

    private fun loadDanmakuSettings(): DanmakuSettings = DanmakuSettings(
        fontScale = prefs.getFloat("dm_font_scale", 1.0f).coerceIn(0.75f, 1.5f),
        alpha = prefs.getFloat("dm_alpha", 0.9f).coerceIn(0.3f, 1.0f),
        scrollDurationMs = prefs.getLong("dm_duration_ms", 7500L).coerceIn(4500L, 12000L),
        areaRatio = prefs.getFloat("dm_area_ratio", 0.58f).coerceIn(0.30f, 0.90f)
    )

    fun saveDanmakuSettings(cfg: DanmakuSettings) {
        prefs.edit()
            .putFloat("dm_font_scale", cfg.fontScale)
            .putFloat("dm_alpha", cfg.alpha)
            .putLong("dm_duration_ms", cfg.scrollDurationMs)
            .putFloat("dm_area_ratio", cfg.areaRatio)
            .apply()
        _danmakuSettings.value = cfg
    }

    fun getSkipConfig(siteId: String, vodId: String): SkipConfig {
        val k = "skip_${siteId}_$vodId"
        return SkipConfig(
            introSec = prefs.getInt("${k}_in", 0),
            outroSec = prefs.getInt("${k}_out", 0),
            lastEpIdx = prefs.getInt("${k}_ep", 0)
        )
    }

    fun saveSkipConfig(siteId: String, vodId: String, cfg: SkipConfig) {
        val k = "skip_${siteId}_$vodId"
        prefs.edit()
            .putInt("${k}_in", cfg.introSec.coerceAtLeast(0))
            .putInt("${k}_out", cfg.outroSec.coerceAtLeast(0))
            .putInt("${k}_ep", cfg.lastEpIdx.coerceAtLeast(0))
            .apply()
    }

    fun saveSiteSchema(schema: JSONObject): StoredSite {
        val info = schema.optJSONObject("siteInfo")
        val rawId = info?.optString("id").orEmpty().ifBlank { "site_${System.currentTimeMillis()}" }
        val safeId = rawId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        File(sitesDir, "$safeId.json").writeText(schema.toString(2), Charsets.UTF_8)
        reloadSites()
        return StoredSite(
            id = safeId,
            name = info?.optString("name").orEmpty().ifBlank { safeId },
            baseUrl = info?.optString("baseUrl").orEmpty(),
            schema = schema
        )
    }

    fun deleteSite(siteId: String) {
        val safeId = siteId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        File(sitesDir, "$safeId.json").delete()
        prefs.edit()
            .remove("vspeed_ms_$siteId")
            .remove("vspeed_mbps_$siteId")
            .remove("last_stream_$siteId")
            .apply()
        synchronized(speedLock) {
            val updated = _siteSpeeds.value.toMutableMap()
            updated.remove(siteId)
            _siteSpeeds.value = updated
        }
        reloadSites()
    }

    fun reloadSites() {
        val files = sitesDir.listFiles { _, name -> name.endsWith(".json") }?.sortedBy { it.name } ?: emptyList()
        val list = files.mapNotNull { file ->
            runCatching {
                val obj = JSONObject(file.readText(Charsets.UTF_8))
                val info = obj.optJSONObject("siteInfo")
                val id = info?.optString("id").orEmpty().ifBlank { file.nameWithoutExtension }
                StoredSite(
                    id = id,
                    name = info?.optString("name").orEmpty().ifBlank { id },
                    baseUrl = info?.optString("baseUrl").orEmpty(),
                    schema = obj
                )
            }.getOrNull()
        }
        val savedOrder = prefs.getString("site_order", "").orEmpty()
            .split(",")
            .filter { it.isNotBlank() }
        val sorted = if (savedOrder.isNotEmpty()) {
            list.sortedBy { s ->
                val idx = savedOrder.indexOf(s.id)
                if (idx >= 0) idx else Int.MAX_VALUE
            }
        } else list
        _sites.value = sorted
    }

    /**
     * 后台静默全站真实视频流测速（每 6 小时自动静默执行一次，或用户点「测速排序」强制触发）：
     * 对每个站点自动取第 1 部片解析真实视频直链，拉取 128KB 视频分片测真实起播延迟与 MB/s 速率，
     * 排序后持久化到 site_order，下次打开 App 自动默认进入视频加载最快的站点。
     */
    suspend fun silentBenchmarkAllSiteVideos(
        client: OkHttpClient,
        appContext: Context,
        force: Boolean = false
    ): Map<String, SiteSpeedResult> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val lastBench = prefs.getLong("last_video_bench_at", 0L)
        val hasUnmeasured = _sites.value.any { it.id !in _siteSpeeds.value }
        // 若存在尚未测速的新增站点，立即自动补测，不再被 6 小时冷却跳过！
        if (!force && !hasUnmeasured && now - lastBench < 6 * 3600_000L) {
            return@withContext _siteSpeeds.value
        }
        if (_testingSpeed.value) return@withContext _siteSpeeds.value
        _testingSpeed.value = true
        try {
            val probeClient = client.newBuilder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .build()
            val currentSites = _sites.value
            val prevMap = _siteSpeeds.value
            val sitesToTest = if (force) currentSites else currentSites.filter { it.id !in prevMap || now - lastBench >= 6 * 3600_000L }

            val sem = Semaphore(12)
            val results = coroutineScope {
                sitesToTest.map { site ->
                    async {
                        sem.withPermit {
                            val prev = prevMap[site.id]
                            var triedAnyStream = false

                            // 1) 先试缓存直链；若缓存过期失效，自动清缓存并重新拉取前 3 部片验证，杜绝过期签名/单片坏链误杀！
                            val cachedStream = prefs.getString("last_stream_${site.id}", "").orEmpty()
                            if (cachedStream.startsWith("http")) {
                                triedAnyStream = true
                                val cachedRes = probeRealStreamSegment(cachedStream, site, probeClient, prev, force)
                                if (cachedRes != null) return@withPermit site.id to cachedRes
                                // 缓存失效（如带时效签名过期），立即清除并拉新片复核
                                prefs.edit().remove("last_stream_${site.id}").apply()
                            }

                            // 2) 拉取列表并顺延尝试前 3 部片（解决非凡/索尼等站第 1 部新片偶发坏链导致整站误杀的问题）
                            var freshStreamRes: SiteSpeedResult? = null
                            runCatching {
                                val runner = AiSiteRunner(site.schema, probeClient, appContext)
                                val cards = AiSiteRunner.getCachedHome(site.id, "全部", appContext)?.first
                                    ?: runner.fetchHome(limit = 6, category = "全部", page = 1)
                                for (card in cards.take(3)) {
                                    val detail = runCatching { runner.fetchDetail(card) }.getOrNull() ?: continue
                                    val (best, _) = runCatching { runner.selectFastestSource(detail, 0) }.getOrNull() ?: continue
                                    val candidateUrl = best?.streamUrl.orEmpty()
                                    if (!candidateUrl.startsWith("http") || candidateUrl == cachedStream) continue
                                    triedAnyStream = true
                                    val res = probeRealStreamSegment(candidateUrl, site, probeClient, prev, force)
                                    if (res != null) {
                                        prefs.edit().putString("last_stream_${site.id}", candidateUrl).apply()
                                        freshStreamRes = res
                                        break
                                    }
                                }
                            }

                            if (freshStreamRes != null) return@withPermit site.id to freshStreamRes!!

                            if (triedAnyStream) {
                                // 连续试了最多 3 部真实视频仍全部分片不可达，才判定分片不可达
                                val nextStreak = (prev?.failStreak ?: prefs.getInt("vspeed_streak_${site.id}", 0)) + 1
                                val failRes = SiteSpeedResult(
                                    latencyMs = 9999L,
                                    available = false,
                                    failReason = "视频分片不可达",
                                    failStreak = nextStreak,
                                    playSuccessCount = prev?.playSuccessCount ?: prefs.getInt("play_ok_${site.id}", 0),
                                    playFailCount = prev?.playFailCount ?: prefs.getInt("play_fail_${site.id}", 0),
                                    consecutivePlayFails = prev?.consecutivePlayFails ?: prefs.getInt("play_cfail_${site.id}", 0),
                                    watermarkState = prev?.watermarkState ?: prefs.getInt("wm_state_${site.id}", 0),
                                    watermarkNote = prev?.watermarkNote ?: prefs.getString("wm_note_${site.id}", "").orEmpty()
                                )
                                if (nextStreak >= 2) setSiteDisabled(site.id, true, "视频分片不可达")
                                prefs.edit()
                                    .putLong("vspeed_ms_${site.id}", 9999L)
                                    .putBoolean("vspeed_ok_${site.id}", false)
                                    .putBoolean("vspeed_isvid_${site.id}", false)
                                    .putInt("vspeed_streak_${site.id}", nextStreak)
                                    .putString("vspeed_reason_${site.id}", "视频分片不可达")
                                    .apply()
                                return@withPermit site.id to failRes
                            }

                            val probeUrl = site.schema.optJSONObject("homeList")?.optString("url")
                                .orEmpty()
                                .ifBlank { site.baseUrl }
                            val t0 = System.currentTimeMillis()
                            val prevStreak = prev?.failStreak ?: prefs.getInt("vspeed_streak_${site.id}", 0)
                            val fallback = runCatching {
                                val req = Request.Builder()
                                    .url(probeUrl)
                                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36")
                                    .header("Referer", "${site.baseUrl.trimEnd('/')}/")
                                    .build()
                                probeClient.newCall(req).execute().use { resp ->
                                    val ms = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                                    val ok = resp.code in 200..399
                                    val reason = when {
                                        ok -> ""
                                        resp.code == 404 || resp.code == 410 -> "接口失效(HTTP ${resp.code})"
                                        resp.code in 500..599 -> "服务器异常(HTTP ${resp.code})"
                                        resp.code == 403 || resp.code == 401 -> "访问受限(HTTP ${resp.code})"
                                        else -> "HTTP ${resp.code}"
                                    }
                                    val nextStreak = if (ok) 0 else prevStreak + 1
                                    // 明确的停服错误（404/410/502/503）或连续 2 次失败，自动纳入关闭状态
                                    val hardDead = resp.code in listOf(404, 410, 502, 503, 521, 522)
                                    if (!ok && (hardDead || nextStreak >= 2)) {
                                        setSiteDisabled(site.id, true, reason)
                                    }
                                    SiteSpeedResult(
                                        latencyMs = ms,
                                        available = ok,
                                        videoStartupMs = prev?.videoStartupMs ?: 0L,
                                        streamMbps = prev?.streamMbps ?: 0f,
                                        isVideoMeasured = prev?.isVideoMeasured == true,
                                        failReason = reason,
                                        failStreak = nextStreak
                                    )
                                }
                            }.getOrElse { e ->
                                val reason = when (e) {
                                    is java.net.UnknownHostException -> "域名失效/无法解析"
                                    is java.net.SocketTimeoutException -> "连接超时"
                                    is javax.net.ssl.SSLException -> "证书异常"
                                    else -> "无法连接"
                                }
                                val nextStreak = prevStreak + 1
                                val hardDead = e is java.net.UnknownHostException
                                if (hardDead || nextStreak >= 2) {
                                    setSiteDisabled(site.id, true, reason)
                                }
                                SiteSpeedResult(
                                    latencyMs = 9999L,
                                    available = false,
                                    failReason = reason,
                                    failStreak = nextStreak
                                )
                            }
                            prefs.edit()
                                .putLong("vspeed_ms_${site.id}", fallback.latencyMs)
                                .putBoolean("vspeed_ok_${site.id}", fallback.available)
                                .putBoolean("vspeed_isvid_${site.id}", fallback.isVideoMeasured)
                                .putInt("vspeed_streak_${site.id}", fallback.failStreak)
                                .putString("vspeed_reason_${site.id}", fallback.failReason)
                                .apply()
                            site.id to fallback
                        }
                    }
                }.awaitAll().toMap()
            }
            synchronized(speedLock) {
                val merged = _siteSpeeds.value.toMutableMap()
                results.forEach { (id, res) ->
                    val cur = merged[id]
                    // 强制测速或站点状态变差(不可用)时无条件刷新，避免过期旧值霸占前排
                    if (force || cur == null || !res.available || !cur.isVideoMeasured || res.isVideoMeasured) {
                        merged[id] = res
                    }
                }
                _siteSpeeds.value = merged
                prefs.edit().putLong("last_video_bench_at", System.currentTimeMillis()).apply()
                resortByCurrentSpeeds()
            }
            _siteSpeeds.value
        } finally {
            _testingSpeed.value = false
        }
    }

    /** 真实下载单条视频流首片分片（前 64KB），兼容无 Referer 与 m3u8 同源 Referer 双模式 */
    private fun probeRealStreamSegment(
        streamUrl: String,
        site: StoredSite,
        probeClient: OkHttpClient,
        prev: SiteSpeedResult?,
        force: Boolean
    ): SiteSpeedResult? = runCatching {
        val t0 = System.currentTimeMillis()
        val realSegmentUrl = resolveRealMediaSegmentUrl(streamUrl, site.baseUrl, probeClient)
            ?: return@runCatching null
        val m3u8Origin = runCatching {
            val u = java.net.URI.create(streamUrl)
            "${u.scheme}://${u.authority}/"
        }.getOrNull()
        val refererAttempts = listOfNotNull(null, m3u8Origin)
        for (ref in refererAttempts) {
            val rb = Request.Builder()
                .url(realSegmentUrl)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36")
            if (!ref.isNullOrBlank()) rb.header("Referer", ref)
            val result = runCatching {
                probeClient.newCall(rb.build()).execute().use { resp ->
                    val maxBytes = 65536
                    var bytes = 0
                    resp.body?.byteStream()?.use { ins ->
                        val buf = ByteArray(8192)
                        while (bytes < maxBytes) {
                            val n = ins.read(buf, 0, minOf(buf.size, maxBytes - bytes))
                            if (n <= 0) break
                            bytes += n
                        }
                    }
                    val elapsedMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                    val ct = resp.header("Content-Type").orEmpty().lowercase()
                    val ok = resp.code in listOf(200, 206) && bytes > 1024 && !ct.contains("text/html")
                    if (ok) {
                        val mbps = (bytes / 1024f / 1024f) / (elapsedMs / 1000f)
                        val estStartupMs = if (force || prev == null || prev.videoStartupMs <= 0L) {
                            elapsedMs
                        } else {
                            (prev.videoStartupMs * 0.4 + elapsedMs * 0.6).toLong().coerceAtLeast(1L)
                        }
                        prefs.edit()
                            .putLong("vspeed_ms_${site.id}", estStartupMs)
                            .putFloat("vspeed_mbps_${site.id}", mbps)
                            .putBoolean("vspeed_ok_${site.id}", true)
                            .putBoolean("vspeed_isvid_${site.id}", true)
                            .putInt("vspeed_streak_${site.id}", 0)
                            .remove("vspeed_reason_${site.id}")
                            .apply()
                        SiteSpeedResult(
                            latencyMs = elapsedMs,
                            available = true,
                            videoStartupMs = estStartupMs,
                            streamMbps = mbps,
                            isVideoMeasured = true,
                            playSuccessCount = prev?.playSuccessCount ?: prefs.getInt("play_ok_${site.id}", 0),
                            playFailCount = prev?.playFailCount ?: prefs.getInt("play_fail_${site.id}", 0),
                            consecutivePlayFails = prev?.consecutivePlayFails ?: prefs.getInt("play_cfail_${site.id}", 0),
                            watermarkState = prev?.watermarkState ?: prefs.getInt("wm_state_${site.id}", 0),
                            watermarkNote = prev?.watermarkNote ?: prefs.getString("wm_note_${site.id}", "").orEmpty()
                        )
                    } else null
                }
            }.getOrNull()
            if (result != null) return@runCatching result
        }
        null
    }.getOrNull()

    /** 穿透 .m3u8 主索引 -> 子索引，提取第一片真实视频分片（.ts/.m4s）URL 进行真实流测速（先无 Referer 贴合 ExoPlayer，失败再带站点 Referer 回退） */
    private fun resolveRealMediaSegmentUrl(
        streamUrl: String,
        siteBaseUrl: String,
        client: OkHttpClient,
        depth: Int = 0
    ): String? {
        if (!streamUrl.contains(".m3u8", ignoreCase = true)) return streamUrl
        if (depth > 2) return null
        val refererCandidates = listOf(null, "${siteBaseUrl.trimEnd('/')}/")
        var text = ""
        for (ref in refererCandidates) {
            val rb = Request.Builder()
                .url(streamUrl)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36")
            if (!ref.isNullOrBlank()) rb.header("Referer", ref)
            val fetched = runCatching {
                client.newCall(rb.build()).execute().use { resp ->
                    if (!resp.isSuccessful) "" else resp.body?.string().orEmpty()
                }
            }.getOrDefault("")
            if (fetched.contains("#EXTM3U")) {
                text = fetched
                break
            }
        }
        if (!text.contains("#EXTM3U")) return null
        val firstLine = text.lines()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
            ?: return null
        val absNext = runCatching { java.net.URI.create(streamUrl).resolve(firstLine).toString() }.getOrDefault(firstLine)
        return if (absNext.contains(".m3u8", ignoreCase = true)) {
            resolveRealMediaSegmentUrl(absNext, siteBaseUrl, client, depth + 1)
        } else {
            absNext
        }
    }

    /** 兼容旧调用入口 */
    suspend fun measureAndSortSites(client: OkHttpClient, appContext: Context? = null): Map<String, SiteSpeedResult> {
        return if (appContext != null) {
            silentBenchmarkAllSiteVideos(client, appContext, force = true)
        } else {
            _siteSpeeds.value
        }
    }

    /** 手动将常用站点置顶 */
    fun pinSiteToTop(siteId: String) {
        val cur = _sites.value.toMutableList()
        val idx = cur.indexOfFirst { it.id == siteId }
        if (idx > 0) {
            val item = cur.removeAt(idx)
            cur.add(0, item)
            _sites.value = cur
            prefs.edit().putString("site_order", cur.joinToString(",") { it.id }).apply()
        }
    }

    /**
     * 0 费用自动规则自愈：
     * 当内置隐藏 WebView 重抓到网站迁移后的真实流地址（如 https://www.ppnix.com/info/m3u8/9561/1080P.m3u8）时，
     * 自动将其中影片 ID 与分集名泛化为新模板（https://www.ppnix.com/info/m3u8/{id}/{ep}.m3u8）并持久化覆盖旧规则，
     * 此后该站点全部影片恢复 0ms 原生直连秒播！
     */
    fun autoHealDirectTemplate(
        siteId: String,
        vodId: String,
        discoveredStreamUrl: String
    ): String? {
        if (vodId.isBlank() || !discoveredStreamUrl.startsWith("http")) return null
        val site = _sites.value.firstOrNull { it.id == siteId } ?: return null
        val mode = site.schema.optString("mode", "")
        if (mode.equals("MACCMS_JSON", true) || mode.equals("SOUJU3_NATIVE", true)) return null

        val cleanUrl = discoveredStreamUrl.substringBefore("?").substringBefore("#")
        var tpl = when {
            cleanUrl.contains("/$vodId/") -> cleanUrl.replace("/$vodId/", "/{id}/")
            cleanUrl.contains("/$vodId.") -> cleanUrl.replace("/$vodId.", "/{id}.")
            else -> return null
        }
        // 将末段具体的集数/画质文件名泛化为 {ep}.m3u8（例如 /1080P.m3u8 或 /1.m3u8 -> /{ep}.m3u8）
        val m3u8TailRe = Regex("/([^/]+)\\.m3u8$", RegexOption.IGNORE_CASE)
        if (m3u8TailRe.containsMatchIn(tpl) && !tpl.endsWith("/index.m3u8", true) && !tpl.endsWith("/playlist.m3u8", true)) {
            tpl = tpl.replace(m3u8TailRe, "/{ep}.m3u8")
        }

        val cloned = JSONObject(site.schema.toString())
        val pr = cloned.optJSONObject("playResolve") ?: JSONObject().also { cloned.put("playResolve", it) }
        val oldTpl = pr.optString("directTemplate")
        if (oldTpl == tpl) return tpl
        pr.put("directTemplate", tpl)
        saveSiteSchema(cloned)
        android.util.Log.i("PerfBench", "AUTO_HEAL_TEMPLATE site=$siteId old=$oldTpl new=$tpl")
        return tpl
    }

    /** 导出全部已学好的 AI 站点规则 JSON（换手机/电视免重新花 AI 额度） */
    fun exportAllSitesJson(): String {
        val arr = JSONArray()
        _sites.value.forEach { arr.put(it.schema) }
        return JSONObject().apply {
            put("app", "AI影壳")
            put("version", 1)
            put("sites", arr)
        }.toString(2)
    }

    /** 导入备份 JSON 恢复全部站点规则 */
    fun importAllSitesJson(rawJson: String): Int {
        val root = JSONObject(rawJson.trim())
        val arr = root.optJSONArray("sites") ?: return 0
        var count = 0
        for (i in 0 until arr.length()) {
            val schema = arr.optJSONObject(i) ?: continue
            saveSiteSchema(schema)
            count++
        }
        return count
    }

    /** 离线零费用导入已实测穿透 TS 验真的 22 个高可用在线播放站点（含搜剧AI） */
    fun importVerifiedSamples(): Int {
        val baseSchemas = listOf(SAMPLE_247KAN, SAMPLE_ZIP0, SAMPLE_PPNIX, SAMPLE_SOUJU3)
        baseSchemas.forEach { saveSiteSchema(JSONObject(it)) }
        VERIFIED_MACCMS_SITES.forEach { (id, name, apiUrl) ->
            saveSiteSchema(buildMacCmsSchema(id, name, apiUrl))
        }
        val defaultOrder = listOf(
            "souju3", "ppnix", "nnzy", "yzzy", "ukzy2", "mdzy2", "wjzy", "bdzy", "ffzy3",
            "ukzy", "wjzy3", "wjzy2", "lzzy", "lzzy2", "yyzy", "ckzy", "iqzy",
            "mtzy", "ryzy", "hnzy", "xlzy", "ffzy2", "mdzy",
            "dytt", "zy360", "zdzy", "hhzy", "jszy", "sbzy", "gszy", "sdzy",
            "okzy", "snzy", "yhzy", "247kan", "zip0"
        )
        prefs.edit().putString("site_order", defaultOrder.joinToString(",")).apply()
        reloadSites()
        return baseSchemas.size + VERIFIED_MACCMS_SITES.size
    }

    private fun buildMacCmsSchema(id: String, name: String, apiUrl: String): JSONObject {
        val baseUrl = runCatching {
            val u = java.net.URI.create(apiUrl)
            "${u.scheme}://${u.authority}"
        }.getOrDefault(apiUrl)
        return JSONObject().apply {
            put("schemaVersion", "1.0")
            put("mode", "MACCMS_JSON")
            put("siteInfo", JSONObject().apply {
                put("id", id)
                put("name", name)
                put("baseUrl", baseUrl)
                put("headers", JSONObject().put("Referer", "$baseUrl/"))
            })
            put("homeList", JSONObject().apply {
                put("mode", "MACCMS_JSON")
                put("url", apiUrl)
            })
            put("detail", JSONObject().apply {
                put("mode", "MACCMS_JSON")
                put("urlTemplate", apiUrl)
            })
            put("playResolve", JSONObject())
        }
    }

    companion object {
        // 32 个实测穿透真实 .m3u8 -> .ts 分片可播的稳定在线影视资源站（叠加 4 个特色直连站 = 共 36 站）
        private val VERIFIED_MACCMS_SITES = listOf(
            Triple("nnzy", "牛牛影视", "https://api.niuniuzy.me/api.php/provide/vod/"),
            Triple("mtzy", "茅台影视", "https://caiji.maotaizy.cc/api.php/provide/vod/"),
            Triple("ryzy", "如意影视", "https://cj.rycjapi.com/api.php/provide/vod/"),
            Triple("hnzy", "红牛影视", "https://www.hongniuzy2.com/api.php/provide/vod/"),
            Triple("xlzy", "新浪影视", "https://api.xinlangapi.com/xinlangapi.php/provide/vod/"),
            Triple("ffzy2", "非凡影视", "https://ffzy5.tv/api.php/provide/vod/"),
            Triple("mdzy", "魔都动漫", "https://www.mdzyapi.com/api.php/provide/vod/"),
            Triple("dytt", "电影天堂", "https://caiji.dyttzyapi.com/api.php/provide/vod/"),
            Triple("zy360", "360影视", "https://360zy.com/api.php/provide/vod/"),
            Triple("zdzy", "最大影视", "https://api.zuidapi.com/api.php/provide/vod/"),
            Triple("hhzy", "豪华影视", "https://hhzyapi.com/api.php/provide/vod/"),
            Triple("jszy", "极速影视", "https://jszyapi.com/api.php/provide/vod/"),
            Triple("sbzy", "速播影视", "https://subocaiji.com/api.php/provide/vod/"),
            Triple("gszy", "光速影视", "https://api.guangsuapi.com/api.php/provide/vod/"),
            Triple("sdzy", "闪电影视", "https://sdzyapi.com/api.php/provide/vod/"),
            Triple("okzy", "OK影视", "https://api.okzyw.net/api.php/provide/vod/"),
            Triple("snzy", "索尼影视", "https://suoniapi.com/api.php/provide/vod/"),
            Triple("yhzy", "樱花影视", "https://m3u8.apiyhzy.com/api.php/provide/vod/"),
            // v2.4.1 全网新挖掘并 100% 穿透 TS 验真的 14 个高可用新站
            Triple("yzzy", "优质影视", "https://api.1080zyku.com/inc/apijson.php"),
            Triple("ukzy2", "U酷主站", "https://api.ukuapi.com/api.php/provide/vod/"),
            Triple("mdzy2", "魔都资源", "https://caiji.moduapi.cc/api.php/provide/vod/"),
            Triple("wjzy", "无尽影视", "https://api.wujinapi.me/api.php/provide/vod/"),
            Triple("bdzy", "百度影视", "https://api.apibdzy.com/api.php/provide/vod/"),
            Triple("ffzy3", "非凡专线", "https://cj.ffzyapi.com/api.php/provide/vod/from/ffm3u8/"),
            Triple("ukzy", "U酷影视", "https://api.ukuapi88.com/api.php/provide/vod/"),
            Triple("wjzy3", "无尽净源", "https://api.wujinapi.net/api.php/provide/vod/"),
            Triple("wjzy2", "无尽资源", "https://api.wujinapi.com/api.php/provide/vod/"),
            Triple("lzzy", "量子影视", "https://cj.lziapi.com/api.php/provide/vod/"),
            Triple("lzzy2", "量子专线", "https://cj.lziapi.com/api.php/provide/vod/from/lzm3u8/"),
            Triple("yyzy", "鸭鸭影视", "https://cj.yayazy.net/api.php/provide/vod/"),
            Triple("ckzy", "CK影视", "https://ckzy.me/api.php/provide/vod/"),
            Triple("iqzy", "爱奇艺源", "https://iqiyizyapi.com/api.php/provide/vod/")
        )
        private const val SAMPLE_PPNIX = """
        {
          "schemaVersion": "1.0",
          "mode": "HTML_CSS",
          "siteInfo": {
            "id": "ppnix",
            "name": "PPnix中文",
            "baseUrl": "https://www.ppnix.com",
            "headers": { "Referer": "https://www.ppnix.com/cn/" }
          },
          "homeList": {
            "mode": "HTML_CSS",
            "url": "https://www.ppnix.com/cn/",
            "itemSelector": "a[href*='/cn/movie/'][href$='.html'], a[href*='/cn/tv/'][href$='.html']",
            "fields": {
              "linkSelector": "",
              "titleSelector": "",
              "posterSelector": "img",
              "idRegex": "/(\\d+)\\.html"
            }
          },
          "detail": {
            "mode": "HTML_CSS",
            "urlTemplate": "{detailUrl}",
            "danmakuUrlTemplate": "https://www.ppnix.com/info/danmuku/?id={id}&Episodes={ep}"
          },
          "playResolve": {
            "directTemplate": "https://www.ppnix.com/info/m3u8/{id}/1.m3u8"
          }
        }
        """

        private const val SAMPLE_SOUJU3 = """
        {
          "schemaVersion": "1.0",
          "mode": "SOUJU3_NATIVE",
          "siteInfo": {
            "id": "souju3",
            "name": "搜剧AI",
            "baseUrl": "https://souju3.com",
            "headers": {}
          },
          "homeList": {
            "mode": "SOUJU3_NATIVE",
            "url": "https://souju3.com/v1/feed/home"
          },
          "detail": {
            "mode": "SOUJU3_NATIVE",
            "urlTemplate": "https://souju3.com/player/{id}"
          },
          "playResolve": {}
        }
        """
        val DEFAULT_WATERMARK_KEYWORDS: List<String> = listOf(
            "开元棋牌", "开元娱乐", "棋牌游戏", "德州扑克", "炸金花", "牛牛棋牌",
            "新葡京", "威尼斯人", "太阳城", "金沙娱乐", "永利皇宫", "皇冠体育", "六合彩",
            "真人娱乐", "电子捕鱼", "体育投注", "世界杯投注", "足球篮球投注", "百家乐", "百家樂",
            "首存送", "注册送彩金", "注册即送", "提现秒到", "大爆奖", "赞助发布",
            "美女直播", "裸聊", "同城约", "约炮", "空降嫩模", "午夜福利", "激情直播", "成人直播",
            "官方直营", "澳门威尼斯", "澳门新葡京"
        )

        private const val SAMPLE_247KAN = """
        {
          "schemaVersion": "1.0",
          "mode": "API_JSON",
          "siteInfo": {
            "id": "247kan",
            "name": "247看",
            "baseUrl": "https://247kan.com",
            "headers": { "Referer": "https://247kan.com/", "Origin": "https://247kan.com" }
          },
          "homeList": {
            "mode": "API_JSON",
            "url": "https://247kan.com/api/home",
            "itemsPath": "data.latest",
            "fields": {
              "id": "vod_id",
              "title": "vod_name",
              "poster": "vod_pic|vod_tmdb_poster",
              "remarks": "vod_remarks",
              "detailUrlTemplate": "https://247kan.com/detail/{id}"
            }
          },
          "detail": {
            "mode": "API_JSON",
            "urlTemplate": "https://247kan.com/api/videos/{id}",
            "rootPath": "data",
            "episodesPath": "episodes",
            "routeField": "route",
            "danmakuUrlTemplate": "https://247kan.com/api/videos/{id}/danmuku?episode={ep}"
          },
          "playResolve": {
            "apiTemplate": "https://247kan.com/api/process-video-url?url={url}&route={route}",
            "rootPath": "data"
          }
        }
        """

        private const val SAMPLE_ZIP0 = """
        {
          "schemaVersion": "1.0",
          "mode": "API_JSON",
          "siteInfo": {
            "id": "zip0",
            "name": "ZIP0",
            "baseUrl": "https://zip0.com",
            "headers": { "Referer": "https://zip0.com/" }
          },
          "homeList": {
            "mode": "API_JSON",
            "url": "https://zip0.com/api/danmaku-rooms",
            "itemsPath": "rooms",
            "fields": {
              "id": "roomId",
              "title": "title",
              "poster": "image",
              "remarks": "subtitle",
              "detailUrlField": "href"
            }
          },
          "detail": {
            "mode": "HTML_CSS",
            "urlTemplate": "{detailUrl}",
            "danmakuUrlTemplate": "https://zip0.com/api/danmaku-history?roomId={id}&segmentIndex=1"
          },
          "playResolve": {}
        }
        """
    }
}
