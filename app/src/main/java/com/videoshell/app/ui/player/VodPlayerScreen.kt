package com.videoshell.app.ui.player

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.util.Log
import android.util.Rational
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import coil.compose.AsyncImage
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.videoshell.app.VideoShellApp
import com.videoshell.app.core.ai.AiSiteRunner
import com.videoshell.app.core.ai.CrossSiteTitleMatcher
import com.videoshell.app.core.ai.DanmakuItem
import com.videoshell.app.core.ai.HiddenWebViewBridge
import com.videoshell.app.core.ai.PlaybackCapabilities
import com.videoshell.app.core.ai.ResolvedStream
import com.videoshell.app.core.ai.SkipConfig
import com.videoshell.app.core.ai.StoredSite
import com.videoshell.app.core.ai.VodCard
import com.videoshell.app.core.ai.VodDetail
import com.videoshell.app.core.log.AppDiagnosticLog
import com.videoshell.app.core.log.LogCategory
import com.videoshell.app.core.player.AdFilteringHlsParserFactory
import com.videoshell.app.core.player.DetectedSkipPoint
import com.videoshell.app.core.player.IntroOutroDetector
import com.videoshell.app.core.player.StreamCacheManager
import com.videoshell.app.core.player.VideoWatermarkOcrGuard
import com.videoshell.app.core.tv.DlnaCaster
import com.videoshell.app.core.tv.DlnaDevice
import com.videoshell.app.ui.theme.CinemaAmber
import com.videoshell.app.ui.theme.CinemaCard
import com.videoshell.app.ui.theme.CinemaCoral
import com.videoshell.app.ui.theme.CinemaElevated
import com.videoshell.app.ui.theme.CinemaHairline
import com.videoshell.app.ui.theme.CinemaObsidian
import com.videoshell.app.ui.theme.CinemaSilver
import com.videoshell.app.ui.theme.CinemaWhite
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

