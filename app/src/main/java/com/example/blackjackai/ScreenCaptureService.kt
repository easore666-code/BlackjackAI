package com.example.blackjackai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.PixelFormat
import android.graphics.RectF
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
    private val shoe = ShoeTracker()
    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var analyzer: OcrAnalyzer? = null
    private var handAnalyzer: OcrAnalyzer? = null
    private var tracker: StakeTableTracker? = null
    private var lastAnalyzeAt = 0L

    private var latestFrame: FrameState? = null
    private var handBusy = false
    private var activeHandKey: String? = null
    private var handPendingVariants: MutableList<Bitmap> = mutableListOf()
    private var handRanks: MutableList<String> = mutableListOf()
    private var pendingHand: HandRequest? = null
    private var cachedHandKey: String? = null
    private var cachedHand: List<String>? = null
    private var lastSeatFoundAt = 0L
    private var lastHandAttemptKey: String? = null
    private var lastHandAttemptAt = 0L

    private var activeRound: RoundDraft? = null
    private var handMissingSince = 0L
    private var pendingSettleId = -1L

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            broadcastCaptureState(false)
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
        mediaProjection.createVirtualDisplay(
            "BlackjackAI",
            metrics.widthPixels,
            metrics.heightPixels,
            metrics.densityDpi,
            0,
            reader?.surface,
            null,
            null
        )
        if (Settings.canDrawOverlays(this)) {
            try {
                startService(Intent(this, OverlayService::class.java))
            } catch (_: Exception) {
            }
        }
        tracker = StakeTableTracker()
        analyzer = OcrAnalyzer { text, lines, bitmap ->
            try {
                processFrame(text, lines, bitmap)
            } finally {
                bitmap.recycle()
            }
        }
        handAnalyzer = OcrAnalyzer { text, lines, bitmap ->
            try {
                processHand(text, lines)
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
            } finally {
                image.close()
            }
        }, null)
        broadcastCaptureState(true)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseCapture()
        broadcastCaptureState(false)
        super.onDestroy()
    }

    private fun processFrame(text: String, lines: List<OcrLine>, bitmap: Bitmap) {
        if (AppUiState.foreground || isOwnAppScreen(lines)) return
        val now = System.currentTimeMillis()
        val username = Prefs.stakeUsername(this)
        val parsed = tracker?.parse(lines, username, bitmap.width, bitmap.height, now) ?: return
        Diag.update(full = text)

        val region = parsed.hand
        val total = parsed.playerTotal
        val dealer = parsed.dealerUp
        val canReadHand = parsed.seatFound && total != null && dealer != null && region != null
        val frameKey = if (canReadHand) "${parsed.seatIndex}|$total|$dealer" else null

        var cardsFromFull: List<String>? = null
        if (canReadHand && region != null && total != null) {
            val regionLines = lines.filter { inRegion(it, region) }
            Diag.update(region = regionLines.joinToString(" | ") { it.text })
            val ranks = HandCardParser.extractRanks(regionLines)
            cardsFromFull = HandCardParser.findHand(ranks, total)
        }

        val frame = FrameState(username, parsed, frameKey)
        latestFrame = frame

        if (frameKey == null) {
            cachedHandKey = null
            cachedHand = null
            recyclePendingHand()
        } else if (cardsFromFull != null) {
            cachedHandKey = frameKey
            cachedHand = cardsFromFull
        } else if (cachedHandKey != frameKey) {
            cachedHandKey = frameKey
            cachedHand = null
        }

        val cards = if (cachedHandKey == frameKey) cachedHand else null
        updateRound(parsed, cards, now)
        broadcastFrame(frame, cards)

        if (frameKey != null && cachedHand == null) {
            if (handBusy) {
                if (activeHandKey != frameKey && pendingHand?.key != frameKey) {
                    val request = buildHandRequest(frameKey, bitmap, region) ?: return
                    recyclePendingHand()
                    pendingHand = request
                }
            } else if (lastHandAttemptKey != frameKey || now - lastHandAttemptAt >= HAND_RETRY_MS) {
                val request = buildHandRequest(frameKey, bitmap, region) ?: return
                Diag.resetCrop()
                startHand(request)
            }
        }
    }

    private fun processHand(text: String, lines: List<OcrLine>) {
        val key = activeHandKey
        val frame = latestFrame
        val total = frame?.parsed?.playerTotal
        if (key == null || frame == null || frame.key != key || total == null) {
            finishHand()
            return
        }
        if (cachedHandKey == key && cachedHand != null) {
            finishHand()
            return
        }
        Diag.appendCrop(text)
        handRanks += HandCardParser.extractRanks(lines)
        val hand = HandCardParser.findHand(handRanks, total)
        if (hand != null) {
            cachedHandKey = key
            cachedHand = hand
            updateRound(frame.parsed, hand, System.currentTimeMillis())
            broadcastFrame(frame, hand)
            finishHand()
            return
        }
        if (handPendingVariants.isNotEmpty()) {
            analyzeNextVariant()
        } else {
            finishHand()
        }
    }

    private fun startHand(request: HandRequest) {
        handBusy = true
        activeHandKey = request.key
        handRanks.clear()
        handPendingVariants.forEach { it.recycle() }
        handPendingVariants = request.bitmaps.toMutableList()
        lastHandAttemptKey = request.key
        lastHandAttemptAt = System.currentTimeMillis()
        analyzeNextVariant()
    }

    private fun analyzeNextVariant() {
        if (handPendingVariants.isEmpty()) {
            finishHand()
            return
        }
        val next = handPendingVariants.removeAt(0)
        val ocr = handAnalyzer
        if (ocr == null) {
            next.recycle()
            finishHand()
            return
        }
        ocr.analyze(next)
    }

    private fun finishHand() {
        handBusy = false
        activeHandKey = null
        handRanks.clear()
        handPendingVariants.forEach { it.recycle() }
        handPendingVariants.clear()
        val pending = pendingHand
        pendingHand = null
        if (pending != null) {
            val current = latestFrame
            if (current != null && current.key == pending.key && cachedHandKey != pending.key) {
                startHand(pending)
            } else {
                pending.bitmaps.forEach { it.recycle() }
            }
        }
    }

    private fun exitHand() {
        handBusy = false
        activeHandKey = null
        handRanks.clear()
        handPendingVariants.forEach { it.recycle() }
        handPendingVariants.clear()
    }

    private fun recyclePendingHand() {
        pendingHand?.bitmaps?.forEach { it.recycle() }
        pendingHand = null
    }

    private fun updateRound(parsed: StakeParseResult, cards: List<String>?, now: Long) {
        if (!parsed.seatFound) return
        val total = parsed.playerTotal
        val dealer = parsed.dealerUp
        if (total != null) {
            handMissingSince = 0L
            if (dealer != null) {
                val values = cards?.let { HandCardParser.toValues(it) }
                val advice = if (values != null) {
                    val results = ProbEngine.evaluate(values, dealer, shoe.snapshot())
                    val best = results.firstOrNull()
                    if (best != null) {
                        val winPct = (best.winRate * 100).toInt()
                        val evStr = String.format("%.2f", best.ev)
                        BlackjackEngine.Advice(
                            action = best.action,
                            reason = "胜率" + winPct + "% EV " + evStr,
                            probability = winPct
                        )
                    } else {
                        BlackjackEngine.advise(values, dealer)
                    }
                } else {
                    BlackjackEngine.adviseTotal(total, dealer)
                }
                val cardLabel = cards?.let { HandCardParser.label(it) } ?: ""
                val draft = activeRound
                if (draft == null || draft.seatIndex != parsed.seatIndex) {
                    if (draft != null) finalizeRound()
                    activeRound = RoundDraft(now, now, parsed.seatIndex, cardLabel, total, dealer, advice.action)
                } else {
                    draft.cards = cardLabel
                    draft.total = total
                    draft.dealerUp = dealer
                    draft.advice = advice.action
                }
            }
        } else if (activeRound != null) {
            if (parsed.busted) activeRound?.busted = true
            if (handMissingSince == 0L) {
                handMissingSince = now
            } else if (now - handMissingSince >= ROUND_GAP_MS) {
                finalizeRound()
            }
        }
    }

    private fun finalizeRound() {
        val draft = activeRound ?: return
        val record = RoundRecord(
            id = draft.id,
            time = draft.time,
            cards = draft.cards,
            total = draft.total,
            dealerUp = draft.dealerUp,
            advice = draft.advice,
            outcome = null,
            busted = draft.busted
        )
        RoundStore.append(this, record)
        pendingSettleId = draft.id
        activeRound = null
        handMissingSince = 0L
    }

    private fun broadcastFrame(frame: FrameState, cards: List<String>?) {
        val now = System.currentTimeMillis()
        if (frame.parsed.seatFound) {
            lastSeatFoundAt = now
        } else if (lastSeatFoundAt > 0 && now - lastSeatFoundAt < 2500) {
            return
        }
        if (pendingSettleId > 0 && !RoundStore.isPending(this, pendingSettleId)) {
            pendingSettleId = -1L
        }
        val overlay = buildOverlayText(frame.username, frame.parsed, cards)
        Diag.update(summary = buildSummary(frame.parsed, cards))
        sendBroadcast(Intent(ACTION_OCR_RESULT).setPackage(packageName).apply {
            putExtra(EXTRA_OVERLAY_TEXT, overlay)
            putExtra(EXTRA_PLAYER_TOTAL, frame.parsed.playerTotal ?: 0)
            putExtra(EXTRA_DEALER_UP, frame.parsed.dealerUp ?: 0)
            putExtra(EXTRA_PLAYER_CARDS, cards?.let { HandCardParser.toValues(it).toIntArray() } ?: IntArray(0))
            putExtra(EXTRA_SETTLE_ID, pendingSettleId)
        })
    }

    private fun buildSummary(parsed: StakeParseResult, cards: List<String>?): String {
        val seat = parsed.seatName ?: "—"
        val total = parsed.playerTotal
        val dealer = parsed.dealerUp
        val advice = if (total != null && dealer != null) {
            if (cards != null) {
                val results = ProbEngine.evaluate(HandCardParser.toValues(cards), dealer, shoe.snapshot())
                results.firstOrNull()?.action
                    ?: BlackjackEngine.advise(HandCardParser.toValues(cards), dealer).action
            } else {
                BlackjackEngine.adviseTotal(total, dealer).action
            }
        } else {
            "—"
        }
        return "座位=" + seat + "（索引 " + parsed.seatIndex + "） 庄家=" +
            Labels.dealer(dealer ?: 0) + " 我=" + (total ?: "—") +
            " 牌面=" + (cards?.let { HandCardParser.label(it) } ?: "未识别") +
            " 建议=" + advice + " 待结算=" + (pendingSettleId > 0)
    }

    private fun buildOverlayText(username: String, parsed: StakeParseResult, cards: List<String>?): String {
        if (username.isBlank()) {
            return "BLACKJACK AI\n请先在 App 填写 Stake 用户名"
        }
        if (!parsed.seatFound) {
            val names = parsed.detectedNames.joinToString(" / ")
            return if (names.isEmpty()) {
                "BLACKJACK AI\n未找到您的座位：" + username + "\n（未读到座位名）"
            } else {
                "BLACKJACK AI\n未找到您的座位：" + username + "\n识别到：" + names
            }
        }
        val seat = parsed.seatName ?: username
        val title = "BLACKJACK AI · " + seat
        if (parsed.busted) {
            val dealerText = parsed.dealerUp?.let { Labels.dealer(it) }
            return if (dealerText != null) {
                title + "\n庄家 " + dealerText + " ｜ 我 爆牌"
            } else {
                title + "\n本轮结果：爆牌"
            }
        }
        val total = parsed.playerTotal
        if (total == null) {
            return title + "\n等待发牌…"
        }
        val dealer = parsed.dealerUp
        val handText = if (cards != null) {
            "我 " + HandCardParser.label(cards) + " = " + total
        } else {
            "我 " + total
        }
        if (dealer == null) {
            return title + "\n" + handText + "\n等待庄家明牌…"
        }

        // 真实概率计算
        val values = cards?.let { HandCardParser.toValues(it) }
        if (values != null) {
            val results = ProbEngine.evaluate(values, dealer, shoe.snapshot())
            val best = results.firstOrNull()
            if (best != null) {
                val winPct = (best.winRate * 100).toInt()
                val bustPct = (best.bustRate * 100).toInt()
                val evStr = String.format("%.2f", best.ev)
                val insurance = if (dealer == 1) "\n保险：不买" else ""
                return title + "\n庄家 " + Labels.dealer(dealer) + " ｜ " + handText + "\n" +
                    "建议：" + Labels.advice(best.action) + "\n" +
                    "胜率 " + winPct + "%  爆牌 " + bustPct + "%  EV " + evStr + insurance
            }
        }

        // 回退到基本策略
        val advice = if (values != null) {
            BlackjackEngine.advise(values, dealer)
        } else {
            BlackjackEngine.adviseTotal(total, dealer)
        }
        val insurance = if (BlackjackEngine.insuranceNote(dealer) != null) {
            "\n保险：不买（基本策略）"
        } else {
            ""
        }
        val note = if (cards == null) "\n注：未识别牌面，按硬牌计算" else ""
        return title + "\n庄家 " + Labels.dealer(dealer) + " ｜ " + handText + "\n" +
            "建议：" + Labels.advice(advice.action) + insurance + note
    }

    private fun isOwnAppScreen(lines: List<OcrLine>): Boolean = lines.any {
        it.text.contains("实时分析仪表盘") || it.text.contains("授权屏幕采集") ||
            it.text.contains("Stake 用户名") || it.text.contains("分析策略") ||
            it.text.contains("战绩统计") || it.text.contains("识别诊断") ||
            it.text.contains("最近记录") || it.text.contains("清空战绩") ||
            it.text.contains("识别调试")
    }

    private fun inRegion(line: OcrLine, region: HandRegion): Boolean =
        line.centerX in (region.left - 10)..(region.right + 10) &&
            line.centerY in (region.top - 10)..(region.bottom + 10)

    private fun buildHandRequest(key: String, bitmap: Bitmap, region: HandRegion?): HandRequest? {
        if (region == null || region.width < 20 || region.height < 20) return null
        return try {
            val left = region.left.coerceIn(0, bitmap.width - 1)
            val top = region.top.coerceIn(0, bitmap.height - 1)
            val width = region.width.coerceIn(1, bitmap.width - left)
            val height = region.height.coerceIn(1, bitmap.height - top)
            val crop = Bitmap.createBitmap(bitmap, left, top, width, height)
            val base = Bitmap.createScaledBitmap(
                crop,
                (width * 2.4f).toInt(),
                (height * 2.4f).toInt(),
                true
            )
            if (base !== crop) crop.recycle()
            HandRequest(key, mutableListOf(base, rotateBitmap(base, 20f), rotateBitmap(base, -20f)))
        } catch (_: Exception) {
            null
        }
    }

    private fun rotateBitmap(source: Bitmap, degrees: Float): Bitmap {
        val matrix = Matrix()
        matrix.postRotate(degrees)
        val bounds = RectF(0f, 0f, source.width.toFloat(), source.height.toFloat())
        matrix.mapRect(bounds)
        val rotated = Bitmap.createBitmap(
            bounds.width().toInt(),
            bounds.height().toInt(),
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(rotated)
        matrix.postTranslate(-bounds.left, -bounds.top)
        canvas.drawBitmap(source, matrix, null)
        return rotated
    }

    private fun broadcastCaptureState(active: Boolean) {
        sendBroadcast(
            Intent(ACTION_CAPTURE_STATE).setPackage(packageName)
                .putExtra(EXTRA_CAPTURE_ACTIVE, active)
        )
    }

    private fun releaseCapture() {
        finalizeRound()
        reader?.setOnImageAvailableListener(null, null)
        reader?.close()
        reader = null
        analyzer?.close()
        analyzer = null
        handAnalyzer?.close()
        handAnalyzer = null
        exitHand()
        recyclePendingHand()
        cachedHandKey = null
        cachedHand = null
        latestFrame = null
        lastSeatFoundAt = 0L
        lastHandAttemptKey = null
        lastHandAttemptAt = 0L
        activeRound = null
        handMissingSince = 0L
        pendingSettleId = -1L
        tracker?.reset()
        projection?.unregisterCallback(projectionCallback)
        projection?.stop()
        projection = null
        lastAnalyzeAt = 0L
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "Blackjack AI", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private data class RoundDraft(
        val id: Long,
        val time: Long,
        val seatIndex: Int,
        var cards: String,
        var total: Int,
        var dealerUp: Int,
        var advice: String,
        var busted: Boolean = false
    )

    private data class FrameState(
        val username: String,
        val parsed: StakeParseResult,
        val key: String?
    )

    private data class HandRequest(val key: String, val bitmaps: List<Bitmap>)

    companion object {
        const val ACTION_OCR_RESULT = "com.example.blackjackai.OCR_RESULT"
        const val ACTION_CAPTURE_STATE = "com.example.blackjackai.CAPTURE_STATE"
        const val EXTRA_OVERLAY_TEXT = "overlay_text"
        const val EXTRA_PLAYER_TOTAL = "player_total"
        const val EXTRA_DEALER_UP = "dealer_up"
        const val EXTRA_PLAYER_CARDS = "player_cards"
        const val EXTRA_SETTLE_ID = "settle_id"
        const val EXTRA_CAPTURE_ACTIVE = "capture_active"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_DATA = "projection_data"
        private const val CHANNEL = "blackjack_capture"
        private const val HAND_RETRY_MS = 1200L
        private const val ROUND_GAP_MS = 2500L
    }

    private fun imageToBitmap(image: android.media.Image): Bitmap? {
        val plane = image.planes.firstOrNull() ?: return null
        val pixelStride = plane.pixelStride
        val rowPadding = plane.rowStride - pixelStride * image.width
        val bitmap = Bitmap.createBitmap(
            image.width + rowPadding / pixelStride,
            image.height,
            Bitmap.Config.ARGB_8888
        )
        val buffer: ByteBuffer = plane.buffer
        bitmap.copyPixelsFromBuffer(buffer)
        return Bitmap.createBitmap(bitmap, 0, 0, image.width, image.height).also { bitmap.recycle() }
    }
}