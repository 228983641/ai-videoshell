package com.videoshell.app.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.rememberCoroutineScope
import com.videoshell.app.core.ai.AiSiteAnalyzer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.videoshell.app.VideoShellApp
import com.videoshell.app.core.log.AppDiagnosticLog
import com.videoshell.app.core.log.LogCategory
import com.videoshell.app.core.log.LogLevel
import com.videoshell.app.core.tv.QrCodeGenerator
import com.videoshell.app.ui.theme.CinemaAmber
import com.videoshell.app.ui.theme.CinemaCard
import com.videoshell.app.ui.theme.CinemaCoral
import com.videoshell.app.ui.theme.CinemaElevated
import com.videoshell.app.ui.theme.CinemaHairline
import com.videoshell.app.ui.theme.CinemaObsidian
import com.videoshell.app.ui.theme.CinemaSilver
import com.videoshell.app.ui.theme.CinemaWhite

/**
 * Apple HIG / Infuse 极简分组设置页：
 * 告别杂乱表单输入框，采用分组列表 + 弹窗编辑，高级克制、一目了然
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(app: VideoShellApp) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sites by app.siteStore.sites.collectAsState()
    val disabledIds by app.siteStore.disabledSiteIds.collectAsState()
    val activeSites = remember(sites, disabledIds) { sites.filter { it.id !in disabledIds } }
    val disabledSites = remember(sites, disabledIds) { sites.filter { it.id in disabledIds } }
    val siteSpeeds by app.siteStore.siteSpeeds.collectAsState()
    val testingSpeed by app.siteStore.testingSpeed.collectAsState()
    val lanPushRunning by app.lanPushRunning.collectAsState()
    val lanPushStatus by app.lanPushStatus.collectAsState()
    val incognitoMode by app.siteStore.incognitoMode.collectAsState()
    val dohEnabled by app.siteStore.dohEnabled.collectAsState()
    val autoSkipIntroOutro by app.siteStore.autoSkipIntroOutro.collectAsState()
    val watermarkOcrEnabled by app.siteStore.watermarkOcrEnabled.collectAsState()
    val watermarkKeywords by app.siteStore.watermarkKeywords.collectAsState()
    val diagLogs by AppDiagnosticLog.entries.collectAsState()

    var showWatermarkKeywordsDialog by remember { mutableStateOf(false) }
    var newWatermarkKeyword by remember { mutableStateOf("") }
    var showDiagLogDialog by remember { mutableStateOf(false) }
    var diagFilter by remember { mutableStateOf("ALL") }
    var manualTagSite by remember { mutableStateOf<com.videoshell.app.core.ai.StoredSite?>(null) }
    var manualTagNote by remember { mutableStateOf("") }

    var initCfg by remember { mutableStateOf(app.siteStore.getApiConfig()) }
    var m3u8FilterOn by remember { mutableStateOf(app.m3u8AdFilterEnabled) }
    var statusTip by remember { mutableStateOf<String?>(null) }

    var showAiConfigDialog by remember { mutableStateOf(false) }
    var editBaseUrl by remember { mutableStateOf(initCfg.baseUrl) }
    var editApiKey by remember { mutableStateOf(initCfg.apiKey) }
    var editModel by remember { mutableStateOf(initCfg.model) }
    var fetchedModels by remember { mutableStateOf<List<String>>(emptyList()) }
    var fetchingModels by remember { mutableStateOf(false) }
    var modelFetchTip by remember { mutableStateOf<String?>(null) }

    var showImportDialog by remember { mutableStateOf(false) }
    var importJsonText by remember { mutableStateOf("") }

    // 导出为本地 .json 文件（SAF 系统文件保存器，无字数限制、无需存储权限）
    val exportBackupFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val json = app.siteStore.exportAllSitesJson()
                    context.contentResolver.openOutputStream(uri)?.use { os ->
                        os.write(json.toByteArray(Charsets.UTF_8))
                        os.flush()
                    } ?: error("无法打开目标文件写入流")
                    sites.size
                }
            }
            statusTip = res.fold(
                onSuccess = { n -> "已将全部 $n 个片源保存为 JSON 文件（无字数截断）" },
                onFailure = { e -> "导出文件失败：${e.message}" }
            )
        }
    }

    // 从本地 .json 备份文件一键恢复（支持从下载目录 / 微信接收文件直接选取）
    val importBackupFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    if (raw.isBlank()) error("所选文件内容为空")
                    app.siteStore.importAllSitesJson(raw)
                }
            }
            statusTip = res.fold(
                onSuccess = { n -> "已从备份文件成功恢复 $n 个影视片源" },
                onFailure = { e -> "导入备份失败：${e.message}" }
            )
        }
    }

    fun shareBackupJsonFile() {
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val exportDir = File(context.cacheDir, "exports").apply { if (!exists()) mkdirs() }
                    val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date())
                    val outFile = File(exportDir, "ai_videoshell_sites_$stamp.json")
                    outFile.writeText(app.siteStore.exportAllSitesJson(), Charsets.UTF_8)
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
                }
            }
            res.onSuccess { uri ->
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/json"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "AI影壳片源备份（${sites.size}个站点）")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runCatching {
                    context.startActivity(Intent.createChooser(shareIntent, "分享片源备份文件（微信 / QQ / 网盘 / 换机）"))
                    statusTip = "已生成备份文件（${sites.size} 个站点），请选择分享方式"
                }.onFailure { e ->
                    statusTip = "调起系统分享失败：${e.message}"
                }
            }.onFailure { e ->
                statusTip = "生成分享文件失败：${e.message}"
            }
        }
    }

    // 批量导入网站文件 → 自动识别网址 → 全选/单选 → 批量发送 AI 解析状态
    var showBatchSiteDialog by remember { mutableStateOf(false) }
    var batchCandidates by remember { mutableStateOf<List<AiSiteAnalyzer.ExtractedSiteCandidate>>(emptyList()) }
    val batchSelectedMap = remember { mutableStateMapOf<String, Boolean>() }
    val batchStatusMap = remember { mutableStateMapOf<String, String>() }
    var batchRunning by remember { mutableStateOf(false) }
    var batchProgressText by remember { mutableStateOf<String?>(null) }
    var batchJob by remember { mutableStateOf<Job?>(null) }
    var showPasteUrlsBox by remember { mutableStateOf(false) }
    var pasteUrlsInput by remember { mutableStateOf("") }

    fun ingestRawSiteText(rawText: String, sourceDesc: String) {
        val extracted = AiSiteAnalyzer.extractSitesFromText(rawText, sites)
        batchCandidates = extracted
        batchSelectedMap.clear()
        batchStatusMap.clear()
        extracted.forEach { item ->
            batchSelectedMap[item.url] = !item.alreadyExists
            if (item.alreadyExists) batchStatusMap[item.url] = "已接入"
        }
        batchProgressText = if (extracted.isEmpty()) {
            "$sourceDesc 中未识别到有效的 http/https 网站地址"
        } else {
            "从 $sourceDesc 共识别出 ${extracted.size} 个网站，可全选或单选后发送给 AI 解析"
        }
        showBatchSiteDialog = true
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                val text = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                ingestRawSiteText(text, "本地文件")
            }.onFailure { e ->
                statusTip = "读取文件失败：${e.message}"
            }
        }
    }

    val qrBitmap = remember(lanPushRunning) {
        if (lanPushRunning) QrCodeGenerator.generate(app.getLanPushUrl(), 360) else null
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaObsidian)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "设置",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = CinemaWhite
                )
                statusTip?.let {
                    Text(it, color = CinemaAmber, fontSize = 12.sp)
                }
            }
        }

        // 分组 1：AI 建源引擎（点击弹精致配置框，不再把三个大输入框堆在首页）
        item {
            SettingsGroup(title = "AI 建源引擎") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            editBaseUrl = initCfg.baseUrl
                            editApiKey = initCfg.apiKey
                            editModel = initCfg.model
                            showAiConfigDialog = true
                        }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(CinemaCoral.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = CinemaCoral, modifier = Modifier.size(19.dp))
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("AI 接口配置", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = CinemaWhite)
                        Text(
                            text = if (initCfg.apiKey.isNotBlank()) "${initCfg.model} · 已配置密钥" else "未配置 API Key（支持 DeepSeek / 豆包）",
                            fontSize = 12.sp,
                            color = if (initCfg.apiKey.isNotBlank()) CinemaAmber else CinemaSilver
                        )
                    }
                    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = CinemaSilver)
                }
                HorizontalDivider(thickness = 0.5.dp, color = CinemaHairline, modifier = Modifier.padding(horizontal = 16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            showBatchSiteDialog = true
                        }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(CinemaCoral.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, tint = CinemaCoral, modifier = Modifier.size(19.dp))
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("导入网站文件 · 批量 AI 解析", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = CinemaWhite)
                        Text("选 TXT/MD/JSON 文件或粘贴文本，自动提网址并勾选送 AI", fontSize = 12.sp, color = CinemaSilver)
                    }
                    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = CinemaSilver)
                }
                HorizontalDivider(thickness = 0.5.dp, color = CinemaHairline, modifier = Modifier.padding(horizontal = 16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            scope.launch {
                                val n = withContext(Dispatchers.IO) { app.siteStore.importVerifiedSamples() }
                                statusTip = "已离线重新导入全部 $n 个高速片源（0 费用）"
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(CinemaElevated),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, tint = CinemaWhite, modifier = Modifier.size(18.dp))
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("重新导入全部已发现片源", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = CinemaWhite)
                        Text("一键导入全部 36 个高可用高速在线站", fontSize = 12.sp, color = CinemaSilver)
                    }
                    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = CinemaSilver)
                }
            }
        }

        // 分组 2：TV 大屏与扫码传网址
        item {
            SettingsGroup(title = "TV 大屏互联") {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(CinemaElevated),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.QrCode2, contentDescription = null, tint = CinemaWhite, modifier = Modifier.size(19.dp))
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("局域网扫码传网址", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = CinemaWhite)
                            Text("电视端免遥控器打字，同 WiFi 扫码推送", fontSize = 12.sp, color = CinemaSilver)
                        }
                        CinemaSwitch(checked = lanPushRunning, onCheckedChange = { app.setLanPushEnabled(it) })
                    }
                    if (lanPushRunning) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = CinemaElevated,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                qrBitmap?.let { bmp ->
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(Color.White)
                                            .padding(8.dp)
                                    ) {
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = "扫码推送网址",
                                            modifier = Modifier.size(152.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = app.getLanPushUrl(),
                                    color = CinemaWhite,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                                Text(lanPushStatus, color = CinemaSilver, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }

        // 分组 3：观影、网络与隐私
        item {
            SettingsGroup(title = "观影与网络") {
                SettingToggleRow(
                    title = "AI 自动识别片头片尾",
                    subtitle = "三层引擎：弹幕空降语义 + AniSkip + 跨集声纹/分片指纹比对",
                    checked = autoSkipIntroOutro,
                    onCheckedChange = { app.siteStore.setAutoSkipIntroOutro(it) }
                )
                HorizontalDivider(thickness = 0.5.dp, color = CinemaHairline, modifier = Modifier.padding(horizontal = 16.dp))
                SettingToggleRow(
                    title = "端侧 AI 画面水印识别（纯净度排序）",
                    subtitle = "前 3 分钟无感抽帧 OCR，自动标出棋牌/直播水印并降权，纯净源优先",
                    checked = watermarkOcrEnabled,
                    onCheckedChange = { app.siteStore.setWatermarkOcrEnabled(it) }
                )
                HorizontalDivider(thickness = 0.5.dp, color = CinemaHairline, modifier = Modifier.padding(horizontal = 16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showWatermarkKeywordsDialog = true }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("广告水印识别词库（预设 + 自定义）", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = CinemaWhite)
                        Text(
                            "已启用 ${watermarkKeywords.size} 个关键词 · 点击添加或删改自定义广告词",
                            fontSize = 12.sp,
                            color = CinemaAmber
                        )
                    }
                    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = CinemaSilver)
                }
                HorizontalDivider(thickness = 0.5.dp, color = CinemaHairline, modifier = Modifier.padding(horizontal = 16.dp))
                SettingToggleRow(
                    title = "HLS 贴片广告切片过滤",
                    subtitle = "播放 .m3u8 时自动剔除色情/赌博广告片段",
                    checked = m3u8FilterOn,
                    onCheckedChange = {
                        m3u8FilterOn = it
                        app.m3u8AdFilterEnabled = it
                    }
                )
                HorizontalDivider(thickness = 0.5.dp, color = CinemaHairline, modifier = Modifier.padding(horizontal = 16.dp))
                SettingToggleRow(
                    title = "DoH 加密 DNS（AliDNS）",
                    subtitle = "防止运营商 DNS 污染导致部分网站打不开",
                    checked = dohEnabled,
                    onCheckedChange = { app.siteStore.setDohEnabled(it) }
                )
                HorizontalDivider(thickness = 0.5.dp, color = CinemaHairline, modifier = Modifier.padding(horizontal = 16.dp))
                SettingToggleRow(
                    title = "无痕观影模式",
                    subtitle = "开启后不再记录新的播放历史",
                    checked = incognitoMode,
                    onCheckedChange = { app.siteStore.setIncognitoMode(it) }
                )
            }
        }

        // 分组 3.5：全链路诊断日志（建源识别 / 详情解析 / 播放错误 / 自愈 / OCR 水印全记录）
        item {
            val errCount = remember(diagLogs) { diagLogs.count { it.level == LogLevel.ERROR } }
            val warnCount = remember(diagLogs) { diagLogs.count { it.level == LogLevel.WARN } }
            SettingsGroup(title = "诊断与全链路日志") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showDiagLogDialog = true }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("全链路运行与建源日志", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = CinemaWhite)
                        Text(
                            "共 ${diagLogs.size} 条记录（异常 $errCount · 警告 $warnCount）· 区分 AI 规则 / 软件解析 / 站点故障，支持一键复制导出",
                            fontSize = 12.sp,
                            color = if (errCount > 0) CinemaCoral else CinemaSilver
                        )
                    }
                    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = CinemaSilver)
                }
            }
        }

        // 分组 4：数据备份与恢复（支持导出 .json 文件 / 直接分享文件 / 选文件导入，彻底告别剪贴板字数截断）
        item {
            SettingsGroup(title = "片源备份（文件导出 / 分享，换机免重花 AI 额度）") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color.White,
                            modifier = Modifier.weight(1f).clickable {
                                val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date())
                                exportBackupFileLauncher.launch("ai_videoshell_sites_$stamp.json")
                            }
                        ) {
                            Box(modifier = Modifier.padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
                                Text("导出为 JSON 文件", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = CinemaCoral,
                            modifier = Modifier.weight(1f).clickable {
                                shareBackupJsonFile()
                            }
                        ) {
                            Box(modifier = Modifier.padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
                                Text("直接分享文件", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = CinemaElevated,
                            modifier = Modifier.weight(1f).clickable {
                                importBackupFileLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                            }
                        ) {
                            Box(modifier = Modifier.padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
                                Text("选择文件导入恢复", color = CinemaWhite, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = CinemaElevated.copy(alpha = 0.7f),
                            modifier = Modifier.weight(0.65f).clickable {
                                importJsonText = ""
                                showImportDialog = true
                            }
                        ) {
                            Box(modifier = Modifier.padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
                                Text("粘贴文本恢复", color = CinemaSilver, fontWeight = FontWeight.Medium, fontSize = 12.sp)
                            }
                        }
                    }
                    Text(
                        text = "提示：直接导出或微信/QQ分享 .json 文件，无剪贴板字数上限，安卓/苹果后续备份通用。",
                        fontSize = 11.sp,
                        color = CinemaSilver
                    )
                }
            }
        }

        // 分组 5：已开启站点管理（含一键测速排序 & 手动置顶 & 开关停用）
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "已开启片源（${activeSites.size} · 自动按视频速度排）",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = CinemaSilver
                )
                TextButton(
                    enabled = !testingSpeed && sites.size >= 2,
                    onClick = {
                        scope.launch {
                            app.siteStore.silentBenchmarkAllSiteVideos(app.okHttpClient, app.applicationContext, force = true)
                            statusTip = "已完成全站测速：正常源已排序，停服源已自动移入关闭列表"
                        }
                    }
                ) {
                    Text(if (testingSpeed) "测速中..." else "一键测速排序", color = CinemaCoral, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        items(activeSites, key = { it.id }) { site ->
            val spd = siteSpeeds[site.id]
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = CinemaCard,
                modifier = Modifier.fillMaxWidth().border(0.5.dp, CinemaHairline, RoundedCornerShape(14.dp))
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(site.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = CinemaWhite)
                            if (spd != null) {
                                val totalPlays = spd.playSuccessCount + spd.playFailCount
                                val badgeColor = when {
                                    !spd.available -> Color(0xFFFF4D4F)
                                    spd.watermarkState == 2 -> Color(0xFFF5A623)
                                    totalPlays >= 2 && spd.playSuccessRatePct < 50 -> Color(0xFFFF4D4F)
                                    spd.isVideoMeasured && spd.videoStartupMs < 1800L -> Color(0xFF22C55E)
                                    else -> CinemaAmber
                                }
                                val rateStr = if (totalPlays > 0) " · 可播 ${spd.playSuccessCount}/${totalPlays}(${spd.playSuccessRatePct}%)" else ""
                                val wmStr = when (spd.watermarkState) {
                                    1 -> " · 纯净无广"
                                    2 -> " · ${spd.watermarkNote.ifBlank { "含广告水印" }}"
                                    else -> ""
                                }
                                val txt = when {
                                    !spd.available -> spd.failReason.ifBlank { "网络波动" }
                                    spd.isVideoMeasured -> "起播 ${spd.videoStartupMs}ms$rateStr$wmStr"
                                    else -> "站点 ${spd.latencyMs}ms$rateStr$wmStr"
                                }
                                Text(
                                    text = txt,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = badgeColor
                                )
                            }
                        }
                        Text(site.baseUrl, fontSize = 12.sp, color = CinemaSilver)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = {
                            manualTagSite = site
                            manualTagNote = siteSpeeds[site.id]?.watermarkNote.orEmpty()
                        }) {
                            Text("标注", fontSize = 12.sp, color = CinemaAmber)
                        }
                        TextButton(onClick = {
                            app.siteStore.pinSiteToTop(site.id)
                            statusTip = "已置顶：${site.name}"
                        }) {
                            Text("置顶", fontSize = 12.sp, color = CinemaSilver)
                        }
                        TextButton(onClick = {
                            app.siteStore.setSiteDisabled(site.id, true, "手动关闭")
                            statusTip = "已关闭：${site.name}"
                        }) {
                            Text("关闭", fontSize = 12.sp, color = CinemaSilver)
                        }
                    }
                }
            }
        }

        // 分组 6：已自动关闭 / 停服站点（不占首页与搜索带宽，可随时查看原因、重新启用或一键清理）
        if (disabledSites.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 4.dp, top = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "已关闭 / 停服片源（${disabledSites.size} · 首页已自动隐藏）",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFFF4D4F)
                    )
                    TextButton(onClick = {
                        val targets = disabledSites.toList()
                        scope.launch(Dispatchers.IO) {
                            targets.forEach { app.siteStore.deleteSite(it.id) }
                            withContext(Dispatchers.Main) {
                                statusTip = "已一键清理 ${targets.size} 个失效/停服站点"
                            }
                        }
                    }) {
                        Text("一键清理失效站", color = Color(0xFFFF4D4F), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            items(disabledSites, key = { "dis_${it.id}" }) { site ->
                val reason = siteSpeeds[site.id]?.failReason.orEmpty().ifBlank { "已停用" }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = CinemaCard.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth().border(0.5.dp, CinemaHairline, RoundedCornerShape(14.dp))
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(site.name, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = CinemaSilver)
                                Text(reason, fontSize = 11.sp, color = Color(0xFFFF4D4F))
                            }
                            Text(site.baseUrl, fontSize = 11.sp, color = CinemaSilver.copy(alpha = 0.65f))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = {
                                app.siteStore.setSiteDisabled(site.id, false)
                                statusTip = "已重新启用：${site.name}"
                            }) {
                                Text("启用", fontSize = 12.sp, color = CinemaCoral)
                            }
                            IconButton(onClick = {
                                app.siteStore.deleteSite(site.id)
                                statusTip = "已彻底移除：${site.name}"
                            }) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "删除", tint = CinemaSilver)
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }

    // AI 接口弹窗配置
    if (showAiConfigDialog) {
        AlertDialog(
            containerColor = CinemaCard,
            onDismissRequest = { showAiConfigDialog = false },
            title = { Text("配置 AI 建源接口", color = CinemaWhite, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = editBaseUrl,
                        onValueChange = { editBaseUrl = it },
                        label = { Text("API BaseURL") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editApiKey,
                        onValueChange = { editApiKey = it },
                        label = { Text("API Key（sk-...）") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editModel,
                        onValueChange = { editModel = it },
                        label = { Text("模型名称（如 deepseek-chat）") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    // 自动从 /models 拉取可用模型名称
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = CinemaCoral.copy(alpha = 0.16f),
                            modifier = Modifier.clickable(enabled = !fetchingModels) {
                                fetchingModels = true
                                modelFetchTip = null
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) {
                                        AiSiteAnalyzer.fetchAvailableModels(editBaseUrl, editApiKey, app.okHttpClient)
                                    }
                                    fetchingModels = false
                                    res.onSuccess { list ->
                                        fetchedModels = list
                                        if (editModel.isBlank() || editModel !in list) {
                                            editModel = list.firstOrNull { it.contains("chat", true) } ?: list.first()
                                        }
                                        modelFetchTip = "已获取到 ${list.size} 个可用模型，点击即可选用"
                                    }.onFailure { e ->
                                        modelFetchTip = "获取失败：${e.message}"
                                    }
                                }
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (fetchingModels) {
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = CinemaCoral)
                                }
                                Text(
                                    text = if (fetchingModels) "正在拉取模型..." else "自动获取模型列表",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = CinemaCoral
                                )
                            }
                        }
                    }
                    modelFetchTip?.let {
                        Text(it, fontSize = 11.sp, color = CinemaAmber)
                    }
                    if (fetchedModels.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            fetchedModels.take(12).forEach { m ->
                                val isSel = m == editModel
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (isSel) CinemaCoral else CinemaElevated,
                                    modifier = Modifier.clickable { editModel = m }
                                ) {
                                    Text(
                                        text = m,
                                        fontSize = 11.sp,
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isSel) Color.White else CinemaWhite,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    app.siteStore.saveApiConfig(editBaseUrl, editApiKey, editModel)
                    initCfg = app.siteStore.getApiConfig()
                    statusTip = "AI 接口配置已保存"
                    showAiConfigDialog = false
                }) {
                    Text("保存", color = CinemaCoral, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAiConfigDialog = false }) {
                    Text("取消", color = CinemaSilver)
                }
            }
        )
    }

    // 批量导入网站文件 → 自动识别 → 一键全选/单选 → 发送 AI 解析弹窗
    if (showBatchSiteDialog) {
        val selectedList = batchCandidates.filter { batchSelectedMap[it.url] == true }
        val allChecked = batchCandidates.isNotEmpty() && batchCandidates.all { batchSelectedMap[it.url] == true }

        AlertDialog(
            containerColor = CinemaCard,
            onDismissRequest = { if (!batchRunning) showBatchSiteDialog = false },
            title = { Text("批量导入网站 · AI 解析建源", color = CinemaWhite, fontWeight = FontWeight.Bold, fontSize = 17.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color.White,
                            modifier = Modifier.weight(1f).clickable(enabled = !batchRunning) {
                                filePickerLauncher.launch(arrayOf("text/*", "application/json", "*/*"))
                            }
                        ) {
                            Box(modifier = Modifier.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                                Text("选择本地文件", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = CinemaElevated,
                            modifier = Modifier.weight(1f).clickable(enabled = !batchRunning) {
                                showPasteUrlsBox = !showPasteUrlsBox
                            }
                        ) {
                            Box(modifier = Modifier.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                                Text(if (showPasteUrlsBox) "收起粘贴框" else "粘贴网址文本", color = CinemaWhite, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                            }
                        }
                    }

                    if (showPasteUrlsBox) {
                        OutlinedTextField(
                            value = pasteUrlsInput,
                            onValueChange = { pasteUrlsInput = it },
                            placeholder = { Text("粘贴包含多个网址的文本（每行一个或任意混排均可自动识别）") },
                            minLines = 3,
                            maxLines = 5,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = CinemaCoral.copy(alpha = 0.2f),
                            modifier = Modifier.clickable {
                                ingestRawSiteText(pasteUrlsInput, "粘贴文本")
                                showPasteUrlsBox = false
                            }
                        ) {
                            Text(
                                text = "立即识别全部网址",
                                color = CinemaCoral,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }

                    batchProgressText?.let {
                        Text(it, fontSize = 12.sp, color = CinemaAmber)
                    }

                    if (batchCandidates.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "已选 ${selectedList.size} / ${batchCandidates.size} 个",
                                fontSize = 12.sp,
                                color = CinemaSilver
                            )
                            Text(
                                text = if (allChecked) "取消全选" else "一键全选",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = CinemaCoral,
                                modifier = Modifier.clickable(enabled = !batchRunning) {
                                    val target = !allChecked
                                    batchCandidates.forEach { batchSelectedMap[it.url] = target }
                                }
                            )
                        }

                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(batchCandidates, key = { it.url }) { item ->
                                val checked = batchSelectedMap[item.url] == true
                                val st = batchStatusMap[item.url]
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = CinemaElevated,
                                    modifier = Modifier.fillMaxWidth().clickable(enabled = !batchRunning) {
                                        batchSelectedMap[item.url] = !checked
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Checkbox(
                                            checked = checked,
                                            enabled = !batchRunning,
                                            onCheckedChange = { batchSelectedMap[item.url] = it },
                                            colors = CheckboxDefaults.colors(checkedColor = CinemaCoral)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text(item.label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = CinemaWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                if (item.isMacCmsApi) {
                                                    Text("免额度直连", fontSize = 10.sp, color = Color(0xFF22C55E))
                                                }
                                            }
                                            Text(item.url, fontSize = 11.sp, color = CinemaSilver, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            st?.let {
                                                Text(
                                                    text = it,
                                                    fontSize = 10.sp,
                                                    color = when {
                                                        it.startsWith("✅") -> Color(0xFF22C55E)
                                                        it.startsWith("❌") -> Color(0xFFFF4D4F)
                                                        else -> CinemaAmber
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else if (!showPasteUrlsBox) {
                        Text(
                            text = "支持导入 TXT / Markdown / JSON / CSV 任意文本文件，系统会自动提取其中的所有视频网站，支持单选或一键全选后交给 AI 自动解析并添加为播放源。",
                            fontSize = 12.sp,
                            color = CinemaSilver
                        )
                    }
                }
            },
            confirmButton = {
                if (batchRunning) {
                    TextButton(onClick = {
                        batchJob?.cancel()
                        batchRunning = false
                        batchProgressText = "已手动停止批量解析"
                    }) {
                        Text("停止解析", color = Color(0xFFFF4D4F), fontWeight = FontWeight.Bold)
                    }
                } else {
                    TextButton(
                        enabled = selectedList.isNotEmpty(),
                        onClick = {
                            batchRunning = true
                            batchJob = scope.launch {
                                var okCount = 0
                                selectedList.forEachIndexed { idx, cand ->
                                    batchProgressText = "正在解析 (${idx + 1}/${selectedList.size})：${cand.label}..."
                                    batchStatusMap[cand.url] = "解析中..."
                                    val res = withContext(Dispatchers.IO) {
                                        AiSiteAnalyzer.smartOnboardCandidate(cand, app.okHttpClient, app.siteStore, app.applicationContext)
                                    }
                                    if (res.success) {
                                        okCount++
                                        batchStatusMap[cand.url] = "✅ ${res.message}"
                                        batchSelectedMap[cand.url] = false
                                    } else {
                                        batchStatusMap[cand.url] = "❌ ${res.message}"
                                    }
                                }
                                batchRunning = false
                                batchProgressText = "批量解析完成：成功入库 $okCount / ${selectedList.size} 个播放源！"
                                statusTip = "批量导入完成：新增 $okCount 个播放源"
                            }
                        }
                    ) {
                        Text("发送给 AI 解析 (${selectedList.size})", color = CinemaCoral, fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = {
                TextButton(enabled = !batchRunning, onClick = { showBatchSiteDialog = false }) {
                    Text("关闭", color = CinemaSilver)
                }
            }
        )
    }

    // 粘贴恢复备份弹窗
    if (showImportDialog) {
        AlertDialog(
            containerColor = CinemaCard,
            onDismissRequest = { showImportDialog = false },
            title = { Text("恢复站点备份", color = CinemaWhite, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = importJsonText,
                    onValueChange = { importJsonText = it },
                    placeholder = { Text("粘贴之前导出的 JSON 备份内容...") },
                    minLines = 5,
                    maxLines = 8,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    runCatching {
                        val n = app.siteStore.importAllSitesJson(importJsonText)
                        statusTip = "已恢复 $n 个影视片源"
                        showImportDialog = false
                    }.onFailure { e ->
                        statusTip = "备份格式错误：${e.message}"
                    }
                }) {
                    Text("立即恢复", color = CinemaCoral, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) {
                    Text("取消", color = CinemaSilver)
                }
            }
        )
    }
    if (showWatermarkKeywordsDialog) {
        AlertDialog(
            onDismissRequest = { showWatermarkKeywordsDialog = false },
            containerColor = CinemaCard,
            titleContentColor = CinemaWhite,
            textContentColor = CinemaSilver,
            title = { Text("广告水印识别词库（${watermarkKeywords.size} 个）", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "已内置常见棋牌/博彩/低俗直播预设词；遇到稀奇古怪的广告文字可直接添加（支持逗号或换行一次添加多个）：",
                        fontSize = 12.sp,
                        color = CinemaSilver
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = newWatermarkKeyword,
                            onValueChange = { newWatermarkKeyword = it },
                            placeholder = { Text("如：某某娱乐、加微领红包", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = CinemaCoral,
                            modifier = Modifier.clickable {
                                val added = app.siteStore.addWatermarkKeywords(newWatermarkKeyword)
                                if (added > 0) {
                                    statusTip = "已添加 $added 个自定义广告水印词"
                                    newWatermarkKeyword = ""
                                }
                            }
                        ) {
                            Text(
                                "添加",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                            )
                        }
                    }
                    LazyColumn(modifier = Modifier.heightIn(max = 260.dp)) {
                        item {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                watermarkKeywords.forEach { kw ->
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = CinemaElevated,
                                        modifier = Modifier
                                            .border(0.5.dp, CinemaHairline, RoundedCornerShape(999.dp))
                                            .clickable { app.siteStore.removeWatermarkKeyword(kw) }
                                    ) {
                                        Text(
                                            text = "$kw  ×",
                                            color = CinemaWhite,
                                            fontSize = 12.sp,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Text("提示：点击任意词条上的「×」即可移除", fontSize = 11.sp, color = CinemaSilver.copy(alpha = 0.75f))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    app.siteStore.resetWatermarkKeywords()
                    statusTip = "已恢复全部内置预设广告词库"
                }) {
                    Text("恢复预设", color = CinemaAmber)
                }
            },
            confirmButton = {
                TextButton(onClick = { showWatermarkKeywordsDialog = false }) {
                    Text("完成", color = CinemaCoral, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (showDiagLogDialog) {
        val timeFmt = remember { java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.CHINA) }
        val filteredLogs = remember(diagLogs, diagFilter) {
            when (diagFilter) {
                "ERR" -> diagLogs.filter { it.level != LogLevel.INFO }
                "ONBOARD" -> diagLogs.filter { it.category == LogCategory.ONBOARD }
                "PLAY" -> diagLogs.filter { it.category == LogCategory.DETAIL || it.category == LogCategory.PLAY }
                "HEAL" -> diagLogs.filter { it.category == LogCategory.SELF_HEAL || it.category == LogCategory.OCR }
                else -> diagLogs
            }
        }
        AlertDialog(
            onDismissRequest = { showDiagLogDialog = false },
            containerColor = CinemaCard,
            titleContentColor = CinemaWhite,
            textContentColor = CinemaSilver,
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("全链路诊断日志（${filteredLogs.size}）", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = CinemaCoral,
                            modifier = Modifier.clickable {
                                val report = AppDiagnosticLog.exportDiagnosticReport()
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("AI影壳诊断日志", report))
                                statusTip = "已复制完整诊断报告（含按站异常归因 + 最近200条流水）到剪贴板"
                            }
                        ) {
                            Text("复制报告", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp))
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = CinemaElevated,
                            modifier = Modifier.clickable {
                                AppDiagnosticLog.clear()
                                statusTip = "诊断日志已清空"
                            }
                        ) {
                            Text("清空", color = CinemaSilver, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp))
                        }
                    }
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            "ALL" to "全部",
                            "ERR" to "仅异常/警告",
                            "ONBOARD" to "建源识别",
                            "PLAY" to "详情与播放",
                            "HEAL" to "自愈/OCR"
                        ).forEach { (key, label) ->
                            val sel = diagFilter == key
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (sel) CinemaCoral else CinemaElevated,
                                modifier = Modifier.clickable { diagFilter = key }
                            ) {
                                Text(
                                    label,
                                    color = if (sel) Color.White else CinemaSilver,
                                    fontSize = 11.sp,
                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                    if (filteredLogs.isEmpty()) {
                        Text("暂无此类日志记录", fontSize = 12.sp, color = CinemaSilver, modifier = Modifier.padding(vertical = 20.dp))
                    } else {
                        LazyColumn(
                            modifier = Modifier.heightIn(max = 360.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(filteredLogs.take(200)) { log ->
                                val lvColor = when (log.level) {
                                    LogLevel.ERROR -> Color(0xFFFCA5A5)
                                    LogLevel.WARN -> CinemaAmber
                                    LogLevel.INFO -> CinemaSilver
                                }
                                val faultLabel = when (log.faultType) {
                                    "AI_SCHEMA" -> "🤖AI规则"
                                    "APP_PARSER" -> "🔧软件解析"
                                    "SITE_NET" -> "🌐站点/反爬"
                                    "OK" -> "✅正常"
                                    else -> ""
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = CinemaElevated,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = "${timeFmt.format(java.util.Date(log.ts))} [${log.category.label}] ${log.site} $faultLabel",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = lvColor
                                        )
                                        Text(log.message, fontSize = 12.sp, color = CinemaWhite)
                                        if (log.detail.isNotBlank()) {
                                            Text(
                                                log.detail,
                                                fontSize = 10.sp,
                                                color = CinemaSilver.copy(alpha = 0.8f),
                                                maxLines = 3,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDiagLogDialog = false }) {
                    Text("关闭", color = CinemaCoral, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    manualTagSite?.let { targetSite ->
        AlertDialog(
            onDismissRequest = { manualTagSite = null },
            containerColor = CinemaCard,
            titleContentColor = CinemaWhite,
            textContentColor = CinemaSilver,
            title = { Text("人工标注：${targetSite.name}", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("人工标注将立即生效并覆盖自动 OCR 结果，同时联动首页与播放页权重排序：", fontSize = 12.sp, color = CinemaSilver)
                    OutlinedTextField(
                        value = manualTagNote,
                        onValueChange = { manualTagNote = it },
                        label = { Text("可选备注（如：片头贴片 / 棋牌跑马灯 / 纯净无广）", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("含片头广告", "含棋牌水印", "含低俗直播", "含跑马灯广告").forEach { preset ->
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = CinemaElevated,
                                modifier = Modifier.clickable { manualTagNote = preset }
                            ) {
                                Text(preset, color = CinemaAmber, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                            }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFF22C55E).copy(alpha = 0.22f),
                            modifier = Modifier.weight(1f).clickable {
                                app.siteStore.setManualWatermarkTag(targetSite.id, 1, "纯净无广")
                                statusTip = "已人工标注「${targetSite.name}」为纯净无广（已提权）"
                                manualTagSite = null
                            }
                        ) {
                            Box(modifier = Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                                Text("✓ 标为纯净无广", color = Color(0xFF4ADE80), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFFEF4444).copy(alpha = 0.22f),
                            modifier = Modifier.weight(1f).clickable {
                                val note = manualTagNote.trim().ifBlank { "含广告水印" }
                                app.siteStore.setManualWatermarkTag(targetSite.id, 2, note)
                                statusTip = "已人工标注「${targetSite.name}」为 $note（已降权）"
                                manualTagSite = null
                            }
                        ) {
                            Box(modifier = Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                                Text("⚠ 标为有广告", color = Color(0xFFFCA5A5), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    app.siteStore.setManualWatermarkTag(targetSite.id, 0)
                    statusTip = "已清除「${targetSite.name}」的广告/纯净标注"
                    manualTagSite = null
                }) {
                    Text("清除标注", color = CinemaSilver)
                }
            },
            confirmButton = {
                TextButton(onClick = { manualTagSite = null }) {
                    Text("取消", color = CinemaCoral)
                }
            }
        )
    }
}

@Composable
private fun SettingsGroup(
    title: String,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = CinemaSilver,
            modifier = Modifier.padding(start = 4.dp)
        )
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = CinemaCard,
            modifier = Modifier.fillMaxWidth().border(0.5.dp, CinemaHairline, RoundedCornerShape(16.dp))
        ) {
            Column { content() }
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = CinemaWhite)
            Text(subtitle, fontSize = 12.sp, color = CinemaSilver)
        }
        CinemaSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun CinemaSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = CinemaCoral,
            uncheckedThumbColor = CinemaSilver,
            uncheckedTrackColor = CinemaElevated,
            uncheckedBorderColor = Color.Transparent
        )
    )
}
