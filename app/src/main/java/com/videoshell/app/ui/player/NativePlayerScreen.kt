package com.videoshell.app.ui.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import com.videoshell.app.core.data.ShellRepository
import com.videoshell.app.core.player.AdFilteringHlsParserFactory
import com.videoshell.app.core.sniffer.SniffedStream
import com.videoshell.app.core.sniffer.StreamType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import kotlin.math.abs

@OptIn(UnstableApi::class)
@Composable
fun NativePlayerScreen(
    stream: SniffedStream,
    okHttpClient: OkHttpClient,
    repository: ShellRepository,
    m3u8AdFilterEnabled: Boolean,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val scope = rememberCoroutineScope()

    var isFullscreen by remember { mutableStateOf(true) }
    var controlsVisible by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(true) }
    var currentPositionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var isSeeking by remember { mutableStateOf(false) }
    var seekDraftMs by remember { mutableLongStateOf(0L) }
    var seekGuardUntilMs by remember { mutableLongStateOf(0L) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var removedAdSegments by remember { mutableIntStateOf(0) }
    var hudMessage by remember { mutableStateOf<String?>(null) }

    val speedOptions = remember { listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f) }

    val player = remember(stream.url) {
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        val renderersFactory = DefaultRenderersFactory(context).setEnableDecoderFallback(true)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(10_000, 35_000, 600, 1200)
            .build()
        ExoPlayer.Builder(context, renderersFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttrs, true)
            .setHandleAudioBecomingNoisy(true)
            .build().apply {
                val ua = stream.headers["User-Agent"]
                val otherHeaders = stream.headers.filterKeys { !it.equals("User-Agent", ignoreCase = true) }
                val dataSourceFactory = OkHttpDataSource.Factory(okHttpClient).apply {
                    if (!ua.isNullOrBlank()) setUserAgent(ua)
                    setDefaultRequestProperties(otherHeaders)
                }

                val mediaItem = MediaItem.Builder()
                    .setUri(stream.url)
                    .setMimeType(
                        when (stream.type) {
                            StreamType.HLS -> MimeTypes.APPLICATION_M3U8
                            StreamType.MP4 -> MimeTypes.VIDEO_MP4
                            else -> null
                        }
                    )
                    .build()

                val mediaSource = when (stream.type) {
                    StreamType.HLS -> HlsMediaSource.Factory(dataSourceFactory)
                        .setAllowChunklessPreparation(true)
                        .setPlaylistParserFactory(
                            AdFilteringHlsParserFactory(
                                enabled = m3u8AdFilterEnabled,
                                onSegmentsRemoved = { count -> removedAdSegments += count }
                            )
                        )
                        .createMediaSource(mediaItem)
                    else -> ProgressiveMediaSource.Factory(dataSourceFactory)
                        .createMediaSource(mediaItem)
                }

                setMediaSource(mediaSource)
                playWhenReady = true
                prepare()
            }
    }

    // 恢复上次播放进度
    LaunchedEffect(stream.pageUrl, player) {
        val resumeMs = repository.findResumePosition(stream.pageUrl)
        if (resumeMs > 0L) {
            player.seekTo(resumeMs)
            hudMessage = "已续播至 ${formatTime(resumeMs)}"
        }
    }

    // 全屏与横竖屏沉浸式切换
    LaunchedEffect(isFullscreen) {
        activity?.let { act ->
            val controller = WindowInsetsControllerCompat(act.window, act.window.decorView)
            if (isFullscreen) {
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            } else {
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    fun seekToAndPlay(targetMs: Long) {
        val safeDur = player.duration.coerceAtLeast(durationMs)
        val clamped = if (safeDur > 1000L) targetMs.coerceIn(0L, safeDur - 500L) else targetMs.coerceAtLeast(0L)
        currentPositionMs = clamped
        seekDraftMs = clamped
        seekGuardUntilMs = System.currentTimeMillis() + 1500L
        player.seekTo(clamped)
        player.playWhenReady = true
        player.play()
        isPlaying = true
    }

    // 周期更新进度条 + 每 5 秒落盘续播进度
    LaunchedEffect(player) {
        var tick = 0
        while (true) {
            val stState = player.playbackState
            isPlaying = player.playWhenReady && stState != Player.STATE_ENDED && stState != Player.STATE_IDLE
            if (!isSeeking && System.currentTimeMillis() >= seekGuardUntilMs) {
                currentPositionMs = player.currentPosition.coerceAtLeast(0L)
            }
            durationMs = player.duration.coerceAtLeast(0L)
            tick++
            if (tick % 5 == 0 && durationMs > 0L) {
                repository.savePlayProgress(
                    pageUrl = stream.pageUrl,
                    title = stream.pageTitle,
                    streamUrl = stream.url,
                    streamType = stream.type.name,
                    headers = stream.headers,
                    positionMs = currentPositionMs,
                    durationMs = durationMs,
                    speed = playbackSpeed
                )
            }
            delay(1000L)
        }
    }

    // HUD 提示自动消失
    LaunchedEffect(hudMessage) {
        if (hudMessage != null) {
            delay(1500L)
            hudMessage = null
        }
    }

    // 生命周期暂停与退出清理
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, player) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                player.pause()
                scope.launch {
                    repository.savePlayProgress(
                        pageUrl = stream.pageUrl,
                        title = stream.pageTitle,
                        streamUrl = stream.url,
                        streamType = stream.type.name,
                        headers = stream.headers,
                        positionMs = player.currentPosition.coerceAtLeast(0L),
                        durationMs = player.duration.coerceAtLeast(0L),
                        speed = playbackSpeed
                    )
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            val pos = player.currentPosition.coerceAtLeast(0L)
            val dur = player.duration.coerceAtLeast(0L)
            scope.launch {
                if (dur > 0L) {
                    repository.savePlayProgress(
                        pageUrl = stream.pageUrl,
                        title = stream.pageTitle,
                        streamUrl = stream.url,
                        streamType = stream.type.name,
                        headers = stream.headers,
                        positionMs = pos,
                        durationMs = dur,
                        speed = playbackSpeed
                    )
                }
            }
            player.release()
            activity?.let { act ->
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                WindowInsetsControllerCompat(act.window, act.window.decorView)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    BackHandler { onBack() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { controlsVisible = !controlsVisible },
                    onDoubleTap = {
                        if (player.isPlaying) {
                            player.pause()
                            hudMessage = "已暂停"
                        } else {
                            player.play()
                            hudMessage = "继续播放"
                        }
                    }
                )
            }
            .pointerInput(Unit) {
                var dragMode = 0 // 1=水平进度 2=左亮度 3=右音量
                var accX = 0f
                var accY = 0f
                var gestureTargetMs = 0L
                detectDragGestures(
                    onDragStart = {
                        dragMode = 0; accX = 0f; accY = 0f
                        gestureTargetMs = player.currentPosition.coerceAtLeast(0L)
                    },
                    onDragEnd = {
                        if (dragMode == 1) {
                            isSeeking = false
                            seekToAndPlay(gestureTargetMs)
                        }
                        dragMode = 0
                    },
                    onDragCancel = {
                        if (dragMode == 1) isSeeking = false
                        dragMode = 0
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        accX += dragAmount.x
                        accY += dragAmount.y
                        if (dragMode == 0 && (abs(accX) > 20f || abs(accY) > 20f)) {
                            dragMode = if (abs(accX) > abs(accY)) {
                                isSeeking = true
                                gestureTargetMs = player.currentPosition.coerceAtLeast(0L)
                                seekDraftMs = gestureTargetMs
                                1
                            } else if (change.position.x < size.width / 2f) {
                                2
                            } else {
                                3
                            }
                        }
                        when (dragMode) {
                            1 -> {
                                val deltaMs = (dragAmount.x * 120L).toLong()
                                val totalDur = player.duration.coerceAtLeast(durationMs)
                                gestureTargetMs = (gestureTargetMs + deltaMs).coerceIn(0L, totalDur)
                                seekDraftMs = gestureTargetMs
                                hudMessage = "${formatTime(gestureTargetMs)} / ${formatTime(totalDur)}"
                            }
                            2 -> {
                                activity?.window?.let { win ->
                                    val lp = win.attributes
                                    val cur = if (lp.screenBrightness < 0f) 0.5f else lp.screenBrightness
                                    val next = (cur - dragAmount.y / 600f).coerceIn(0.05f, 1.0f)
                                    lp.screenBrightness = next
                                    win.attributes = lp
                                    hudMessage = "亮度 ${(next * 100).toInt()}%"
                                }
                            }
                            3 -> {
                                val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                                if (abs(dragAmount.y) > 12f) {
                                    val step = if (dragAmount.y < 0f) 1 else -1
                                    val nextVol = (curVol + step).coerceIn(0, maxVol)
                                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                                    hudMessage = "音量 ${(nextVol * 100 / maxVol.coerceAtLeast(1))}%"
                                }
                            }
                        }
                    }
                )
            }
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    keepScreenOn = true
                    this.player = player
                }
            },
            update = { view ->
                if (view.player !== player) view.player = player
            }
        )

        // 中央手势 HUD 浮窗
        hudMessage?.let { msg ->
            Surface(
                modifier = Modifier.align(Alignment.Center),
                shape = RoundedCornerShape(12.dp),
                color = Color.Black.copy(alpha = 0.72f)
            ) {
                Text(
                    text = msg,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }

        // 顶部与底部控制栏
        AnimatedVisibility(
            visible = controlsVisible,
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // 顶栏
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "退出", tint = Color.White)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stream.pageTitle.ifBlank { "原生播放器" },
                            color = Color.White,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (removedAdSegments > 0) {
                            Text(
                                text = "已自动过滤 $removedAdSegments 段流内插播广告切片",
                                color = MaterialTheme.colorScheme.secondary,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                    TextButton(onClick = {
                        val nextIdx = (speedOptions.indexOf(playbackSpeed) + 1) % speedOptions.size
                        playbackSpeed = speedOptions[nextIdx]
                        player.setPlaybackSpeed(playbackSpeed)
                        hudMessage = "倍速 ${playbackSpeed}x"
                    }) {
                        Text("${playbackSpeed}x", color = Color.White)
                    }
                }

                // 底栏
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = {
                            if (player.playWhenReady && player.playbackState != Player.STATE_ENDED) {
                                player.pause()
                                isPlaying = false
                            } else {
                                if (player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
                                player.playWhenReady = true
                                player.play()
                                isPlaying = true
                            }
                        }) {
                            Icon(
                                if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = "播放/暂停",
                                tint = Color.White,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        val shownPos = if (isSeeking) seekDraftMs else currentPositionMs
                        Text(
                            text = formatTime(shownPos),
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Slider(
                            value = if (durationMs > 0L) (shownPos.toFloat() / durationMs).coerceIn(0f, 1f) else 0f,
                            enabled = durationMs > 0L,
                            onValueChange = { ratio ->
                                isSeeking = true
                                seekDraftMs = (ratio * durationMs).toLong().coerceIn(0L, durationMs)
                            },
                            onValueChangeFinished = {
                                isSeeking = false
                                seekToAndPlay(seekDraftMs)
                            },
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = formatTime(durationMs),
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall
                        )
                        IconButton(onClick = { isFullscreen = !isFullscreen }) {
                            Icon(
                                if (isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                                contentDescription = "切换横竖屏",
                                tint = Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
