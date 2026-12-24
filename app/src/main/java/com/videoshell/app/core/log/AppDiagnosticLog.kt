package com.videoshell.app.core.log

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class LogCategory(val label: String) {
    ONBOARD("建源识别"),
    DETAIL("详情解析"),
    PLAY("播放解析"),
    SELF_HEAL("自愈换源"),
    OCR("OCR水印"),
    BENCHMARK("测速排行"),
    SYSTEM("系统")
}

enum class LogLevel(val tag: String) {
    INFO("INFO"),
    WARN("WARN"),
    ERROR("ERR")
}

data class DiagnosticLogEntry(
    val ts: Long,
    val level: LogLevel,
    val category: LogCategory,
    val site: String,
    val faultType: String = "", // AI_SCHEMA / APP_PARSER / SITE_NET / OK
    val message: String,
    val detail: String = ""
)

/**
 * 全链路持久化诊断日志系统：
 * - 记录每一次建源识别、详情解析、两跳播放页抓流、播错自愈、跨站秒切、OCR 水印与测速排行；
 * - 自动脱敏 API Key，异步落盘（filesDir/diagnostic_log.jsonl，环形保留最新 1500 条）；
 * - 支持按分类/错误筛选、一键复制结构化排查报告（直接区分 AI 规则问题 vs 软件解析问题 vs 站点自身问题）。
 */
object AppDiagnosticLog {

    private const val MAX_ENTRIES = 1500
    private val REDACT_KEY_RE = Regex("(sk-[a-zA-Z0-9_-]{8,}|Bearer\\s+[a-zA-Z0-9._-]{12,})", RegexOption.IGNORE_CASE)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val ring = ArrayDeque<DiagnosticLogEntry>(MAX_ENTRIES + 16)

    @Volatile
    private var logFile: File? = null

    private val _entries = MutableStateFlow<List<DiagnosticLogEntry>>(emptyList())
    val entries: StateFlow<List<DiagnosticLogEntry>> = _entries.asStateFlow()

    fun init(context: Context) {
        val f = File(context.applicationContext.filesDir, "diagnostic_log.jsonl")
        logFile = f
        ioScope.launch {
            if (!f.exists()) return@launch
            val loaded = mutableListOf<DiagnosticLogEntry>()
            runCatching {
                f.readLines(Charsets.UTF_8).takeLast(MAX_ENTRIES).forEach { line ->
                    if (line.isBlank()) return@forEach
                    runCatching {
                        val o = JSONObject(line)
                        loaded.add(
                            DiagnosticLogEntry(
                                ts = o.optLong("ts", 0L),
                                level = runCatching { LogLevel.valueOf(o.optString("lv", "INFO")) }.getOrDefault(LogLevel.INFO),
                                category = runCatching { LogCategory.valueOf(o.optString("cat", "SYSTEM")) }.getOrDefault(LogCategory.SYSTEM),
                                site = o.optString("site", ""),
                                faultType = o.optString("ft", ""),
                                message = o.optString("msg", ""),
                                detail = o.optString("det", "")
                            )
                        )
                    }
                }
            }
            synchronized(lock) {
                ring.clear()
                ring.addAll(loaded.takeLast(MAX_ENTRIES))
                _entries.value = ring.toList().reversed()
            }
        }
    }

    fun i(category: LogCategory, site: String, message: String, detail: String = "", faultType: String = "") =
        record(LogLevel.INFO, category, site, message, detail, faultType)

    fun w(category: LogCategory, site: String, message: String, detail: String = "", faultType: String = "") =
        record(LogLevel.WARN, category, site, message, detail, faultType)

    fun e(category: LogCategory, site: String, message: String, detail: String = "", faultType: String = "") =
        record(LogLevel.ERROR, category, site, message, detail, faultType)

