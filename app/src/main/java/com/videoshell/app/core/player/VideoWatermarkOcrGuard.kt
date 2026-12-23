package com.videoshell.app.core.player

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.media3.ui.PlayerView
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

data class WatermarkAuditResult(
    val hasAdWatermark: Boolean,
    val matchedTag: String = "",
    val rawSnippet: String = ""
)

/**
 * 端侧离线 AI 画面硬编码水印/跑马灯广告检测器（0 API 费用、纯本地运行、隐私零上传）：
 * - 通过 PixelCopy 从 PlayerView 硬件渲染表面无感抽取 640x360 轻帧；
 * - 使用 Google ML Kit 端侧中文 OCR 识别画面文字；
 * - 精准检测“开元棋牌 / 澳门新葡京 / 美女直播 / 真人娱乐 / 电子捕鱼 / 赞助发布”等硬烧录赌博/低俗水印，
 *   为源自动打标降权（或给干净源打「纯净无广」并提升权重）。
 */
object VideoWatermarkOcrGuard {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val recognizerLock = Any()
    @Volatile
    private var recognizerRef: TextRecognizer? = null

    private val idleCloseRunnable = Runnable {
        synchronized(recognizerLock) {
            recognizerRef?.let { r ->
                runCatching { r.close() }
                recognizerRef = null
                Log.i("PerfBench", "OCR_IDLE_CLOSED_FREED_NATIVE_HEAP")
            }
        }
    }

    private fun acquireRecognizer(): TextRecognizer {
        mainHandler.removeCallbacks(idleCloseRunnable)
        return synchronized(recognizerLock) {
            recognizerRef ?: TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
                .also { recognizerRef = it }
        }
    }

    private fun scheduleIdleClose() {
        mainHandler.removeCallbacks(idleCloseRunnable)
        // 巡检闲置 25 秒自动关闭 TFLite/LSTM 原生识别器，归还 ~45-55MB Native Heap 内存
        mainHandler.postDelayed(idleCloseRunnable, 25_000L)
    }

    /** 兜底正则规则（识别带混淆/变体的引流域名与广告句式） */
    private val AD_REGEX_RULES: List<Pair<Regex, String>> = listOf(
        Regex("(澳门.{0,6}娱乐|香港.{0,6}六合|主营.{0,6}(棋牌|捕鱼|真人))", RegexOption.IGNORE_CASE) to "博彩广告",
        Regex("(官网\\s*[a-z0-9-]+\\.(com|cc|vip|bet|app|xyz)|www\\.[a-z0-9]{3,12}\\.(bet|vip))", RegexOption.IGNORE_CASE) to "引流网址"
    )

    /**
     * 从 PlayerView 的 SurfaceView 无感抓取缩小帧（640x360）并运行离线中文 OCR：
     * 优先匹配【预设 + 用户自定义】词库（抗空格拆分，如“开 元 棋 牌”同样命中），再跑正则兜底。
     */
    suspend fun auditCurrentFrame(
        playerView: PlayerView?,
        keywords: List<String> = emptyList()
    ): WatermarkAuditResult? {
        val surfaceView = playerView?.videoSurfaceView as? SurfaceView ?: return null
        if (!surfaceView.holder.surface.isValid || surfaceView.width <= 0 || surfaceView.height <= 0) {
            return null
        }
        val bmp = captureScaledBitmap(surfaceView) ?: return null
        return try {
            val recognizedText = runOcr(bmp)
            if (recognizedText.isBlank()) {
                WatermarkAuditResult(hasAdWatermark = false)
            } else {
                val normalized = recognizedText.replace("\n", " ").replace(Regex("\\s+"), " ")
                val compact = normalized.replace(" ", "")
                val hitKw = keywords.firstOrNull { kw ->
                    val cleanKw = kw.trim().replace(" ", "")
                    cleanKw.length >= 2 && (
                        normalized.contains(kw.trim(), ignoreCase = true) ||
                            compact.contains(cleanKw, ignoreCase = true)
                        )
                }
                if (hitKw != null) {
                    Log.i("PerfBench", "OCR_WATERMARK_HIT kw=$hitKw snippet=${normalized.take(60)}")
                    WatermarkAuditResult(
                        hasAdWatermark = true,
                        matchedTag = hitKw,
                        rawSnippet = normalized.take(60)
                    )
                } else {
                    val hitRe = AD_REGEX_RULES.firstOrNull { (re, _) -> re.containsMatchIn(normalized) }
                    if (hitRe != null) {
                        Log.i("PerfBench", "OCR_WATERMARK_HIT tag=${hitRe.second} snippet=${normalized.take(60)}")
                        WatermarkAuditResult(
                            hasAdWatermark = true,
                            matchedTag = hitRe.second,
                            rawSnippet = normalized.take(60)
                        )
                    } else {
                        WatermarkAuditResult(hasAdWatermark = false, rawSnippet = normalized.take(40))
                    }
                }
            }
        } catch (e: Exception) {
            Log.w("PerfBench", "OCR_WATERMARK_ERR=${e.message}")
            null
        } finally {
            bmp.recycle()
        }
    }

    private suspend fun captureScaledBitmap(surfaceView: SurfaceView): Bitmap? =
        suspendCancellableCoroutine { cont ->
            val targetW = 640
            val targetH = (640f * surfaceView.height / surfaceView.width.coerceAtLeast(1))
                .toInt()
                .coerceIn(240, 480)
            val bmp = runCatching { Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888) }.getOrNull()
            if (bmp == null) {
                cont.resume(null)
                return@suspendCancellableCoroutine
            }
            try {
                PixelCopy.request(surfaceView, bmp, { result ->
                    if (result == PixelCopy.SUCCESS) {
                        if (cont.isActive) cont.resume(bmp) else bmp.recycle()
                    } else {
                        bmp.recycle()
                        if (cont.isActive) cont.resume(null)
                    }
                }, mainHandler)
            } catch (_: Throwable) {
                bmp.recycle()
                if (cont.isActive) cont.resume(null)
            }
        }

    private suspend fun runOcr(bitmap: Bitmap): String = withContext(Dispatchers.Default) {
        val rec = acquireRecognizer()
        try {
            suspendCancellableCoroutine { cont ->
                val img = InputImage.fromBitmap(bitmap, 0)
                rec.process(img)
                    .addOnSuccessListener { visionText ->
                        if (cont.isActive) cont.resume(visionText.text.orEmpty())
                    }
                    .addOnFailureListener {
                        if (cont.isActive) cont.resume("")
                    }
            }
        } finally {
            scheduleIdleClose()
        }
    }
}
