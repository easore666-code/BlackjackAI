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
    private lateinit var usernameInput: EditText
    private lateinit var result: TextView
    private val projectionRequest = 501
    private val ocrReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val overlayText = intent?.getStringExtra(ScreenCaptureService.EXTRA_OVERLAY_TEXT) ?: return
            val playerTotal = intent.getIntExtra(ScreenCaptureService.EXTRA_PLAYER_TOTAL, 0)
            val dealerUp = intent.getIntExtra(ScreenCaptureService.EXTRA_DEALER_UP, 0)
            val cards = intent.getIntArrayExtra(ScreenCaptureService.EXTRA_PLAYER_CARDS) ?: IntArray(0)
            if (playerTotal > 0 && dealerUp > 0) {
                playerInput.setText(if (cards.isNotEmpty()) cards.joinToString(",") else playerTotal.toString())
                dealerInput.setText(if (dealerUp == 1) "A" else dealerUp.toString())
            }
            result.text = overlayText.removePrefix("BLACKJACK AI\n")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 24, 24, 24); setBackgroundColor(Color.rgb(15, 23, 42)) }
        fun title(text: String, size: Float = 16f) = TextView(this).apply { this.text = text; textSize = size; setTextColor(Color.WHITE); setPadding(0, 8, 0, 8) }
        root.addView(title("BLACKJACK AI", 28f)); root.addView(title("实时分析仪表盘 · 可先手动验证策略", 14f))
        root.addView(title("Stake 用户名（用于在任意座位自动定位您）", 12f))
        usernameInput = EditText(this).apply {
            hint = "Stake 用户名"
            setTextColor(Color.WHITE); setHintTextColor(Color.LTGRAY); setSingleLine()
            setText(Prefs.stakeUsername(this@MainActivity))
        }
        root.addView(usernameInput)
        playerInput = EditText(this).apply { hint = "玩家牌，例如：10,6（A 写 A 或 1）"; setTextColor(Color.WHITE); setHintTextColor(Color.LTGRAY) }
        dealerInput = EditText(this).apply { hint = "庄家明牌，例如：10 或 A"; setTextColor(Color.WHITE); setHintTextColor(Color.LTGRAY) }
        root.addView(playerInput); root.addView(dealerInput)
        root.addView(Button(this).apply { text = "分析策略"; setOnClickListener { analyzeHand() } })
        result = title("等待输入牌面…", 18f).apply { setTextColor(Color.rgb(45, 212, 191)); gravity = Gravity.CENTER; minimumHeight = 120 }
        root.addView(result)
        root.addView(Button(this).apply { text = "授权屏幕采集"; setOnClickListener { requestCapture() } })
        root.addView(Button(this).apply { text = "从屏幕识别牌面"; setOnClickListener { Toast.makeText(this@MainActivity, "请点击“授权屏幕采集”，识别结果会显示在悬浮窗", Toast.LENGTH_LONG).show() } })
        root.addView(Button(this).apply { text = "开启悬浮窗建议"; setOnClickListener { openOverlaySettings() } })
        root.addView(title("说明：OCR 通过 Stake 用户名定位座位，读取庄家明牌和您的点数，并尝试识别您的牌面。识别成功时按 8 副牌、庄家软 17 停牌、可加倍/分牌的基本策略给建议；识别失败时按点数（硬牌）估算。", 12f))
        setContentView(root)
        val filter = IntentFilter(ScreenCaptureService.ACTION_OCR_RESULT)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(ocrReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(ocrReceiver, filter)
    }

    override fun onPause() {
        super.onPause()
        if (::usernameInput.isInitialized) Prefs.setStakeUsername(this, usernameInput.text.toString())
    }

    override fun onDestroy() {
        unregisterReceiver(ocrReceiver)
        super.onDestroy()
    }

    private fun analyzeHand() {
        try {
            val cards = parseCardList(playerInput.text.toString())
            val dealer = parseCardList(dealerInput.text.toString()).firstOrNull()
            if (cards.isEmpty() || dealer == null) throw IllegalArgumentException("missing cards")
            val advice = BlackjackEngine.advise(cards, dealer)
            result.text = "建议：${actionLabel(advice.action)}\n${advice.reason}"
        } catch (_: Exception) {
            result.text = "请输入格式：玩家 10,6；庄家 10（A/J/Q/K 可写字母或 1/10）"
        }
    }

    private fun parseCardList(text: String): List<Int> =
        text.split(',', ' ', '，', '+', '、', '/')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { parseCard(it) }

    private fun parseCard(token: String): Int = when (token.uppercase()) {
        "A", "ACE" -> 1
        "J", "JACK", "Q", "QUEEN", "K", "KING", "10" -> 10
        else -> token.toInt()
    }

    private fun actionLabel(action: String): String = when (action) {
        "HIT" -> "要牌 HIT"
        "STAND" -> "停牌 STAND"
        "DOUBLE" -> "加倍 DOUBLE"
        "SPLIT" -> "分牌 SPLIT"
        else -> action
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
