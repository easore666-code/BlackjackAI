package com.example.blackjackai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Bitmap
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.WindowManager
import java.nio.ByteBuffer

class ScreenCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var analyzer: OcrAnalyzer? = null
    private var lastAnalyzeAt = 0L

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
        analyzer = OcrAnalyzer { text, cards ->
            sendBroadcast(Intent(ACTION_OCR_RESULT).apply {
                putExtra(EXTRA_OCR_TEXT, text)
                putExtra(EXTRA_OCR_CARDS, cards.toIntArray())
            })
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

    private fun releaseCapture() {
        reader?.setOnImageAvailableListener(null, null)
        reader?.close()
        reader = null
        analyzer?.close()
        analyzer = null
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

    companion object {
        const val ACTION_OCR_RESULT = "com.example.blackjackai.OCR_RESULT"
        const val EXTRA_OCR_TEXT = "ocr_text"
        const val EXTRA_OCR_CARDS = "ocr_cards"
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
