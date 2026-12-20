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
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Floating advice window. Besides the live advice it can show a one-tap settlement bar
 * ("赢 / 输 / 和") for the round that just finished.
 */
class OverlayService : Service() {
    private var windowManager: WindowManager? = null
    private var root: LinearLayout? = null
    private var textView: TextView? = null
    private var settleText: TextView? = null
    private var settleRow: LinearLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var captureActive = true
    private var settleId = -1L
    private var suppressedSettleId = -1L

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ScreenCaptureService.ACTION_OCR_RESULT -> {
                    val text = intent.getStringExtra(ScreenCaptureService.EXTRA_OVERLAY_TEXT) ?: return
                    textView?.text = text
                    updateSettlement(intent.getLongExtra(ScreenCaptureService.EXTRA_SETTLE_ID, -1L))
                }
                ScreenCaptureService.ACTION_CAPTURE_STATE -> {
                    captureActive = intent.getBooleanExtra(ScreenCaptureService.EXTRA_CAPTURE_ACTIVE, false)
                    if (!captureActive) {
                        textView?.text =
                            "BLACKJACK AI\n屏幕采集已停止\n请回到 App 重新点击“授权屏幕采集”\n（系统录屏会占用唯一的屏幕采集）"
                        hideSettlement()
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 16, 24, 16)
            setBackgroundColor(Color.argb(228, 15, 23, 42))
            gravity = Gravity.CENTER
        }
        textView = TextView(this).apply {
            text = "BLACKJACK AI\n等待牌面识别…"
            setTextColor(Color.WHITE)
            setTextSize(13.5f)
            gravity = Gravity.CENTER
        }
        settleText = TextView(this).apply {
            setTextColor(Color.rgb(45, 212, 191))
            setTextSize(12.5f)
            gravity = Gravity.CENTER
            setPadding(0, 10, 0, 4)
            visibility = View.GONE
        }
        settleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        settleRow?.addView(actionButton("赢", Color.rgb(22, 163, 74)) {
            settleCurrent("WIN", "赢")
        })
        settleRow?.addView(actionButton("输", Color.rgb(185, 28, 28)) {
            settleCurrent("LOSS", "输")
        })
        settleRow?.addView(actionButton("和", Color.rgb(71, 85, 105)) {
            settleCurrent("PUSH", "和")
        })
        settleRow?.addView(actionButton("×", Color.rgb(51, 65, 85)) {
            suppressedSettleId = settleId
            hideSettlement()
        })
        container.addView(textView)
        container.addView(settleText)
        container.addView(settleRow)
        root = container

        val width = (resources.displayMetrics.widthPixels * 0.62f).toInt()
        val p = WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else WindowManager.LayoutParams.TYPE_PHONE,
            baseFlags() or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        )
        p.gravity = Gravity.TOP or Gravity.END
        p.x = 16
        p.y = 100
        params = p
        windowManager?.addView(container, p)

        val filter = IntentFilter().apply {
            addAction(ScreenCaptureService.ACTION_OCR_RESULT)
            addAction(ScreenCaptureService.ACTION_CAPTURE_STATE)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(receiver, filter)
    }

    private fun actionButton(label: String, color: Int, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(13f)
            gravity = Gravity.CENTER
            setPadding(30, 14, 30, 14)
            setBackgroundColor(color)
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = 8; marginEnd = 8 }
        }

    private fun settleCurrent(outcome: String, label: String) {
        val id = settleId
        if (id <= 0) return
        RoundStore.settle(this, id, outcome)
        suppressedSettleId = id
        Toast.makeText(this, "已记录：$label", Toast.LENGTH_SHORT).show()
        hideSettlement()
    }

    private fun updateSettlement(id: Long) {
        if (!captureActive || id <= 0 || id == suppressedSettleId) {
            hideSettlement()
            return
        }
        val record = RoundStore.find(this, id)
        if (record == null || record.outcome != null) {
            hideSettlement()
            return
        }
        settleId = id
        settleText?.text = "上一局：${Labels.handSummary(record)}\n这一局结果是？"
        settleText?.visibility = View.VISIBLE
        settleRow?.visibility = View.VISIBLE
        setTouchable(true)
    }

    private fun hideSettlement() {
        settleId = -1L
        settleText?.visibility = View.GONE
        settleRow?.visibility = View.GONE
        setTouchable(false)
    }

    private fun baseFlags(): Int =
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

    private fun setTouchable(touchable: Boolean) {
        val p = params ?: return
        val view = root ?: return
        p.flags = if (touchable) baseFlags() else baseFlags() or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        try {
            windowManager?.updateViewLayout(view, p)
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(receiver) }
        root?.let { windowManager?.removeView(it) }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