/**
 * 全能原生影视播放器：
 * 并发测速选最快源 + 断流自动切备线 + 断点续播 + 自动连播下集 + 跳过片头尾 + 正倒序选集
 * + 长按 2x 倍速 + 定时关闭 + 画中画(PiP) + DLNA 投屏 + 跨站同名换源 + 弹幕外观设置 + 外部播放器(MPV/VLC)
 */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun VodPlayerScreen(
    app: VideoShellApp,
    site: StoredSite,
    card: VodCard,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    val activity = remember(context) { context.findActivity() }
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val scope = rememberCoroutineScope()

    val allSites by app.siteStore.sites.collectAsState()
    val siteSpeeds by app.siteStore.siteSpeeds.collectAsState()
    val dmSettings by app.siteStore.danmakuSettings.collectAsState()
    val incognitoMode by app.siteStore.incognitoMode.collectAsState()
    val autoSkipEnabled by app.siteStore.autoSkipIntroOutro.collectAsState()
    val watermarkOcrEnabled by app.siteStore.watermarkOcrEnabled.collectAsState()
    var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }

    // 支持播放页内无缝跨站换源
    var activeSite by remember(site.id) { mutableStateOf(site) }
    var activeCard by remember(card.id) { mutableStateOf(card) }
    var carryOverPosMs by remember { mutableLongStateOf(0L) }
    var carryOverEpIdx by remember { mutableIntStateOf(-1) }
    var webViewHealedCurrentSite by remember(activeSite.id, activeCard.id) { mutableStateOf(false) }
    var aiSkipHint by remember(activeSite.id, activeCard.id) { mutableStateOf<DetectedSkipPoint?>(null) }
    var aiSkipRunning by remember(activeSite.id, activeCard.id) { mutableStateOf(false) }

    val runner = remember(activeSite.id) { AiSiteRunner(activeSite.schema, app.okHttpClient, app.applicationContext) }
    val isFavorite by app.repository.observeIsFavorite(activeSite.id, activeCard.id).collectAsState(initial = false)

    var detail by remember { mutableStateOf<VodDetail?>(null) }
    var currentStream by remember { mutableStateOf<ResolvedStream?>(null) }
    var caps by remember { mutableStateOf(PlaybackCapabilities()) }
    var danmakuList by remember { mutableStateOf<List<DanmakuItem>>(emptyList()) }
    var selectedSourceIdx by remember { mutableIntStateOf(0) }
    var selectedEpIdx by remember { mutableIntStateOf(0) }
    var reverseOrder by remember { mutableStateOf(false) }

    var skipConfig by remember(activeSite.id, activeCard.id) {
        mutableStateOf(app.siteStore.getSkipConfig(activeSite.id, activeCard.id))
    }

    var loadingTip by remember { mutableStateOf("正在极速起播...") }
    var firstFrameRendered by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(false) }
    var isFullscreen by remember { mutableStateOf(false) }
    var isLocked by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(false) }
    var isActuallyPlaying by remember { mutableStateOf(false) }
    var isLongPressFast by remember { mutableStateOf(false) }
    var posMs by remember { mutableLongStateOf(0L) }
    var durMs by remember { mutableLongStateOf(0L) }
    var isSeeking by remember { mutableStateOf(false) }
    var seekDraftMs by remember { mutableLongStateOf(0L) }
    var seekGuardUntilMs by remember { mutableLongStateOf(0L) }
    var speed by remember { mutableFloatStateOf(1.0f) }
    var danmakuOn by remember { mutableStateOf(true) }
    var resizeModeIdx by remember { mutableIntStateOf(0) }
    var hudText by remember { mutableStateOf<String?>(null) }
    // 左右侧可视化亮度 / 音量调节状态（0f..1f）
    var brightnessLevel by remember {
        mutableFloatStateOf(
            activity?.window?.attributes?.screenBrightness?.takeIf { it in 0.05f..1.0f } ?: 0.55f
        )
    }
    var volumeLevel by remember {
        val maxV = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        mutableFloatStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxV)
    }
    var activeAdjustHud by remember { mutableStateOf<String?>(null) } // "brightness" | "volume" | null

    // 定时关闭（剩余秒数，0 = 关闭）
    var sleepTimerRemainSec by remember { mutableIntStateOf(0) }

    // 跨站同名候选项
    var crossSiteMatches by remember { mutableStateOf<List<Pair<StoredSite, VodCard>>>(emptyList()) }
    var crossSiteSearching by remember { mutableStateOf(false) }

    // DLNA 投屏设备列表
    var dlnaDevices by remember { mutableStateOf<List<DlnaDevice>>(emptyList()) }
    var dlnaScanning by remember { mutableStateOf(false) }

    // 底部弹出选择面板（quality / source / episodes / more / dlna）
    var activeSheet by remember { mutableStateOf<String?>(null) }
    var pendingSeekMs by remember { mutableLongStateOf(0L) }
    var prepareStartMs by remember { mutableLongStateOf(0L) }
    val screenEnterMs = remember(activeSite.id, activeCard.id) { System.currentTimeMillis() }
    var firstFrameBenchLogged by remember(activeSite.id, activeCard.id) { mutableStateOf(false) }
    var epSwitchStartMs by remember { mutableLongStateOf(0L) }
    var failedSourceIndices by remember { mutableStateOf(setOf<Int>()) }
    var autoFailoverTriedSites by remember { mutableStateOf(setOf<String>()) }
    var switchJob by remember { mutableStateOf<Job?>(null) }

    val speedOptions = remember { listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f) }
    val resizeModes = remember {
        listOf(
            AspectRatioFrameLayout.RESIZE_MODE_FIT to "适应",
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM to "裁剪满屏",
            AspectRatioFrameLayout.RESIZE_MODE_FILL to "拉伸填充"
        )
    }

    // P1 全局温热复用 ExoPlayer（免去每次进片冷启 MediaCodec 与渲染线程）
    val player = remember { StreamCacheManager.acquirePlayer(context) }

    fun playResolved(stream: ResolvedStream, seekMs: Long = 0L) {
        currentStream = stream
        pendingSeekMs = seekMs
        firstFrameRendered = false
        prepareStartMs = System.currentTimeMillis()
        // P1 接入 150MB 环形 SimpleCache（已播分片自动留盘，回拖零网络等待，命中下一集预加载即刻秒出首帧）
        val factory = StreamCacheManager.buildCacheDataSourceFactory(context, app.okHttpClient, stream.headers)
        val isHls = stream.streamUrl.contains(".m3u8", ignoreCase = true)
        val mediaItem = MediaItem.Builder()
            .setUri(stream.streamUrl)
            .setMimeType(if (isHls) MimeTypes.APPLICATION_M3U8 else MimeTypes.VIDEO_MP4)
            .build()
        val source = if (isHls) {
            HlsMediaSource.Factory(factory)
                .setAllowChunklessPreparation(true)
                .setPlaylistParserFactory(AdFilteringHlsParserFactory(app.m3u8AdFilterEnabled))
                .createMediaSource(mediaItem)
        } else {
            ProgressiveMediaSource.Factory(factory).createMediaSource(mediaItem)
        }
        player.setMediaSource(source)
        player.playWhenReady = true
        player.setPlaybackSpeed(speed)
        player.prepare()
    }

    fun seekToAndPlay(targetMs: Long) {
        val safeDur = player.duration.coerceAtLeast(durMs)
        val clamped = if (safeDur > 1000L) {
            targetMs.coerceIn(0L, safeDur - 500L)
        } else {
            targetMs.coerceAtLeast(0L)
        }
        posMs = clamped
        seekDraftMs = clamped
        seekGuardUntilMs = System.currentTimeMillis() + 1500L
        if (player.playbackState == Player.STATE_IDLE) {
            player.prepare()
        }
        player.seekTo(clamped)
        player.playWhenReady = true
        player.play()
        isPlaying = true
    }

    fun switchToEpisode(sourceIdx: Int, epIdx: Int, customSeekMs: Long? = null) {
        val det = detail ?: return
        val sg = det.sources.getOrNull(sourceIdx) ?: return
        val ep = sg.episodes.getOrNull(epIdx) ?: return
        switchJob?.cancel()
        selectedSourceIdx = sourceIdx
        selectedEpIdx = epIdx
        val nextSkip = skipConfig.copy(lastEpIdx = epIdx)
        skipConfig = nextSkip
        app.siteStore.saveSkipConfig(activeSite.id, activeCard.id, nextSkip)

        // 切集时同步异步更新对应集数的弹幕
        val epDanmakuUrl = det.danmakuUrl?.replace(Regex("(episode|ep)=\\d+", RegexOption.IGNORE_CASE), "$1=${ep.epId}")
        if (!epDanmakuUrl.isNullOrBlank() && epDanmakuUrl != det.danmakuUrl) {
            scope.launch(Dispatchers.IO) {
                val items = runner.fetchDanmaku(epDanmakuUrl)
                withContext(Dispatchers.Main) { danmakuList = items }
            }
        }

        val targetSeek = customSeekMs ?: (skipConfig.introSec * 1000L)
        epSwitchStartMs = System.currentTimeMillis()
        // 若选集已是直连 .m3u8/.mp4，0ms 免探测秒切播放！
        if (ep.playUrl.contains(".m3u8", true) || ep.playUrl.contains(".mp4", true)) {
            loadingTip = ""
            playResolved(
                ResolvedStream(sg.name, ep, ep.playUrl, runner.headers, emptyList(), epDanmakuUrl, 0L, true),
                seekMs = targetSeek
            )
            hudText = buildString {
                append("${sg.name} · ${ep.title}")
                if (targetSeek > 0L && customSeekMs == null) append(" · 已跳过片头")
            }
            return
        }

        loadingTip = "正在切换至 ${sg.name} · ${ep.title}..."
        switchJob = scope.launch {
            val resolved = withContext(Dispatchers.IO) { runner.resolveAndProbe(sg.name, ep, epDanmakuUrl) }
            loadingTip = ""
            playResolved(resolved, seekMs = targetSeek)
            hudText = buildString {
                append("${sg.name} · ${ep.title} (${resolved.ttfbMs}ms)")
                if (targetSeek > 0L && customSeekMs == null) append(" · 已跳过片头")
            }
        }
    }

    // 切后台或锁屏时自动暂停（画中画模式下保持播放不中断）
    DisposableEffect(lifecycleOwner, player) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                val inPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && activity?.isInPictureInPictureMode == true
                if (!inPip) {
                    player.pause()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 监听播放器事件：自动续播定位 + 播完自动连播下一集 + 断流自动回退备用线路
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                firstFrameRendered = true
                isBuffering = false
                if (!firstFrameBenchLogged) {
                    firstFrameBenchLogged = true
                    Log.i("PerfBench", "PLAYER_CLICK_TO_FIRST_FRAME_MS=${System.currentTimeMillis() - screenEnterMs} site=${activeSite.id} title=${activeCard.title}")
                }
                if (epSwitchStartMs > 0L) {
                    val swMs = System.currentTimeMillis() - epSwitchStartMs
                    epSwitchStartMs = 0L
                    Log.i("PerfBench", "EPISODE_NEXT_SWITCH_MS=$swMs ep=${selectedEpIdx + 1}")
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isActuallyPlaying = playing
                if (playing) {
                    isPlaying = true
                    isBuffering = false
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                val st = player.playbackState
                isPlaying = playWhenReady && st != Player.STATE_ENDED && st != Player.STATE_IDLE
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING && firstFrameRendered
                isPlaying = player.playWhenReady && playbackState != Player.STATE_ENDED && playbackState != Player.STATE_IDLE
                if (playbackState == Player.STATE_READY) {
                    firstFrameRendered = true
                    isBuffering = false
                    if (prepareStartMs > 0L) {
                        val startupMs = (System.currentTimeMillis() - prepareStartMs).coerceAtLeast(50L)
                        prepareStartMs = 0L
                        val sUrl = currentStream?.streamUrl.orEmpty()
                        app.siteStore.recordRealVideoStartup(activeSite.id, startupMs, sUrl)
                        AppDiagnosticLog.i(
                            LogCategory.PLAY,
                            activeSite.name,
                            "起播成功：《${activeCard.title}》耗时 ${startupMs}ms",
                            detail = sUrl.take(120),
                            faultType = "OK"
                        )
                    }
                    if (pendingSeekMs > 0L) {
                        val seekTarget = pendingSeekMs
                        pendingSeekMs = 0L
                        val maxDur = player.duration.coerceAtLeast(0L)
                        if (maxDur == 0L || seekTarget < maxDur - 5000L) {
                            player.seekTo(seekTarget)
                            player.playWhenReady = true
                        }
                    }
                } else if (playbackState == Player.STATE_ENDED) {
                    val det = detail ?: return
                    val eps = det.sources.getOrNull(selectedSourceIdx)?.episodes.orEmpty()
                    val nextIdx = selectedEpIdx + 1
                    if (nextIdx in eps.indices) {
                        hudText = "本集已播完，自动连播下一集..."
                        switchToEpisode(selectedSourceIdx, nextIdx)
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val det = detail ?: return
                val tried = failedSourceIndices + selectedSourceIdx
                failedSourceIndices = tried
                val nextSrc = det.sources.indices.firstOrNull { it !in tried }
                if (nextSrc != null) {
                    val nextName = det.sources[nextSrc].name
                    hudText = "当前线路异常，自动切换备用线路：$nextName"
                    val safeEp = selectedEpIdx.coerceAtMost(det.sources[nextSrc].episodes.lastIndex.coerceAtLeast(0))
                    switchToEpisode(nextSrc, safeEp, customSeekMs = posMs)
                } else {
                    // 三层 0 费用自愈第 1/3 层：若为网页型站点且本次尚未重抓，先调用隐藏 WebView 在原详情页实时抓新流并自动更新站点模板！
                    val siteMode = activeSite.schema.optString("mode", "")
                    val canWebViewHeal = !webViewHealedCurrentSite &&
                        activeCard.detailUrl.startsWith("http") &&
                        !siteMode.equals("MACCMS_JSON", true) &&
                        !siteMode.equals("SOUJU3_NATIVE", true) &&
                        activeSite.id != "souju3"

                    fun runCrossSiteFailover() {
                        // 记录该站点真实播放失败，自动降低其权重沉底（连续失败 5 次自动移入关闭列表）
                        AppDiagnosticLog.e(
                            LogCategory.PLAY,
                            activeSite.name,
                            "播放出错：《${activeCard.title}》(${error.errorCodeName})",
                            detail = "streamUrl=${currentStream?.streamUrl?.take(120)}",
                            faultType = "SITE_NET"
                        )
                        app.siteStore.recordRealPlayFailure(activeSite.id, error.errorCodeName)
                        // 终极零出错自愈：本站全线异常时，自动在 200ms~1s 内流式搜索其他高速站同名影片并无缝接管播放！
                        val triedSites = autoFailoverTriedSites + activeSite.id
                        autoFailoverTriedSites = triedSites
                        val disabled = app.siteStore.disabledSiteIds.value
                        val candidates = allSites.filter { it.id !in triedSites && it.id !in disabled }.take(8)
                        if (candidates.isNotEmpty() && triedSites.size <= 3) {
                            loadingTip = "当前站视频流异常，正在自动切换其他高速站同名片源..."
                            hudText = "当前线路不可播，自动为您跨站换源中..."
                            scope.launch {
                                val targetTitle = detail?.title?.ifBlank { activeCard.title } ?: activeCard.title
                                val kw = CrossSiteTitleMatcher.buildSearchKeyword(targetTitle)
                                val sem = Semaphore(8)
                                // S1 Hedged First-Win Cancellation：首个 100 分精确同名命中即刻 cancel 其余并发请求，省掉 80% 冗余带宽！
                                val winner = runCatching {
                                    channelFlow<Pair<StoredSite, VodCard>> {
                                        candidates.forEach { st ->
                                            launch(Dispatchers.IO) {
                                                sem.withPermit {
                                                    val hit = withTimeoutOrNull(3000L) {
                                                        runCatching {
                                                            val results = AiSiteRunner(st.schema, app.okHttpClient, app.applicationContext)
                                                                .search(kw)
                                                            CrossSiteTitleMatcher.pickBestMatch(
                                                                targetTitle = targetTitle,
                                                                candidates = results,
                                                                strictAutoFailover = true
                                                            )
                                                        }.getOrNull()
                                                    }
                                                    if (hit != null) send(st to hit)
                                                }
                                            }
                                        }
                                    }.firstOrNull()
                                }.getOrNull()
                                if (winner != null) {
                                    val (st, c) = winner
                                    AppDiagnosticLog.i(
                                        LogCategory.SELF_HEAL,
                                        activeSite.name,
                                        "跨站严格同名秒切成功：→「${st.name}」《${c.title}》"
                                    )
                                    carryOverPosMs = posMs
                                    carryOverEpIdx = selectedEpIdx
                                    activeSite = st
                                    activeCard = c
                                    hudText = "已自动切换至「${st.name}」同名片源继续播放"
                                } else {
                                    loadingTip = ""
                                    hudText = "其他站点暂未找到《${targetTitle}》同名片源（${error.errorCodeName}）"
                                }
                            }
                        } else {
                            hudText = "播放出错：${error.errorCodeName}，可点「换源」尝试跨站源"
                        }
                    }

                    if (canWebViewHeal) {
                        webViewHealedCurrentSite = true
                        loadingTip = "流地址可能已迁移，正在原网页自动重抓最新流（0 费用）..."
                        hudText = "正在自动重抓本站最新流地址..."
                        scope.launch {
                            val captured = runCatching {
                                HiddenWebViewBridge.capture(app.applicationContext, activeCard.detailUrl, timeoutMs = 10_000L)
                            }.getOrNull()
                            val curUrl = currentStream?.streamUrl.orEmpty()
                            val freshUrl = captured?.capturedMediaUrls
                                ?.firstOrNull { it.startsWith("http") && it != curUrl }
                            if (!freshUrl.isNullOrBlank()) {
                                val healedTpl = app.siteStore.autoHealDirectTemplate(
                                    siteId = activeSite.id,
                                    vodId = activeCard.id,
                                    discoveredStreamUrl = freshUrl
                                )
                                AppDiagnosticLog.i(
                                    LogCategory.SELF_HEAL,
                                    activeSite.name,
                                    "WebView 重抓自愈成功${if (healedTpl != null) "并更新模板" else ""}",
                                    detail = "newUrl=${freshUrl.take(100)} tpl=${healedTpl.orEmpty()}"
                                )
                                val baseStream = currentStream
                                val ep = baseStream?.episode ?: detail?.sources?.getOrNull(selectedSourceIdx)?.episodes?.getOrNull(selectedEpIdx)
                                    ?: com.videoshell.app.core.ai.EpisodeItem("1", "第1集", freshUrl, "healed")
                                loadingTip = ""
                                playResolved(
                                    ResolvedStream(
                                        sourceName = "自愈重抓",
                                        episode = ep.copy(playUrl = freshUrl),
                                        streamUrl = freshUrl,
                                        headers = baseStream?.headers ?: emptyMap(),
                                        qualities = baseStream?.qualities ?: emptyList(),
                                        danmakuUrl = detail?.danmakuUrl,
                                        ttfbMs = 0L,
                                        isValid = true
                                    ),
                                    seekMs = posMs
                                )
                                hudText = if (healedTpl != null) {
                                    "✨ 已自动抓回新流并更新站点规则，正在续播"
                                } else {
                                    "✨ 已从原网页重抓到新流，正在续播"
                                }
                            } else {
                                runCrossSiteFailover()
                            }
                        }
                    } else {
                        runCrossSiteFailover()
                    }
                }
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    // 进入页面或跨站换源后：加载详情 + 恢复集数/断点 + 并发测速优选最快源 + 拉取弹幕
    LaunchedEffect(activeSite.id, activeCard.id) {
        failedSourceIndices = emptySet()
        loadingTip = "正在获取影片详情并并发测速优选最快源..."
        val savedSkip = app.siteStore.getSkipConfig(activeSite.id, activeCard.id)
        skipConfig = savedSkip
        runCatching {
            val det = withContext(Dispatchers.IO) { runner.fetchDetail(activeCard) }
            detail = det
            val maxEpIdx = ((det.sources.maxOfOrNull { it.episodes.size } ?: 1) - 1).coerceAtLeast(0)
            val initEpIdx = if (carryOverEpIdx >= 0) {
                val ep = carryOverEpIdx.coerceIn(0, maxEpIdx)
                carryOverEpIdx = -1
                ep
            } else {
                savedSkip.lastEpIdx.coerceIn(0, maxEpIdx)
            }
            val (best, computedCaps) = runner.selectFastestSource(det, initEpIdx)
            caps = computedCaps.copy(switchSource = det.sources.size >= 2 || allSites.size >= 2)

            if (computedCaps.danmaku && !det.danmakuUrl.isNullOrBlank()) {
                launch(Dispatchers.IO) {
                    val items = runner.fetchDanmaku(det.danmakuUrl)
                    withContext(Dispatchers.Main) {
                        danmakuList = items
                        if (items.isEmpty()) caps = caps.copy(danmaku = false)
                    }
                }
            } else {
                danmakuList = emptyList()
            }

            if (best != null && best.streamUrl.startsWith("http")) {
                selectedSourceIdx = det.sources.indexOfFirst { it.name == best.sourceName }.coerceAtLeast(0)
                selectedEpIdx = initEpIdx
                loadingTip = ""
                val resumeMs = if (carryOverPosMs > 0L) {
                    val c = carryOverPosMs
                    carryOverPosMs = 0L
                    c
                } else {
                    val pageKey = activeCard.detailUrl.ifBlank { "${activeSite.id}:${activeCard.id}" }
                    val histPos = withContext(Dispatchers.IO) { app.repository.findResumePosition(pageKey) }
                    if (histPos > 5000L) histPos else (savedSkip.introSec * 1000L)
                }
                playResolved(best, seekMs = resumeMs)
                hudText = buildString {
                    append("已优选最快源：${best.sourceName} (${best.ttfbMs}ms)")
                    if (resumeMs > 5000L) append(" · 已续播 ${fmtTime(resumeMs)}")
                }
            } else {
                loadingTip = "暂未找到可播放线路，请点「换源」切换其他线路或跨站源"
            }
        }.onFailure { e ->
            loadingTip = "加载失败：${e.message}"
        }
    }

    // 全屏横竖屏切换
    LaunchedEffect(isFullscreen) {
        activity?.let { act ->
            val ctrl = WindowInsetsControllerCompat(act.window, act.window.decorView)
            if (isFullscreen) {
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                ctrl.hide(WindowInsetsCompat.Type.systemBars())
                ctrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            } else {
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                ctrl.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // 进度刷新 + 历史保存（遵守无痕模式）+ 跳过片尾自动切下集 + 定时关闭倒计时
    LaunchedEffect(player, incognitoMode) {
        var tick = 0
        while (true) {
            val stState = player.playbackState
            isActuallyPlaying = player.isPlaying
            isPlaying = player.playWhenReady && stState != Player.STATE_ENDED && stState != Player.STATE_IDLE
            isBuffering = stState == Player.STATE_BUFFERING && firstFrameRendered
            if (!isSeeking && System.currentTimeMillis() >= seekGuardUntilMs) {
                posMs = player.currentPosition.coerceAtLeast(0L)
            }
            durMs = player.duration.coerceAtLeast(0L)
            tick++

            // 定时关闭倒计时
            if (sleepTimerRemainSec > 0 && isPlaying) {
                sleepTimerRemainSec -= 1
                if (sleepTimerRemainSec == 0) {
                    player.pause()
                    hudText = "定时关闭已生效，播放已暂停"
                }
            }

            // 跳过片尾自动切下一集
            if (isPlaying && durMs > 30_000L && skipConfig.outroSec > 0) {
                val remainMs = durMs - posMs
                if (remainMs in 1L..(skipConfig.outroSec * 1000L)) {
                    val eps = detail?.sources?.getOrNull(selectedSourceIdx)?.episodes.orEmpty()
                    if (selectedEpIdx + 1 in eps.indices) {
                        hudText = "已自动跳过片尾，切换下一集"
                        switchToEpisode(selectedSourceIdx, selectedEpIdx + 1)
                    }
                }
            }

            // 保存断点续播进度（无痕模式不落库，同时记录 siteId/vodId/poster 供历史页直开全能播放器）
            val st = currentStream
            if (!incognitoMode && tick % 6 == 0 && st != null && durMs > 0L) {
                app.repository.savePlayProgress(
                    pageUrl = activeCard.detailUrl.ifBlank { "${activeSite.id}:${activeCard.id}" },
                    title = "${activeCard.title} · ${st.episode.title}",
                    streamUrl = st.streamUrl,
                    streamType = if (st.streamUrl.contains(".m3u8", true)) "HLS" else "MP4",
                    headers = st.headers,
                    positionMs = posMs,
                    durationMs = durMs,
                    speed = speed,
                    siteId = activeSite.id,
                    vodId = activeCard.id,
                    poster = activeCard.poster
                )
            }
            delay(1000L)
        }
    }

    // 端侧离线 OCR 画面广告水印巡检（前 2~3 分钟内随机抽 2 帧：无感 PixelCopy + ML Kit 中文 OCR，0 API 费用）
    LaunchedEffect(activeSite.id, currentStream?.streamUrl, firstFrameRendered, watermarkOcrEnabled) {
        if (!watermarkOcrEnabled || !firstFrameRendered) return@LaunchedEffect
        val curState = app.siteStore.siteSpeeds.value[activeSite.id]?.watermarkState ?: 0
        if (curState == 2) return@LaunchedEffect // 已确认含硬水印，无需重复抽帧
        // 第 1 次抽帧：起播后 2~4 秒闪电采样（精准拦截“本片由xxx赞助发布”等片头 5 秒赌博贴片！）
        delay((2_000L..4_000L).random())
        if (!player.isPlaying) return@LaunchedEffect
        val keywords = app.siteStore.watermarkKeywords.value
        val res0 = VideoWatermarkOcrGuard.auditCurrentFrame(playerViewRef, keywords)
        if (res0?.hasAdWatermark == true) {
            app.siteStore.recordWatermarkAudit(activeSite.id, hasAd = true, matchedTag = res0.matchedTag)
            AppDiagnosticLog.w(LogCategory.OCR, activeSite.name, "片头检出广告水印「${res0.matchedTag}」，已降权标注", detail = res0.rawSnippet)
            hudText = "已识别此源含「${res0.matchedTag}」水印，已自动降权并备注"
            return@LaunchedEffect
        }
        // 第 2 次抽帧：起播后 20~45 秒随机采样（覆盖片头后段赞助跑马灯）
        val delay1 = (18_000L..40_000L).random()
        delay(delay1)
        if (!player.isPlaying) return@LaunchedEffect
        val res1 = VideoWatermarkOcrGuard.auditCurrentFrame(
            playerViewRef,
            app.siteStore.watermarkKeywords.value
        )
        if (res1?.hasAdWatermark == true) {
            app.siteStore.recordWatermarkAudit(activeSite.id, hasAd = true, matchedTag = res1.matchedTag)
            hudText = "已识别此源含「${res1.matchedTag}」水印，已自动降权并备注"
            return@LaunchedEffect
        }
        // 第 3 次抽帧：前 2~3 分钟内再随机抽 1 帧，覆盖正片中段跑马灯水印
        val delay2 = (55_000L..110_000L).random()
        delay(delay2)
        if (!player.isPlaying) return@LaunchedEffect
        val res2 = VideoWatermarkOcrGuard.auditCurrentFrame(
            playerViewRef,
            app.siteStore.watermarkKeywords.value
        )
        if (res2?.hasAdWatermark == true) {
            app.siteStore.recordWatermarkAudit(activeSite.id, hasAd = true, matchedTag = res2.matchedTag)
            hudText = "已识别此源含「${res2.matchedTag}」水印，已自动降权并备注"
        } else if (res0 != null || res1 != null || res2 != null) {
            app.siteStore.recordWatermarkAudit(activeSite.id, hasAd = false)
        }
    }

    // P1 下一集静默预加载：当前集首帧稳定起播 2.5 秒后，后台自动把下一集 .m3u8 + 前 2 片 .ts 预灌入 SimpleCache，切集真·瞬切！
    LaunchedEffect(activeSite.id, activeCard.id, selectedSourceIdx, selectedEpIdx, firstFrameRendered) {
        if (!firstFrameRendered) return@LaunchedEffect
        val eps = detail?.sources?.getOrNull(selectedSourceIdx)?.episodes.orEmpty()
        val nextEp = eps.getOrNull(selectedEpIdx + 1) ?: return@LaunchedEffect
        if (!nextEp.playUrl.startsWith("http") && !nextEp.playUrl.startsWith("souju3://")) return@LaunchedEffect
        delay(2500L)
        StreamCacheManager.prefetchNextEpisode(
            context = app.applicationContext,
            streamUrl = nextEp.playUrl,
            headers = currentStream?.headers ?: runner.headers,
            okHttpClient = app.okHttpClient
        )
    }

    // 三层 AI 自动识别片头片尾引擎（默认开启：弹幕空降语义 + AniSkip + 跨集 HLS 分片/声纹比对）
    LaunchedEffect(activeSite.id, activeCard.id, currentStream?.streamUrl, durMs > 600_000L, autoSkipEnabled, danmakuList.size) {
        val st = currentStream ?: return@LaunchedEffect
        if (!autoSkipEnabled || durMs <= 600_000L) return@LaunchedEffect
        if (skipConfig.introSec > 0 || skipConfig.outroSec > 0) return@LaunchedEffect
        if (aiSkipRunning) return@LaunchedEffect
        val eps = detail?.sources?.getOrNull(selectedSourceIdx)?.episodes.orEmpty()
        val neighborEp = eps.getOrNull(selectedEpIdx + 1) ?: eps.getOrNull(selectedEpIdx - 1)
        aiSkipRunning = true
        val detected = runCatching {
            IntroOutroDetector.detect(
                title = detail?.title ?: activeCard.title,
                genre = detail?.genre.orEmpty(),
                episodeIndex = selectedEpIdx,
                durationMs = durMs,
                currentStreamUrl = st.streamUrl,
                neighborStreamUrl = neighborEp?.playUrl,
                headers = st.headers,
                danmakuList = danmakuList,
                client = app.okHttpClient
            )
        }.getOrNull()
        aiSkipRunning = false
        if (detected != null && (detected.introSec > 0 || detected.outroSec > 0)) {
            aiSkipHint = detected
            val merged = skipConfig.copy(
                introSec = if (skipConfig.introSec > 0) skipConfig.introSec else detected.introSec,
                outroSec = if (skipConfig.outroSec > 0) skipConfig.outroSec else detected.outroSec
            )
            skipConfig = merged
            app.siteStore.saveSkipConfig(activeSite.id, activeCard.id, merged)
            hudText = buildString {
                append("✨ ${detected.source}：")
                if (detected.introSec > 0) append("片头 ${fmtTime(detected.introSec * 1000L)}")
                if (detected.outroSec > 0) append(" 片尾 ${detected.outroSec}s")
            }
        }
    }

    LaunchedEffect(hudText, activeAdjustHud) {
        if (hudText != null && !isLongPressFast) {
            delay(1800L)
            hudText = null
        }
        if (activeAdjustHud != null) {
            delay(1400L)
            activeAdjustHud = null
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            StreamCacheManager.recyclePlayer(player)
            activity?.let { act ->
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                WindowInsetsControllerCompat(act.window, act.window.decorView)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    BackHandler {
        when {
            isLocked -> { isLocked = false; controlsVisible = true }
            isFullscreen -> isFullscreen = false
            else -> onBack()
        }
    }

    fun triggerCrossSiteSearch() {
        val otherSites = allSites.filter { it.id != activeSite.id }
        if (otherSites.isEmpty()) return
        crossSiteSearching = true
        crossSiteMatches = emptyList()
        scope.launch {
            val targetTitle = detail?.title?.ifBlank { activeCard.title } ?: activeCard.title
            val kw = CrossSiteTitleMatcher.buildSearchKeyword(targetTitle)
            val sem = Semaphore(8)
            val acc = mutableListOf<Pair<StoredSite, VodCard>>()
            val seen = HashSet<String>()
            runCatching {
                channelFlow<List<Pair<StoredSite, VodCard>>> {
                    otherSites.forEach { st ->
                        launch(Dispatchers.IO) {
                            sem.withPermit {
                                val hit = withTimeoutOrNull(3500L) {
                                    runCatching {
                                        val results = AiSiteRunner(st.schema, app.okHttpClient, app.applicationContext)
                                            .search(kw)
                                        CrossSiteTitleMatcher.filterMatches(targetTitle, results)
                                            .take(2)
                                            .map { st to it }
                                    }.getOrDefault(emptyList())
                                }.orEmpty()
                                if (hit.isNotEmpty()) send(hit)
                            }
                        }
                    }
                }.collect { batch ->
                    val fresh = batch.filter { seen.add("${it.first.id}_${it.second.id}") }
                    if (fresh.isNotEmpty()) {
                        acc.addAll(fresh)
                        crossSiteMatches = acc.toList()
                        crossSiteSearching = false
                    }
                }
            }
            crossSiteSearching = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaObsidian)
            .then(if (!isFullscreen) Modifier.statusBarsPadding() else Modifier)
            .focusable()
            .onKeyEvent { ev ->
                if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                    when (ev.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                            val target = (player.currentPosition - 10_000L).coerceAtLeast(0L)
                            seekToAndPlay(target)
                            hudText = "快退 10 秒 · ${fmtTime(target)}"
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            val target = (player.currentPosition + 10_000L).coerceAtMost(player.duration.coerceAtLeast(0L))
                            seekToAndPlay(target)
                            hudText = "快进 10 秒 · ${fmtTime(target)}"
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                            if (player.playWhenReady) { player.pause(); isPlaying = false; hudText = "已暂停" }
                            else { player.play(); isPlaying = true; hudText = "继续播放" }
                            true
                        }
                        else -> false
                    }
                } else false
            }
    ) {
        // 播放器画窗组件（统一复用：手机竖屏全宽 / 平板横屏右上角 1/4 精致小窗 / 全屏 100% 满屏）
        val screenCfg = LocalConfiguration.current
        val isWideLandscape = screenCfg.screenWidthDp >= 840 && screenCfg.screenWidthDp > screenCfg.screenHeightDp

        val playerViewport: @Composable (Modifier) -> Unit = { boxModifier ->
            Box(
                modifier = boxModifier.background(Color.Black)
            ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        keepScreenOn = true
                        this.player = player
                        this.resizeMode = resizeModes[resizeModeIdx].first
                        playerViewRef = this
                    }
                },
                update = { pv ->
                    playerViewRef = pv
                    pv.resizeMode = resizeModes[resizeModeIdx].first
                }
            )

            // 首帧渲染前叠一层暗化海报底图，消除“死黑框”等待感，首帧出画瞬间无缝消失
            if (!firstFrameRendered && activeCard.poster.startsWith("http")) {
                AsyncImage(
                    model = activeCard.poster,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alpha = 0.35f,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // 真实弹幕飘屏渲染层（响应弹幕外观设置）
            DanmakuOverlay(
                items = danmakuList,
                positionMs = posMs,
                isPlaying = isActuallyPlaying,
                visible = danmakuOn && caps.danmaku,
                settings = dmSettings,
                modifier = Modifier.fillMaxSize()
            )

            // 独立手势层（位于控制栏之下，确保控制栏按钮与进度条 100% 优先响应触摸）
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(isLocked, speed) {
                        detectTapGestures(
                            onTap = {
                                if (isLocked) hudText = "屏幕已锁定，请点击右侧解锁图标"
                                else controlsVisible = !controlsVisible
                            },
                            onDoubleTap = {
                                if (isLocked) return@detectTapGestures
                                if (player.playWhenReady) { player.pause(); isPlaying = false; hudText = "已暂停" }
                                else {
                                    if (player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
                                    player.play(); isPlaying = true; hudText = "继续播放"
                                }
                            },
                            onLongPress = {
                                if (isLocked) return@detectTapGestures
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                isLongPressFast = true
                                player.setPlaybackSpeed(2.0f)
                                hudText = "⏩ 2.0x 长按快进中..."
                            },
                            onPress = {
                                tryAwaitRelease()
                                if (isLongPressFast) {
                                    isLongPressFast = false
                                    player.setPlaybackSpeed(speed)
                                    hudText = null
                                }
                            }
                        )
                    }
                    .pointerInput(isLocked) {
                        if (isLocked) return@pointerInput
                        var mode = 0
                        var ax = 0f
                        var ay = 0f
                        var volAccum = 0f
                        var gestureTargetMs = 0L
                        detectDragGestures(
                            onDragStart = {
                                mode = 0; ax = 0f; ay = 0f; volAccum = 0f
                                gestureTargetMs = player.currentPosition.coerceAtLeast(0L)
                            },
                            onDragEnd = {
                                if (mode == 1) {
                                    isSeeking = false
                                    seekToAndPlay(gestureTargetMs)
                                }
                                mode = 0
                            },
                            onDragCancel = {
                                if (mode == 1) {
                                    isSeeking = false
                                }
                                mode = 0
                            },
                            onDrag = { change, amt ->
                                if (isLongPressFast) return@detectDragGestures
                                change.consume()
                                ax += amt.x; ay += amt.y
                                if (mode == 0 && (abs(ax) > 12f || abs(ay) > 12f)) {
                                    mode = if (abs(ax) > abs(ay)) 1 else if (change.position.x < size.width / 2f) 2 else 3
                                    if (mode == 1) {
                                        isSeeking = true
                                        gestureTargetMs = player.currentPosition.coerceAtLeast(0L)
                                        seekDraftMs = gestureTargetMs
                                    }
                                }
                                when (mode) {
                                    1 -> {
                                        val totalDur = player.duration.coerceAtLeast(durMs)
                                        gestureTargetMs = (gestureTargetMs + (amt.x * 110L).toLong()).coerceIn(0L, totalDur)
                                        seekDraftMs = gestureTargetMs
                                        hudText = "${fmtTime(gestureTargetMs)} / ${fmtTime(totalDur)}"
                                    }
                                    2 -> activity?.window?.let { win ->
                                        val lp = win.attributes
                                        val cur = if (lp.screenBrightness < 0f) brightnessLevel else lp.screenBrightness
                                        val next = (cur - amt.y / 420f).coerceIn(0.05f, 1.0f)
                                        lp.screenBrightness = next
                                        win.attributes = lp
                                        brightnessLevel = next
                                        activeAdjustHud = "brightness"
                                    }
                                    3 -> {
                                        volAccum -= amt.y / 380f
                                        val maxV = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                        val nextRatio = (volumeLevel + volAccum).coerceIn(0f, 1f)
                                        volumeLevel = nextRatio
                                        volAccum = 0f
                                        val targetVol = (nextRatio * maxV).toInt().coerceIn(0, maxV)
                                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                                        activeAdjustHud = "volume"
                                    }
                                }
                            }
                        )
                    }
            )

            if (loadingTip.isNotBlank()) {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(loadingTip, color = Color.White, style = MaterialTheme.typography.bodySmall)
                }
            } else if (isBuffering && hudText == null && activeAdjustHud == null) {
                Surface(
                    modifier = Modifier.align(Alignment.Center),
                    shape = RoundedCornerShape(12.dp),
                    color = Color.Black.copy(alpha = 0.65f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = CinemaCoral
                        )
                        Text("缓冲中...", color = Color.White, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            // 左侧亮度 / 右侧音量可视化动态调节胶囊（滑动时自动浮现，带百分比进度条）
            activeAdjustHud?.let { kind ->
                val isBright = kind == "brightness"
                val pct = if (isBright) brightnessLevel else volumeLevel
                Surface(
                    modifier = Modifier.align(Alignment.Center),
                    shape = RoundedCornerShape(14.dp),
                    color = Color.Black.copy(alpha = 0.78f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = if (isBright) Icons.Default.Brightness6 else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = null,
                            tint = CinemaCoral,
                            modifier = Modifier.size(20.dp)
                        )
                        Box(
                            modifier = Modifier
                                .width(100.dp)
                                .height(5.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.22f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(pct.coerceIn(0.02f, 1f))
                                    .height(5.dp)
                                    .clip(CircleShape)
                                    .background(CinemaCoral)
                            )
                        }
                        Text(
                            text = "${(pct * 100).toInt()}%",
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            hudText?.let { msg ->
                Surface(
                    modifier = Modifier.align(Alignment.Center),
                    shape = RoundedCornerShape(10.dp),
                    color = Color.Black.copy(alpha = 0.78f)
                ) {
                    Text(msg, color = Color.White, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                }
            }

            // 锁屏浮标
            if (isLocked) {
                IconButton(
                    onClick = {
                        isLocked = false
                        controlsVisible = true
                        hudText = "已解锁屏幕"
                    },
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 14.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.65f))
                ) {
                    Icon(Icons.Default.Lock, contentDescription = "解锁", tint = MaterialTheme.colorScheme.primary)
                }
            }

            // 右下角「✨ 跳过片头」一键悬浮胶囊（当 AI 识别到或已设置片头，且当前处于片头区间内时自动出现）
            val activeIntroSec = skipConfig.introSec.takeIf { it > 0 } ?: (aiSkipHint?.introSec ?: 0)
            if (activeIntroSec > 15 && posMs in 1_000L..(activeIntroSec * 1000L - 3000L)) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 14.dp, bottom = if (controlsVisible && !isLocked) 58.dp else 18.dp)
                        .clickable {
                            seekToAndPlay(activeIntroSec * 1000L)
                            hudText = "✨ 已跳过片头 → ${fmtTime(activeIntroSec * 1000L)}"
                        },
                    shape = RoundedCornerShape(20.dp),
                    color = CinemaCoral.copy(alpha = 0.92f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Default.SkipNext, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
                        Text(
                            text = "跳过片头 ${fmtTime(activeIntroSec * 1000L)}",
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            androidx.compose.animation.AnimatedVisibility(visible = controlsVisible && !isLocked, modifier = Modifier.fillMaxSize()) {
                Box(modifier = Modifier.fillMaxSize()) {
                    // 左侧亮度快捷调节条（点按微调 + 支持左侧上下滑）
                    Column(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 10.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.Black.copy(alpha = 0.45f))
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            Icons.Default.Brightness6,
                            contentDescription = "增加亮度",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp).clickable {
                                activity?.window?.let { win ->
                                    val next = (brightnessLevel + 0.15f).coerceIn(0.05f, 1.0f)
                                    win.attributes = win.attributes.apply { screenBrightness = next }
                                    brightnessLevel = next
                                    activeAdjustHud = "brightness"
                                }
                            }
                        )
                        Box(
                            modifier = Modifier
                                .width(4.dp)
                                .height(46.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.25f)),
                            contentAlignment = Alignment.BottomCenter
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(4.dp)
                                    .height((46f * brightnessLevel).dp)
                                    .clip(CircleShape)
                                    .background(CinemaCoral)
                            )
                        }
                        Text(
                            text = "－",
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.clickable {
                                activity?.window?.let { win ->
                                    val next = (brightnessLevel - 0.15f).coerceIn(0.05f, 1.0f)
                                    win.attributes = win.attributes.apply { screenBrightness = next }
                                    brightnessLevel = next
                                    activeAdjustHud = "brightness"
                                }
                            }
                        )
                    }

                    // 右侧音量快捷调节条（点按微调 + 支持右侧上下滑）
                    Column(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 10.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.Black.copy(alpha = 0.45f))
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = "增加音量",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp).clickable {
                                val maxV = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                val next = (volumeLevel + 0.12f).coerceIn(0f, 1f)
                                volumeLevel = next
                                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, (next * maxV).toInt().coerceIn(0, maxV), 0)
                                activeAdjustHud = "volume"
                            }
                        )
                        Box(
                            modifier = Modifier
                                .width(4.dp)
                                .height(46.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.25f)),
                            contentAlignment = Alignment.BottomCenter
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(4.dp)
                                    .height((46f * volumeLevel).dp)
                                    .clip(CircleShape)
                                    .background(CinemaCoral)
                            )
                        }
                        Text(
                            text = "－",
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.clickable {
                                val maxV = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                val next = (volumeLevel - 0.12f).coerceIn(0f, 1f)
                                volumeLevel = next
                                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, (next * maxV).toInt().coerceIn(0, maxV), 0)
                                activeAdjustHud = "volume"
                            }
                        )
                    }

                    // 顶栏渐暗条（返回 + 标题 + DLNA投屏 + 画中画 + 画面比例 + 锁屏 + 更多设置）
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter)
                            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent)))
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { if (isFullscreen) isFullscreen = false else onBack() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.White)
                        }
                        Text(
                            text = "${activeCard.title}${currentStream?.episode?.title?.let { " · $it" }.orEmpty()}",
                            color = Color.White,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        // 人工标注广告/纯净度（全屏与小窗顶栏均一键直达）
                        val topWmState = siteSpeeds[activeSite.id]?.watermarkState ?: 0
                        IconButton(onClick = { activeSheet = "watermark" }) {
                            Icon(
                                Icons.Default.Flag,
                                contentDescription = "人工标注",
                                tint = when (topWmState) {
                                    1 -> Color(0xFF4ADE80)
                                    2 -> Color(0xFFF87171)
                                    else -> Color.White
                                },
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        // DLNA 投屏
                        IconButton(onClick = {
                            activeSheet = "dlna"
                            dlnaScanning = true
                            scope.launch {
                                dlnaDevices = DlnaCaster.discoverDevices(app.applicationContext, app.okHttpClient)
                                dlnaScanning = false
                            }
                        }) {
                            Icon(Icons.Default.Cast, contentDescription = "投屏", tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                        // 画中画 (PiP)：进入前自动切全屏并隐藏控件，确保悬浮小窗 100% 纯净画面
                        IconButton(onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                runCatching {
                                    isFullscreen = true
                                    controlsVisible = false
                                    val params = PictureInPictureParams.Builder()
                                        .setAspectRatio(Rational(16, 9))
                                        .build()
                                    activity?.enterPictureInPictureMode(params)
                                }.onFailure { hudText = "当前设备暂不支持画中画" }
                            }
                        }) {
                            Icon(Icons.Default.PictureInPictureAlt, contentDescription = "画中画", tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                        // 画面比例
                        IconButton(onClick = {
                            resizeModeIdx = (resizeModeIdx + 1) % resizeModes.size
                            hudText = "画面比例：${resizeModes[resizeModeIdx].second}"
                        }) {
                            Icon(Icons.Default.AspectRatio, contentDescription = "画面比例", tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                        // 锁屏
                        IconButton(onClick = {
                            isLocked = true
                            controlsVisible = false
                            hudText = "屏幕已锁定"
                        }) {
                            Icon(Icons.Default.LockOpen, contentDescription = "锁屏", tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                        // 更多播放设置（跳过片头尾 / 定时关闭 / 弹幕样式 / 外部播放器）
                        IconButton(onClick = { activeSheet = "more" }) {
                            Icon(Icons.Default.Tune, contentDescription = "更多设置", tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                    }

                    // 底栏进度条（消费触摸防穿透 + 本地 60fps 拖动跟手 + 0ms 瞬时暂停/播放切换）
                    val shownPosMs = if (isSeeking) seekDraftMs else posMs
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {}
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = {
                            if (player.playWhenReady && player.playbackState != Player.STATE_ENDED) {
                                player.pause()
                                isPlaying = false
                                hudText = "已暂停"
                            } else {
                                if (player.playbackState == Player.STATE_ENDED) {
                                    player.seekTo(0L)
                                }
                                player.playWhenReady = true
                                player.play()
                                isPlaying = true
                                hudText = "继续播放"
                            }
                        }) {
                            Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, contentDescription = "播放/暂停", tint = Color.White)
                        }
                        Text(fmtTime(shownPosMs), color = Color.White, style = MaterialTheme.typography.labelSmall)
                        Spacer(modifier = Modifier.width(6.dp))
                        Slider(
                            value = if (durMs > 0L) (shownPosMs.toFloat() / durMs).coerceIn(0f, 1f) else 0f,
                            enabled = durMs > 0L,
                            onValueChange = { r ->
                                isSeeking = true
                                seekDraftMs = (r * durMs).toLong().coerceIn(0L, durMs)
                            },
                            onValueChangeFinished = {
                                isSeeking = false
                                seekToAndPlay(seekDraftMs)
                            },
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(fmtTime(durMs), color = Color.White, style = MaterialTheme.typography.labelSmall)
                        if (isFullscreen) {
                            val currentEps = detail?.sources?.getOrNull(selectedSourceIdx)?.episodes.orEmpty()
                            if (selectedEpIdx + 1 in currentEps.indices) {
                                IconButton(onClick = { switchToEpisode(selectedSourceIdx, selectedEpIdx + 1) }) {
                                    Icon(Icons.Default.SkipNext, contentDescription = "下一集", tint = Color.White)
                                }
                            }
                            if (caps.episodes) {
                                Text(
                                    text = "选集",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { activeSheet = "episodes" }
                                        .padding(horizontal = 8.dp, vertical = 6.dp)
                                )
                            }
                            if (caps.switchSource) {
                                Text(
                                    text = "换源",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable {
                                            activeSheet = "source"
                                            triggerCrossSiteSearch()
                                        }
                                        .padding(horizontal = 8.dp, vertical = 6.dp)
                                )
                            }
                        }
                        IconButton(onClick = { isFullscreen = !isFullscreen }) {
                            Icon(if (isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen, contentDescription = "全屏", tint = Color.White)
                        }
                    }
                }
            }
            }
        }

        // 影片详情信息块（片名 + 收藏 + 评分/年份/地区/类型 + 导演 + 演员 + AI片头片尾状态 + 剧情简介）
        val vodInfoCard: @Composable (Boolean) -> Unit = { showHeaderBack ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        if (showHeaderBack) {
                            IconButton(
                                onClick = onBack,
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = CinemaWhite)
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        Text(
                            text = detail?.title ?: activeCard.title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = if (isFavorite) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.clickable {
                            scope.launch {
                                app.repository.toggleFavorite(
                                    isFav = isFavorite,
                                    siteId = activeSite.id,
                                    siteName = activeSite.name,
                                    vodId = activeCard.id,
                                    title = detail?.title ?: activeCard.title,
                                    poster = activeCard.poster,
                                    remarks = detail?.remarks ?: activeCard.remarks,
                                    detailUrl = activeCard.detailUrl
                                )
                                hudText = if (isFavorite) "已取消收藏" else "已加入收藏夹"
                            }
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = "收藏",
                                tint = if (isFavorite) Color(0xFFF43F5E) else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (isFavorite) "已收藏" else "收藏",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isFavorite) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // 元数据标签行（来源/延迟 + 评分 + 年份 + 地区 + 类型 + 弹幕 + AI片头片尾）
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = buildString {
                                append("来源：${activeSite.name}")
                                currentStream?.let { append(" · ${it.sourceName} (${it.ttfbMs}ms)") }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    detail?.score?.takeIf { it.isNotBlank() }?.let { sc ->
                        Surface(shape = RoundedCornerShape(6.dp), color = CinemaAmber.copy(alpha = 0.18f)) {
                            Text("★ $sc", style = MaterialTheme.typography.labelSmall, color = CinemaAmber, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                        }
                    }
                    listOfNotNull(
                        detail?.year?.takeIf { it.isNotBlank() },
                        detail?.area?.takeIf { it.isNotBlank() },
                        detail?.genre?.takeIf { it.isNotBlank() }
                    ).forEach { tag ->
                        Surface(shape = RoundedCornerShape(6.dp), color = CinemaElevated) {
                            Text(tag, style = MaterialTheme.typography.labelSmall, color = CinemaSilver, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                        }
                    }
                    if (danmakuList.isNotEmpty()) {
                        Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)) {
                            Text("弹幕 ${danmakuList.size} 条", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                        }
                    }
                    if (skipConfig.introSec > 0 || skipConfig.outroSec > 0) {
                        Surface(shape = RoundedCornerShape(6.dp), color = CinemaCoral.copy(alpha = 0.16f)) {
                            Text(
                                text = "✨ 跳片头${skipConfig.introSec}s / 尾${skipConfig.outroSec}s",
                                style = MaterialTheme.typography.labelSmall,
                                color = CinemaCoral,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    } else if (autoSkipEnabled) {
                        Surface(shape = RoundedCornerShape(6.dp), color = CinemaElevated) {
                            Text(
                                text = if (aiSkipRunning) "✨ AI 识别片头片尾中..." else "✨ AI 自动跳片头已开",
                                style = MaterialTheme.typography.labelSmall,
                                color = CinemaSilver,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                    if (sleepTimerRemainSec > 0) {
                        Surface(shape = RoundedCornerShape(6.dp), color = Color(0xFFF59E0B).copy(alpha = 0.2f)) {
                            Text("定时关 ${sleepTimerRemainSec / 60}m", style = MaterialTheme.typography.labelSmall, color = Color(0xFFFBBF24), modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                        }
                    }
                    // 醒目的端侧 OCR / 人工水印与纯净度标识徽章（点击直接打开播放页人工标注面板）
                    val activeSpd = siteSpeeds[activeSite.id]
                    val curWmState = activeSpd?.watermarkState ?: 0
                    when (curWmState) {
                        2 -> {
                            val note = activeSpd?.watermarkNote.orEmpty().ifBlank { "含广告水印" }
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color(0xFFEF4444).copy(alpha = 0.22f),
                                modifier = Modifier.clickable { activeSheet = "watermark" }
                            ) {
                                Text(
                                    text = "⚠ $note（点此标注）",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFFCA5A5),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                        1 -> {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color(0xFF22C55E).copy(alpha = 0.20f),
                                modifier = Modifier.clickable { activeSheet = "watermark" }
                            ) {
                                Text(
                                    text = "✓ 纯净无广（点此标注）",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF4ADE80),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                        else -> {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = CinemaElevated,
                                modifier = Modifier.clickable { activeSheet = "watermark" }
                            ) {
                                Text(
                                    text = "🏷 人工标注广告/纯净",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CinemaSilver,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                }

                // 导演 & 演员阵容（平板左侧卡片重点展示）
                val dirText = detail?.director.orEmpty()
                val actText = detail?.actors.orEmpty()
                if (dirText.isNotBlank()) {
                    Text(
                        text = "导演：$dirText",
                        style = MaterialTheme.typography.bodySmall,
                        color = CinemaWhite.copy(alpha = 0.88f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (actText.isNotBlank()) {
                    Text(
                        text = "主演：$actText",
                        style = MaterialTheme.typography.bodySmall,
                        color = CinemaWhite.copy(alpha = 0.85f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                val desc = detail?.description.orEmpty()
                if (desc.isNotBlank()) {
                    Text(
                        text = desc,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (showHeaderBack) 6 else 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // 布局分发：全屏 -> 满屏播放；平板横屏 -> 左详情 + 右上角 1/4 画窗 + 下方能力/线路/选集；手机竖屏 -> 经典上下结构
        if (isFullscreen) {
            playerViewport(Modifier.fillMaxSize())
        } else if (isWideLandscape) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 上半区：左侧影片详情（演员/导演/简介/标签）与右上角 16:9 画窗像素级 100% 等高对齐，彻底消除高低错位与下方留白
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val gap = 18.dp
                    val rightW = (maxWidth - gap) * 0.44f
                    val unifiedRowHeight = (rightW * 9f / 16f).coerceIn(220.dp, 360.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(unifiedRowHeight),
                        horizontalArrangement = Arrangement.spacedBy(gap),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = CinemaCard,
                            modifier = Modifier
                                .weight(0.56f)
                                .fillMaxHeight()
                                .border(0.6.dp, CinemaHairline, RoundedCornerShape(18.dp))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                if (activeCard.poster.startsWith("http")) {
                                    AsyncImage(
                                        model = activeCard.poster,
                                        contentDescription = activeCard.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .aspectRatio(2f / 3f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(CinemaElevated)
                                    )
                                }
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .verticalScroll(rememberScrollState())
                                ) {
                                    vodInfoCard(true)
                                }
                            }
                        }

                        // 右上角 1/4 区域 16:9 精致画窗（与左侧详情卡严格等高齐平，点右下角全屏键即刻满屏观影）
                        playerViewport(
                            Modifier
                                .weight(0.44f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(16.dp))
                                .border(1.dp, CinemaHairline, RoundedCornerShape(16.dp))
                        )
                    }
                }

                // 下半区：5 大能力快捷栏 + 播放线路 + 选集网格
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(16.dp))
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 6.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        CapabilityActionButton(
                            icon = Icons.Default.Speed,
                            label = "${speed}x倍速",
                            enabled = caps.speed,
                            onClick = {
                                val next = speedOptions[(speedOptions.indexOf(speed) + 1) % speedOptions.size]
                                speed = next
                                player.setPlaybackSpeed(next)
                                hudText = "倍速 ${next}x"
                            }
                        )
                        CapabilityActionButton(
                            icon = Icons.Default.HighQuality,
                            label = "画质",
                            enabled = caps.quality,
                            onClick = { activeSheet = "quality" }
                        )
                        CapabilityActionButton(
                            icon = Icons.Default.Subtitles,
                            label = if (caps.danmaku && danmakuOn) "弹幕开" else "弹幕",
                            enabled = caps.danmaku,
                            onClick = {
                                danmakuOn = !danmakuOn
                                hudText = if (danmakuOn) "已开启弹幕（${danmakuList.size}条）" else "已关闭弹幕"
                            }
                        )
                        CapabilityActionButton(
                            icon = Icons.Default.SwapHoriz,
                            label = "换源",
                            enabled = caps.switchSource,
                            onClick = {
                                activeSheet = "source"
                                triggerCrossSiteSearch()
                            }
                        )
                        CapabilityActionButton(
                            icon = Icons.AutoMirrored.Filled.List,
                            label = "选集",
                            enabled = caps.episodes,
                            onClick = { activeSheet = "episodes" }
                        )
                        val barWmState = siteSpeeds[activeSite.id]?.watermarkState ?: 0
                        CapabilityActionButton(
                            icon = Icons.Default.Flag,
                            label = when (barWmState) {
                                1 -> "已标纯净"
                                2 -> "已标有广"
                                else -> "人工标注"
                            },
                            enabled = true,
                            tintOverride = when (barWmState) {
                                1 -> Color(0xFF4ADE80)
                                2 -> Color(0xFFF87171)
                                else -> CinemaAmber
                            },
                            onClick = { activeSheet = "watermark" }
                        )
                    }
                }

                detail?.sources?.takeIf { it.isNotEmpty() }?.let { sources ->
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "播放线路（${sources.size}）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = CinemaWhite
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            sources.forEachIndexed { idx, sg ->
                                val isSel = idx == selectedSourceIdx
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isSel) CinemaCoral else CinemaElevated,
                                    modifier = Modifier.clickable {
                                        switchToEpisode(idx, selectedEpIdx.coerceAtMost(sg.episodes.lastIndex.coerceAtLeast(0)), customSeekMs = posMs)
                                    }
                                ) {
                                    Text(
                                        text = sg.name,
                                        color = if (isSel) Color.White else CinemaSilver,
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }
                    }

                    val eps = sources.getOrNull(selectedSourceIdx)?.episodes.orEmpty()
                    if (eps.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "选集（共 ${eps.size} 集）",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = CinemaWhite
                                )
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = CinemaElevated,
                                    modifier = Modifier.clickable { reverseOrder = !reverseOrder }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.SwapVert, contentDescription = null, modifier = Modifier.size(14.dp), tint = CinemaCoral)
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text(
                                            text = if (reverseOrder) "倒序" else "正序",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = CinemaWhite
                                        )
                                    }
                                }
                            }
                            val indexedEps = remember(eps, reverseOrder) {
                                if (reverseOrder) eps.withIndex().reversed() else eps.withIndex().toList()
                            }
                            val chunkSize = 40
                            val pageCount = ((indexedEps.size + chunkSize - 1) / chunkSize).coerceAtLeast(1)
                            var epPage by remember(activeSite.id, activeCard.id, selectedSourceIdx, reverseOrder) {
                                mutableIntStateOf((selectedEpIdx / chunkSize).coerceIn(0, pageCount - 1))
                            }
                            if (pageCount > 1) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(pageCount) { p ->
                                        val startNo = p * chunkSize + 1
                                        val endNo = minOf((p + 1) * chunkSize, indexedEps.size)
                                        val isCur = p == epPage
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (isCur) CinemaCoral.copy(alpha = 0.22f) else CinemaElevated,
                                            modifier = Modifier.clickable { epPage = p }
                                        ) {
                                            Text(
                                                text = "$startNo-$endNo",
                                                color = if (isCur) CinemaCoral else CinemaSilver,
                                                fontWeight = if (isCur) FontWeight.Bold else FontWeight.Medium,
                                                style = MaterialTheme.typography.labelSmall,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            val visibleEps = remember(indexedEps, epPage) {
                                val from = (epPage * chunkSize).coerceIn(0, indexedEps.size)
                                val to = (from + chunkSize).coerceAtMost(indexedEps.size)
                                indexedEps.subList(from, to)
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                visibleEps.forEach { (eIdx, ep) ->
                                    val isSel = eIdx == selectedEpIdx
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (isSel) CinemaCoral else CinemaElevated,
                                        modifier = Modifier.clickable { switchToEpisode(selectedSourceIdx, eIdx) }
                                    ) {
                                        Text(
                                            text = ep.title,
                                            color = if (isSel) Color.White else CinemaWhite.copy(alpha = 0.85f),
                                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                            style = MaterialTheme.typography.labelMedium,
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            playerViewport(Modifier.fillMaxWidth().aspectRatio(16f / 9f))
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 5 大标准控制项（倍速 / 画质 / 弹幕 / 换源 / 选集 —— 按能力自动亮/灰）
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(16.dp))
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 6.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        CapabilityActionButton(
                            icon = Icons.Default.Speed,
                            label = "${speed}x倍速",
                            enabled = caps.speed,
                            onClick = {
                                val next = speedOptions[(speedOptions.indexOf(speed) + 1) % speedOptions.size]
                                speed = next
                                player.setPlaybackSpeed(next)
                                hudText = "倍速 ${next}x"
                            }
                        )
                        CapabilityActionButton(
                            icon = Icons.Default.HighQuality,
                            label = "画质",
                            enabled = caps.quality,
                            onClick = { activeSheet = "quality" }
                        )
                        CapabilityActionButton(
                            icon = Icons.Default.Subtitles,
                            label = if (caps.danmaku && danmakuOn) "弹幕开" else "弹幕",
                            enabled = caps.danmaku,
                            onClick = {
                                danmakuOn = !danmakuOn
                                hudText = if (danmakuOn) "已开启弹幕（${danmakuList.size}条）" else "已关闭弹幕"
                            }
                        )
                        CapabilityActionButton(
                            icon = Icons.Default.SwapHoriz,
                            label = "换源",
                            enabled = caps.switchSource,
                            onClick = {
                                activeSheet = "source"
                                triggerCrossSiteSearch()
                            }
                        )
                        CapabilityActionButton(
                            icon = Icons.AutoMirrored.Filled.List,
                            label = "选集",
                            enabled = caps.episodes,
                            onClick = { activeSheet = "episodes" }
                        )
                        val barWmState = siteSpeeds[activeSite.id]?.watermarkState ?: 0
                        CapabilityActionButton(
                            icon = Icons.Default.Flag,
                            label = when (barWmState) {
                                1 -> "已标纯净"
                                2 -> "已标有广"
                                else -> "人工标注"
                            },
                            enabled = true,
                            tintOverride = when (barWmState) {
                                1 -> Color(0xFF4ADE80)
                                2 -> Color(0xFFF87171)
                                else -> CinemaAmber
                            },
                            onClick = { activeSheet = "watermark" }
                        )
                    }
                }

                // 影片信息（含导演/演员/简介）
                vodInfoCard(false)

                // 多线路快速切换栏（影院无边框极简胶囊）
                detail?.sources?.takeIf { it.isNotEmpty() }?.let { sources ->
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "播放线路（${sources.size}）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = CinemaWhite
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            sources.forEachIndexed { idx, sg ->
                                val isSel = idx == selectedSourceIdx
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isSel) CinemaCoral else CinemaElevated,
                                    modifier = Modifier.clickable {
                                        switchToEpisode(idx, selectedEpIdx.coerceAtMost(sg.episodes.lastIndex.coerceAtLeast(0)), customSeekMs = posMs)
                                    }
                                ) {
                                    Text(
                                        text = sg.name,
                                        color = if (isSel) Color.White else CinemaSilver,
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }
                    }

                    // 选集网格（统一齐整方块，告别丑陋默认边框 Chip）+ 正/倒序一键切换
                    val eps = sources.getOrNull(selectedSourceIdx)?.episodes.orEmpty()
                    if (eps.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "选集（共 ${eps.size} 集）",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = CinemaWhite
                                )
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = CinemaElevated,
                                    modifier = Modifier.clickable { reverseOrder = !reverseOrder }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.SwapVert, contentDescription = null, modifier = Modifier.size(14.dp), tint = CinemaCoral)
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text(
                                            text = if (reverseOrder) "倒序" else "正序",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = CinemaWhite
                                        )
                                    }
                                }
                            }
                            val indexedEps = remember(eps, reverseOrder) {
                                if (reverseOrder) eps.withIndex().reversed() else eps.withIndex().toList()
                            }
                            val chunkSize = 40
                            val pageCount = ((indexedEps.size + chunkSize - 1) / chunkSize).coerceAtLeast(1)
                            var epPage by remember(activeSite.id, activeCard.id, selectedSourceIdx, reverseOrder) {
                                mutableIntStateOf((selectedEpIdx / chunkSize).coerceIn(0, pageCount - 1))
                            }
                            if (pageCount > 1) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(pageCount) { p ->
                                        val startNo = p * chunkSize + 1
                                        val endNo = minOf((p + 1) * chunkSize, indexedEps.size)
                                        val isCur = p == epPage
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (isCur) CinemaCoral.copy(alpha = 0.22f) else CinemaElevated,
                                            modifier = Modifier.clickable { epPage = p }
                                        ) {
                                            Text(
                                                text = "$startNo-$endNo",
                                                color = if (isCur) CinemaCoral else CinemaSilver,
                                                fontWeight = if (isCur) FontWeight.Bold else FontWeight.Medium,
                                                style = MaterialTheme.typography.labelSmall,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            val visibleEps = remember(indexedEps, epPage) {
                                val from = (epPage * chunkSize).coerceIn(0, indexedEps.size)
                                val to = (from + chunkSize).coerceAtMost(indexedEps.size)
                                indexedEps.subList(from, to)
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                visibleEps.forEach { (eIdx, ep) ->
                                    val isSel = eIdx == selectedEpIdx
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (isSel) CinemaCoral else CinemaElevated,
                                        modifier = Modifier.clickable { switchToEpisode(selectedSourceIdx, eIdx) }
                                    ) {
                                        Text(
                                            text = ep.title,
                                            color = if (isSel) Color.White else CinemaWhite.copy(alpha = 0.85f),
                                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                            style = MaterialTheme.typography.labelMedium,
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 底部能力与扩展抽屉（画质 / 换源+跨站换源 / 选集 / 更多设置 / DLNA投屏）
    if (activeSheet != null) {
        ModalBottomSheet(onDismissRequest = { activeSheet = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (activeSheet) {
                    "quality" -> {
                        Text("切换画质", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        currentStream?.qualities.orEmpty().forEach { q ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth().clickable {
                                    activeSheet = null
                                    currentStream?.let { playResolved(it.copy(streamUrl = q.url), seekMs = posMs) }
                                    hudText = "已切换画质：${q.label}"
                                }
                            ) {
                                Text(q.label, modifier = Modifier.padding(14.dp))
                            }
                        }
                    }

                    "source" -> {
                        Text("本站线路", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            detail?.sources.orEmpty().forEachIndexed { idx, sg ->
                                FilterChip(
                                    selected = idx == selectedSourceIdx,
                                    onClick = {
                                        activeSheet = null
                                        switchToEpisode(idx, selectedEpIdx.coerceAtMost(sg.episodes.lastIndex.coerceAtLeast(0)), customSeekMs = posMs)
                                    },
                                    label = { Text("${sg.name}（${sg.episodes.size} 集）") }
                                )
                            }
                        }
                        HorizontalDivider()
                        Text("跨站同名换源（无缝续播当前进度）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        if (crossSiteSearching) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("正在搜其他站点同名影片...", style = MaterialTheme.typography.bodySmall)
                            }
                        } else if (crossSiteMatches.isEmpty()) {
                            Text("暂未在其他已接入站点搜到同名片源", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            crossSiteMatches.forEach { (st, c) ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        activeSheet = null
                                        carryOverPosMs = posMs
                                        carryOverEpIdx = selectedEpIdx
                                        activeSite = st
                                        activeCard = c
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Text(c.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text("来源：${st.name} ${c.remarks}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                                                val stSpd = siteSpeeds[st.id]
                                                when (stSpd?.watermarkState ?: 0) {
                                                    2 -> Surface(shape = RoundedCornerShape(999.dp), color = Color(0xFFEF4444).copy(alpha = 0.22f)) {
                                                        Text(
                                                            "⚠ ${stSpd?.watermarkNote.orEmpty().ifBlank { "含广告" }}",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = FontWeight.Bold,
                                                            color = Color(0xFFFCA5A5),
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                                        )
                                                    }
                                                    1 -> Surface(shape = RoundedCornerShape(999.dp), color = Color(0xFF22C55E).copy(alpha = 0.20f)) {
                                                        Text(
                                                            "✓ 纯净无广",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = FontWeight.Bold,
                                                            color = Color(0xFF4ADE80),
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        Text("切换", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }

                    "episodes" -> {
                        Text("选择集数", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            detail?.sources?.getOrNull(selectedSourceIdx)?.episodes.orEmpty().forEachIndexed { eIdx, ep ->
                                FilterChip(
                                    selected = eIdx == selectedEpIdx,
                                    onClick = {
                                        activeSheet = null
                                        switchToEpisode(selectedSourceIdx, eIdx)
                                    },
                                    label = { Text(ep.title) }
                                )
                            }
                        }
                    }

                    "dlna" -> {
                        Text("DLNA 投屏到客厅电视", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        if (dlnaScanning) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("正在搜索同一 WiFi 下的电视/盒子...", style = MaterialTheme.typography.bodySmall)
                            }
                        } else if (dlnaDevices.isEmpty()) {
                            Text("未发现 DLNA 电视设备，请确保手机与电视连在同一个 WiFi 下。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            dlnaDevices.forEach { dev ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        val url = currentStream?.streamUrl
                                        if (url.isNullOrBlank()) {
                                            hudText = "当前尚未解析出视频流"
                                            return@clickable
                                        }
                                        activeSheet = null
                                        hudText = "正在投屏到 ${dev.name}..."
                                        scope.launch {
                                            val res = DlnaCaster.castVideo(app.okHttpClient, dev, url, activeCard.title)
                                            hudText = res.getOrElse { "投屏失败：${it.message}" }
                                        }
                                    }
                                ) {
                                    Text("📺 ${dev.name}", modifier = Modifier.padding(14.dp), fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                    }

                    "more" -> {
                        Text("进阶播放与弹幕设置", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

                        // 1. 跳过片头 / 片尾
                        Text("跳过片头 / 片尾（当前：头 ${skipConfig.introSec}s · 尾 ${skipConfig.outroSec}s）", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                val sec = (posMs / 1000L).toInt().coerceIn(5, 300)
                                val next = skipConfig.copy(introSec = sec)
                                skipConfig = next
                                app.siteStore.saveSkipConfig(activeSite.id, activeCard.id, next)
                                hudText = "已设跳过片头：${sec}秒"
                            }) { Text("设当前为片头") }
                            OutlinedButton(onClick = {
                                val remain = ((durMs - posMs) / 1000L).toInt().coerceIn(5, 300)
                                val next = skipConfig.copy(outroSec = remain)
                                skipConfig = next
                                app.siteStore.saveSkipConfig(activeSite.id, activeCard.id, next)
                                hudText = "已设跳过片尾：${remain}秒"
                            }) { Text("设当前为片尾") }
                            OutlinedButton(onClick = {
                                val next = skipConfig.copy(introSec = 0, outroSec = 0)
                                skipConfig = next
                                app.siteStore.saveSkipConfig(activeSite.id, activeCard.id, next)
                                hudText = "已清除跳过片头片尾"
                            }) { Text("清除") }
                        }

                        HorizontalDivider()

                        // 2. 定时关闭
                        Text("定时关闭（睡前看剧）", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(0 to "关闭", 15 to "15分钟", 30 to "30分钟", 60 to "60分钟").forEach { (min, lbl) ->
                                FilterChip(
                                    selected = (min == 0 && sleepTimerRemainSec == 0) || (min > 0 && sleepTimerRemainSec in ((min - 1) * 60 + 1)..(min * 60)),
                                    onClick = {
                                        sleepTimerRemainSec = min * 60
                                        hudText = if (min == 0) "已取消定时关闭" else "已设定 ${min} 分钟后自动暂停"
                                    },
                                    label = { Text(lbl) }
                                )
                            }
                        }

                        HorizontalDivider()

                        // 3. 弹幕外观调节
                        Text("弹幕外观调节（字号 ${(dmSettings.fontScale * 100).toInt()}% · 透明度 ${(dmSettings.alpha * 100).toInt()}%）", style = MaterialTheme.typography.labelLarge)
                        Slider(
                            value = dmSettings.fontScale,
                            onValueChange = { app.siteStore.saveDanmakuSettings(dmSettings.copy(fontScale = it)) },
                            valueRange = 0.8f..1.4f
                        )
                        Slider(
                            value = dmSettings.alpha,
                            onValueChange = { app.siteStore.saveDanmakuSettings(dmSettings.copy(alpha = it)) },
                            valueRange = 0.35f..1.0f
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(0.33f to "1/3屏", 0.58f to "半屏", 0.85f to "全屏").forEach { (ratio, lbl) ->
                                FilterChip(
                                    selected = abs(dmSettings.areaRatio - ratio) < 0.05f,
                                    onClick = { app.siteStore.saveDanmakuSettings(dmSettings.copy(areaRatio = ratio)) },
                                    label = { Text("区域：$lbl") }
                                )
                            }
                            listOf(10000L to "慢速", 7500L to "标准", 5200L to "快速").forEach { (dur, lbl) ->
                                FilterChip(
                                    selected = dmSettings.scrollDurationMs == dur,
                                    onClick = { app.siteStore.saveDanmakuSettings(dmSettings.copy(scrollDurationMs = dur)) },
                                    label = { Text("速度：$lbl") }
                                )
                            }
                        }

                        HorizontalDivider()

                        // 4. 调用外部播放器（MPV / VLC / MX Player）
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth().clickable {
                                val url = currentStream?.streamUrl
                                if (url.isNullOrBlank()) {
                                    hudText = "暂无可传递给外部播放器的视频流"
                                    return@clickable
                                }
                                activeSheet = null
                                runCatching {
                                    val intent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(Uri.parse(url), "video/*")
                                        putExtra("title", activeCard.title)
                                    }
                                    context.startActivity(Intent.createChooser(intent, "选择外部播放器（如 MPV / VLC / MX）"))
                                }.onFailure {
                                    hudText = "未找到可用的外部播放器"
                                }
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, tint = CinemaCoral)
                                Column {
                                    Text("调用外部播放器（MPV / VLC / MX）", fontWeight = FontWeight.SemiBold)
                                    Text("遇到罕见杜比/蓝光编码时，一键把当前高速直链交给专业解码器", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }

                    "watermark" -> {
                        val curSpd = siteSpeeds[activeSite.id]
                        val curState = curSpd?.watermarkState ?: 0
                        val curNote = curSpd?.watermarkNote.orEmpty()
                        var noteDraft by remember(activeSite.id, activeSheet) {
                            mutableStateOf(if (curState == 2 && curNote.isNotBlank()) curNote else "")
                        }
                        val presets = listOf("含片头广告", "含棋牌水印", "含低俗直播", "含跑马灯广告", "含角标/台标")

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "人工标注片源纯净度",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "当前片源：${activeSite.name}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = when (curState) {
                                    1 -> Color(0xFF22C55E).copy(alpha = 0.2f)
                                    2 -> Color(0xFFEF4444).copy(alpha = 0.2f)
                                    else -> CinemaElevated
                                }
                            ) {
                                Text(
                                    text = when (curState) {
                                        1 -> "✓ 当前：纯净无广"
                                        2 -> "⚠ 当前：${curNote.ifBlank { "含广告" }}"
                                        else -> "未标注（自动OCR）"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = when (curState) {
                                        1 -> Color(0xFF4ADE80)
                                        2 -> Color(0xFFFCA5A5)
                                        else -> CinemaSilver
                                    },
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }

                        // 一键双主操作：纯净提权 / 有广降权
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    app.siteStore.setManualWatermarkTag(activeSite.id, 1, "纯净无广")
                                    hudText = "✓ 已标注「${activeSite.name}」为纯净无广（自动提权）"
                                    activeSheet = null
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF16A34A),
                                    contentColor = Color.White
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("✓ 纯净无广（提权）", fontWeight = FontWeight.Bold)
                            }
                            Button(
                                onClick = {
                                    val finalNote = noteDraft.trim().ifBlank { "人工标有广告" }
                                    app.siteStore.setManualWatermarkTag(activeSite.id, 2, finalNote)
                                    hudText = "⚠ 已标注「${activeSite.name}」：$finalNote（自动降权）"
                                    activeSheet = null
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFFDC2626),
                                    contentColor = Color.White
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("⚠ 标为有广告（降权）", fontWeight = FontWeight.Bold)
                            }
                        }

                        Text(
                            text = "快捷选择广告类型（点击即填入备注，再点红钮生效）：",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            presets.forEach { preset ->
                                FilterChip(
                                    selected = noteDraft == preset,
                                    onClick = { noteDraft = preset },
                                    label = { Text(preset) }
                                )
                            }
                        }

                        OutlinedTextField(
                            value = noteDraft,
                            onValueChange = { noteDraft = it },
                            label = { Text("自定义广告备注（可选）") },
                            placeholder = { Text("如：开元棋牌 / 片头15秒广告 / 底部跑马灯") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "标注后实时生效，首页与换源排序自动同步",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (curState != 0) {
                                TextButton(onClick = {
                                    app.siteStore.setManualWatermarkTag(activeSite.id, 0, "")
                                    hudText = "已清除「${activeSite.name}」的人工标注"
                                    activeSheet = null
                                }) {
                                    Text("清除标注", color = CinemaCoral)
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun CapabilityActionButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    tintOverride: Color? = null,
    onClick: () -> Unit
) {
    val tint = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
        tintOverride != null -> tintOverride
        else -> MaterialTheme.colorScheme.primary
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(modifier = Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = tint)
    }
}

private fun fmtTime(ms: Long): String {
    val sec = (ms / 1000L).coerceAtLeast(0L)
    val h = sec / 3600L
    val m = (sec % 3600L) / 60L
    val s = sec % 60L
    return if (h > 0L) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
