package com.example.blackjackai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.WindowManager
import java.nio.ByteBuffer

class ScreenCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var analyzer: OcrAnalyzer? = null
    private var handAnalyzer: OcrAnalyzer? = null
    private var tracker: StakeTableTracker? = null
    private var lastAnalyzeAt = 0L

    private var latestFrame: FrameState? = null
    private var handBusy = false
    private var activeHandKey: String? = null
    private var pendingHand: HandRequest? = null
    private var cachedHandKey: String? = null
    private var cachedHand: List<String>? = null
    private var lastSeatFoundAt = 0L
    private var lastWaiting = false

    // Android 14+ (targetSdk 34+) requires a registered MediaProjection.Callback before
    // createVirtualDisplay(). Without it the system throws IllegalStateException and the
    // capture service crashes as soon as the user grants screen capture.
    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            // The user or the system ended screen sharing; don't keep the capture service alive.
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel()
        val notification = Notification.Builder(this, CHANNEL)
            .setContentTitle("Blackjack AI 正在分析")
            .setContentText("屏幕采集已启动，识别模块等待画面帧")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .build()
        startForeground(7, notification)
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        val data = intent?.getParcelableExtra<Intent>(EXTRA_DATA)
        if (data == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        // Stop any previous capture session before starting a new one.
        releaseCapture()
        val mediaProjection = manager.getMediaProjection(resultCode, data)
        if (mediaProjection == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        mediaProjection.registerCallback(projectionCallback, null)
        projection = mediaProjection
        val metrics = DisplayMetrics()
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        reader = ImageReader.newInstance(metrics.widthPixels, metrics.heightPixels, PixelFormat.RGBA_8888, 2)
        mediaProjection.createVirtualDisplay("BlackjackAI", metrics.widthPixels, metrics.heightPixels, metrics.densityDpi,
            0, reader?.surface, null, null)
        // Bring up the advice overlay automatically when the user already granted overlay access.
        if (Settings.canDrawOverlays(this)) {
            try {
                startService(Intent(this, OverlayService::class.java))
            } catch (_: Exception) {
                // The overlay can still be started manually from the main screen.
            }
        }
        tracker = StakeTableTracker()
        analyzer = OcrAnalyzer { _, lines, bitmap ->
            try {
                processFrame(lines, bitmap)
            } finally {
                bitmap.recycle()
            }
        }
        handAnalyzer = OcrAnalyzer { _, lines, bitmap ->
            try {
                processHand(lines)
            } finally {
                bitmap.recycle()
            }
        }
        reader?.setOnImageAvailableListener({ source ->
            val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val now = System.currentTimeMillis()
                if (now - lastAnalyzeAt >= 900L) {
                    lastAnalyzeAt = now
                    imageToBitmap(image)?.let { bitmap -> analyzer?.analyze(bitmap) }
                }
            } finally { image.close() }
        }, null)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseCapture()
        super.onDestroy()
    }

    private fun processFrame(lines: List<OcrLine>, bitmap: Bitmap) {
        // Don't let the app's own UI (when the user switches back to check the result)
        // overwrite the last table reading.
        if (isOwnAppScreen(lines)) return
        val username = Prefs.stakeUsername(this)
        val parsed = tracker?.parse(lines, username, bitmap.width, bitmap.height, System.currentTimeMillis()) ?: return
        val width = bitmap.width
        val height = bitmap.height
        val waiting = tracker?.isWaitingForNextRound(lines, width, height) == true
        if (!waiting && lastWaiting) {
            // A new round is starting; discard cards cached for the previous round.
            cachedHandKey = null
            cachedHand = null
        }
        lastWaiting = waiting

        val frameKey = if (parsed.seatFound && parsed.playerTotal != null && parsed.dealerUp != null && parsed.hand != null) {
            "${parsed.seatIndex}|${parsed.playerTotal}|${parsed.dealerUp}"
        } else null
        val frame = FrameState(username, parsed, frameKey)
        latestFrame = frame

        if (frameKey == null) {
            cachedHandKey = null
            cachedHand = null
        } else if (cachedHandKey != frameKey) {
            cachedHandKey = frameKey
            cachedHand = null
        }
        if (pendingHand != null && pendingHand?.key != frameKey) {
            pendingHand?.bitmap?.recycle()
            pendingHand = null
        }

        broadcastFrame(frame, if (cachedHandKey == frameKey) cachedHand else null)

        if (frameKey != null && cachedHand == null) {
            val region = parsed.hand ?: return
            val crop = cropHand(bitmap, region) ?: return
            val request = HandRequest(frameKey, crop)
            if (handBusy) {
                pendingHand?.bitmap?.recycle()
                pendingHand = request
            } else {
                startHand(request)
            }
        }
    }

    private fun processHand(lines: List<OcrLine>) {
        handBusy = false
        val key = activeHandKey
        activeHandKey = null
        val frame = latestFrame
        val total = frame?.parsed?.playerTotal
        if (key != null && frame != null && frame.key == key && total != null) {
            val ranks = HandCardParser.extractRanks(lines)
            val hand = HandCardParser.findHand(ranks, total)
            if (hand != null) {
                cachedHandKey = key
                cachedHand = hand
                broadcastFrame(frame, hand)
            }
        }
        val pending = pendingHand
        pendingHand = null
        if (pending != null) {
            val current = latestFrame
            if (current != null && current.key == pending.key && cachedHandKey != pending.key) {
                startHand(pending)
            } else {
                pending.bitmap.recycle()
            }
        }
    }

    private fun startHand(request: HandRequest) {
        val ocr = handAnalyzer
        if (ocr == null) {
            request.bitmap.recycle()
            return
        }
        handBusy = true
        activeHandKey = request.key
        ocr.analyze(request.bitmap)
    }

    private fun broadcastFrame(frame: FrameState, cards: List<String>?) {
        val now = System.currentTimeMillis()
        if (frame.parsed.seatFound) {
            lastSeatFoundAt = now
        } else if (lastSeatFoundAt > 0 && now - lastSeatFoundAt < 2500) {
            // Ignore a transient username miss; keep showing the last known reading.
            return
        }
        val overlay = buildOverlayText(frame.username, frame.parsed, cards)
        sendBroadcast(Intent(ACTION_OCR_RESULT).setPackage(packageName).apply {
            putExtra(EXTRA_OVERLAY_TEXT, overlay)
            putExtra(EXTRA_PLAYER_TOTAL, frame.parsed.playerTotal ?: 0)
            putExtra(EXTRA_DEALER_UP, frame.parsed.dealerUp ?: 0)
            putExtra(EXTRA_PLAYER_CARDS, cards?.let { HandCardParser.toValues(it).toIntArray() } ?: IntArray(0))
        })
    }

    private fun buildOverlayText(username: String, parsed: StakeParseResult, cards: List<String>?): String {
        if (username.isBlank()) return "BLACKJACK AI\n请先在 App 填写 Stake 用户名"
        if (!parsed.seatFound) {
            val names = parsed.detectedNames.joinToString(" / ")
            return if (names.isEmpty()) {
                "BLACKJACK AI\n未找到您的座位：$username\n（未读到座位名）"
            } else {
                "BLACKJACK AI\n未找到您的座位：$username\n识别到：$names"
            }
        }
        val seat = parsed.seatName ?: username
        if (parsed.busted) {
            val dealerText = parsed.dealerUp?.let { dealerLabel(it) }
            return if (dealerText != null) {
                "BLACKJACK AI\n庄家 $dealerText ｜ 我 爆牌\n定位：$seat"
            } else {
                "BLACKJACK AI\n已定位座位：$seat\n本轮结果：爆牌"
            }
        }
        val total = parsed.playerTotal
        if (total == null) {
            return "BLACKJACK AI\n已定位座位：$seat\n等待发牌…"
        }
        val dealer = parsed.dealerUp
        val handText = if (cards != null) "我 ${HandCardParser.label(cards)} = $total" else "我 $total"
        if (dealer == null) {
            return "BLACKJACK AI\n$handText\n等待庄家明牌…"
        }
        val advice = if (cards != null) {
            BlackjackEngine.advise(HandCardParser.toValues(cards), dealer)
        } else {
            BlackjackEngine.advise(listOf(total), dealer)
        }
        val note = if (cards == null) "\n注：未识别牌面，按硬牌计算" else ""
        return "BLACKJACK AI\n庄家 ${dealerLabel(dealer)} ｜ $handText\n建议：${adviceLabel(advice.action)}$note"
    }

    private fun isOwnAppScreen(lines: List<OcrLine>): Boolean = lines.any {
        it.text.contains("实时分析仪表盘") || it.text.contains("授权屏幕采集") ||
            it.text.contains("Stake 用户名") || it.text.contains("分析策略")
    }

    private fun cropHand(bitmap: Bitmap, region: HandRegion): Bitmap? {
        if (region.width < 20 || region.height < 20) return null
        return try {
            val left = region.left.coerceIn(0, bitmap.width - 1)
            val top = region.top.coerceIn(0, bitmap.height - 1)
            val width = region.width.coerceIn(1, bitmap.width - left)
            val height = region.height.coerceIn(1, bitmap.height - top)
            val crop = Bitmap.createBitmap(bitmap, left, top, width, height)
            val scaled = Bitmap.createScaledBitmap(crop, width * 2, height * 2, true)
            if (scaled !== crop) crop.recycle()
            scaled
        } catch (_: Exception) {
            null
        }
    }

    private fun releaseCapture() {
        reader?.setOnImageAvailableListener(null, null)
        reader?.close()
        reader = null
        analyzer?.close()
        analyzer = null
        handAnalyzer?.close()
        handAnalyzer = null
        pendingHand?.bitmap?.recycle()
        pendingHand = null
        handBusy = false
        activeHandKey = null
        cachedHandKey = null
        cachedHand = null
        latestFrame = null
        lastSeatFoundAt = 0L
        lastWaiting = false
        tracker?.reset()
        projection?.unregisterCallback(projectionCallback)
        projection?.stop()
        projection = null
        lastAnalyzeAt = 0L
    }

    private fun dealerLabel(value: Int): String = if (value == 1) "A" else value.toString()

    private fun adviceLabel(action: String): String = when (action) {
        "HIT" -> "要牌 HIT"
        "STAND" -> "停牌 STAND"
        "DOUBLE" -> "加倍 DOUBLE"
        "SPLIT" -> "分牌 SPLIT"
        "BLACKJACK" -> "BLACKJACK"
        else -> action
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "Blackjack AI", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private data class FrameState(
        val username: String,
        val parsed: StakeParseResult,
        val key: String?
    )

    private data class HandRequest(val key: String, val bitmap: Bitmap)

    companion object {
        const val ACTION_OCR_RESULT = "com.example.blackjackai.OCR_RESULT"
        const val EXTRA_OVERLAY_TEXT = "overlay_text"
        const val EXTRA_PLAYER_TOTAL = "player_total"
        const val EXTRA_DEALER_UP = "dealer_up"
        const val EXTRA_PLAYER_CARDS = "player_cards"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_DATA = "projection_data"
        private const val CHANNEL = "blackjack_capture"
    }

    private fun imageToBitmap(image: android.media.Image): Bitmap? {
        val plane = image.planes.firstOrNull() ?: return null
        val pixelStride = plane.pixelStride
        val rowPadding = plane.rowStride - pixelStride * image.width
        val bitmap = Bitmap.createBitmap(image.width + rowPadding / pixelStride, image.height, Bitmap.Config.ARGB_8888)
        val buffer: ByteBuffer = plane.buffer
        bitmap.copyPixelsFromBuffer(buffer)
        return Bitmap.createBitmap(bitmap, 0, 0, image.width, image.height).also { bitmap.recycle() }
    }
}
