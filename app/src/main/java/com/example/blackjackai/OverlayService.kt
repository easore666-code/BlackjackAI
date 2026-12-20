package com.example.blackjackai

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView

class OverlayService : Service() {
    private var windowManager: WindowManager? = null
    private var view: TextView? = null
    private val ocrReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val text = intent?.getStringExtra(ScreenCaptureService.EXTRA_OVERLAY_TEXT) ?: return
            view?.text = text
        }
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        view = TextView(this).apply {
            text = "BLACKJACK AI\n等待牌面识别…"
            setTextColor(Color.WHITE); setTextSize(14f); setPadding(20, 14, 20, 14)
            setBackgroundColor(Color.argb(220, 15, 23, 42))
            gravity = Gravity.CENTER
            // Keep the window in the top-right corner so its own text stays inside the region
            // the parser ignores when the screen is captured again.
            maxWidth = (resources.displayMetrics.widthPixels * 0.62f).toInt()
        }
        val type = if (android.os.Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        val params = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT)
        params.gravity = Gravity.TOP or Gravity.END; params.x = 16; params.y = 100
        windowManager?.addView(view, params)
        val filter = IntentFilter(ScreenCaptureService.ACTION_OCR_RESULT)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(ocrReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(ocrReceiver, filter)
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(ocrReceiver) }
        view?.let { windowManager?.removeView(it) }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
