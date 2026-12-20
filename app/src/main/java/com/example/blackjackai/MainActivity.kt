package com.example.blackjackai

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.os.Build

class MainActivity : Activity() {
    private lateinit var playerInput: EditText
    private lateinit var dealerInput: EditText
    private lateinit var result: TextView
    private val projectionRequest = 501
    private val ocrReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val cards = intent?.getIntArrayExtra(ScreenCaptureService.EXTRA_OCR_CARDS)?.toList().orEmpty()
            val text = intent?.getStringExtra(ScreenCaptureService.EXTRA_OCR_TEXT).orEmpty()
            if (cards.size >= 3) {
                dealerInput.setText(cards.first().toString())
                playerInput.setText(cards.drop(1).joinToString(","))
                result.text = "已识别：庄家 ${cards.first()}；玩家 ${cards.drop(1).joinToString(",")}\n请核对牌面后点击“分析策略”"
            } else if (text.isNotBlank()) {
                result.text = "识别到文字，但牌面不足 3 张，请调整画面后重试\n$text"
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 24, 24, 24); setBackgroundColor(Color.rgb(15, 23, 42)) }
        fun title(text: String, size: Float = 16f) = TextView(this).apply { this.text = text; textSize = size; setTextColor(Color.WHITE); setPadding(0, 8, 0, 8) }
        root.addView(title("BLACKJACK AI", 28f)); root.addView(title("实时分析仪表盘 · 可先手动验证策略", 14f))
        playerInput = EditText(this).apply { hint = "玩家牌，例如：10,6（A 写 1）"; setTextColor(Color.WHITE); setHintTextColor(Color.LTGRAY); inputType = 2 }
        dealerInput = EditText(this).apply { hint = "庄家明牌，例如：10"; setTextColor(Color.WHITE); setHintTextColor(Color.LTGRAY); inputType = 2 }
        root.addView(playerInput); root.addView(dealerInput)
        root.addView(Button(this).apply { text = "分析策略"; setOnClickListener { analyzeHand() } })
        result = title("等待输入牌面…", 18f).apply { setTextColor(Color.rgb(45, 212, 191)); gravity = Gravity.CENTER; minimumHeight = 120 }
        root.addView(result)
        root.addView(Button(this).apply { text = "授权屏幕采集"; setOnClickListener { requestCapture() } })
        root.addView(Button(this).apply { text = "从屏幕识别牌面"; setOnClickListener { Toast.makeText(this@MainActivity, "正在识别屏幕牌面…", Toast.LENGTH_SHORT).show() } })
        root.addView(Button(this).apply { text = "开启悬浮窗建议"; setOnClickListener { openOverlaySettings() } })
        root.addView(title("说明：当前版本已具备采集入口和策略引擎；真实牌面 OCR 需要后续接入训练好的模型。", 12f))
        setContentView(root)
        val filter = IntentFilter(ScreenCaptureService.ACTION_OCR_RESULT)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(ocrReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(ocrReceiver, filter)
    }

    override fun onDestroy() {
        unregisterReceiver(ocrReceiver)
        super.onDestroy()
    }

    private fun analyzeHand() {
        try {
            val cards = playerInput.text.toString().split(",", " ").filter { it.isNotBlank() }.map { it.trim().toInt() }
            val advice = BlackjackEngine.advise(cards, dealerInput.text.toString().trim().toInt())
            result.text = "建议：${advice.action}\n${advice.reason}\n置信度：${advice.probability}%"
        } catch (_: Exception) { result.text = "请输入格式：玩家 10,6；庄家 10" }
    }

    private fun requestCapture() {
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(manager.createScreenCaptureIntent(), projectionRequest)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == projectionRequest && resultCode == RESULT_OK && data != null) {
            val service = Intent(this, ScreenCaptureService::class.java).apply { putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode); putExtra(ScreenCaptureService.EXTRA_DATA, data) }
            startForegroundService(service)
            Toast.makeText(this, "屏幕采集已启动", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openOverlaySettings() {
        if (!Settings.canDrawOverlays(this)) startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        else { startService(Intent(this, OverlayService::class.java)); Toast.makeText(this, "悬浮窗已启动", Toast.LENGTH_SHORT).show() }
    }
}