    fun record(
        level: LogLevel,
        category: LogCategory,
        site: String,
        message: String,
        detail: String = "",
        faultType: String = ""
    ) {
        val safeMsg = redact(message)
        val safeDet = redact(detail).take(800)
        val entry = DiagnosticLogEntry(
            ts = System.currentTimeMillis(),
            level = level,
            category = category,
            site = site.take(48),
            faultType = faultType,
            message = safeMsg,
            detail = safeDet
        )
        Log.println(
            when (level) {
                LogLevel.ERROR -> Log.ERROR
                LogLevel.WARN -> Log.WARN
                LogLevel.INFO -> Log.INFO
            },
            "VideoShellDiag",
            "[${category.name}][$site]${if (faultType.isNotBlank()) "($faultType)" else ""} $safeMsg ${if (safeDet.isNotBlank()) "| $safeDet" else ""}"
        )
        val snapshot: List<DiagnosticLogEntry>
        synchronized(lock) {
            if (ring.size >= MAX_ENTRIES) ring.removeFirst()
            ring.addLast(entry)
            snapshot = ring.toList().reversed()
        }
        _entries.value = snapshot
        val f = logFile ?: return
        ioScope.launch {
            runCatching {
                val line = JSONObject().apply {
                    put("ts", entry.ts)
                    put("lv", entry.level.name)
                    put("cat", entry.category.name)
                    put("site", entry.site)
                    if (entry.faultType.isNotBlank()) put("ft", entry.faultType)
                    put("msg", entry.message)
                    if (entry.detail.isNotBlank()) put("det", entry.detail)
                }.toString()
                synchronized(f) {
                    f.appendText(line + "\n", Charsets.UTF_8)
                    if (f.length() > 1_800_000L) {
                        val trimmed = f.readLines(Charsets.UTF_8).takeLast(MAX_ENTRIES)
                        f.writeText(trimmed.joinToString("\n") + "\n", Charsets.UTF_8)
                    }
                }
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            ring.clear()
            _entries.value = emptyList()
        }
        val f = logFile ?: return
        ioScope.launch { runCatching { synchronized(f) { f.writeText("", Charsets.UTF_8) } } }
    }

    /** 生成结构化诊断报告（按站点归类故障原因 + 最新完整流水，一键复制即可精准复测定位 AI vs 软件问题） */
    fun exportDiagnosticReport(): String {
        val list = synchronized(lock) { ring.toList() }
        val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA)
        val sb = StringBuilder()
        sb.appendLine("=== AI 影壳全链路诊断日志报告 ===")
        sb.appendLine("导出时间: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date())}")
        sb.appendLine("日志总条数: ${list.size} | 错误数: ${list.count { it.level == LogLevel.ERROR }} | 警告数: ${list.count { it.level == LogLevel.WARN }}")
        sb.appendLine()

        val issues = list.filter { it.level != LogLevel.INFO && it.site.isNotBlank() }
            .groupBy { it.site }
        if (issues.isNotEmpty()) {
            sb.appendLine("--- 按站点异常汇总（快速区分 AI 规则 / 软件解析 / 站点自身故障） ---")
            issues.forEach { (site, evs) ->
                val last = evs.last()
                val faultTag = when (last.faultType) {
                    "AI_SCHEMA" -> "🤖AI规则"
                    "APP_PARSER" -> "🔧软件解析"
                    "SITE_NET" -> "🌐站点/反爬"
                    else -> "未分类"
                }
                sb.appendLine("• [$site] 异常${evs.size}次 [$faultTag] 最近: ${last.message}")
                if (last.detail.isNotBlank()) sb.appendLine("  详情: ${last.detail.take(240)}")
            }
            sb.appendLine()
        }

        sb.appendLine("--- 完整时间线流水（最近 200 条） ---")
        list.takeLast(200).forEach { e ->
            val t = fmt.format(Date(e.ts))
            val ft = if (e.faultType.isNotBlank()) " [${e.faultType}]" else ""
            sb.appendLine("$t [${e.level.tag}][${e.category.label}][${e.site}]$ft ${e.message}")
            if (e.detail.isNotBlank()) sb.appendLine("   ↳ ${e.detail}")
        }
        return sb.toString()
    }

    private fun redact(input: String): String =
        REDACT_KEY_RE.replace(input) { m ->
            val v = m.value
            if (v.length > 10) "${v.take(6)}***${v.takeLast(3)}" else "***"
        }
}
