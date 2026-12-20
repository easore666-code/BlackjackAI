package com.example.blackjackai

import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var playerInput: EditText
    private lateinit var dealerInput: EditText
    private lateinit var usernameInput: EditText
    private lateinit var result: TextView
    private lateinit var statsSummary: TextView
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
            result.text = overlayText.lineSequence().drop(1).joinToString("\n")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 24, 32, 24)
            setBackgroundColor(Color.rgb(15, 23, 42))
        }
        fun title(text: String, size: Float = 16f) = TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(Color.WHITE)
            setPadding(0, 8, 0, 8)
        }

        root.addView(title("BLACKJACK AI", 28f))
        root.addView(title("实时分析仪表盘 · 可先手动验证策略", 14f))
        root.addView(title("Stake 用户名（用于在任意座位自动定位您）", 12f))
        usernameInput = EditText(this).apply {
            hint = "Stake 用户名"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
            setSingleLine()
            setText(Prefs.stakeUsername(this@MainActivity))
        }
        root.addView(usernameInput)
        playerInput = EditText(this).apply {
            hint = "玩家牌，例如：10,6（A 写 A 或 1）"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
        }
        dealerInput = EditText(this).apply {
            hint = "庄家明牌，例如：10 或 A"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
        }
        root.addView(playerInput)
        root.addView(dealerInput)
        root.addView(Button(this).apply {
            text = "分析策略"
            setOnClickListener { analyzeHand() }
        })
        result = title("等待输入牌面…", 18f).apply {
            setTextColor(Color.rgb(45, 212, 191))
            gravity = Gravity.CENTER
            minimumHeight = 120
        }
        root.addView(result)
        root.addView(Button(this).apply {
            text = "授权屏幕采集"
            setOnClickListener { requestCapture() }
        })
        root.addView(Button(this).apply {
            text = "战绩统计"
            setOnClickListener { startActivity(Intent(this@MainActivity, StatsActivity::class.java)) }
        })
        root.addView(Button(this).apply {
            text = "识别诊断"
            setOnClickListener { showDiagnostics() }
        })
        root.addView(Button(this).apply {
            text = "开启悬浮窗建议"
            setOnClickListener { openOverlaySettings() }
        })
        statsSummary = TextView(this).apply {
            setTextColor(Color.rgb(148, 163, 184))
            textSize = 13f
            setPadding(0, 12, 0, 4)
        }
        root.addView(statsSummary)
        root.addView(title("说明：识别以 8 副牌、庄家软 17 停牌、可加倍/分牌的基本策略为准。", 12f))
        root.addView(title("每局结束后悬浮窗会出现“赢 / 输 / 和”按钮，点一下即可计入战绩；也可以在“战绩统计”里补结算。", 12f))
        root.addView(title("请勿同时使用系统录屏：Android 同一时间只允许一个屏幕采集，开始录屏会停掉本 App 的采集（悬浮窗会提示“屏幕采集已停止”）。", 12f))

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.rgb(15, 23, 42))
            addView(root)
        }
        setContentView(scroll)

        val filter = IntentFilter(ScreenCaptureService.ACTION_OCR_RESULT)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(ocrReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(ocrReceiver, filter)
    }

    override fun onResume() {
        super.onResume()
        AppUiState.foreground = true
        refreshStatsSummary()
    }

    override fun onPause() {
        super.onPause()
        AppUiState.foreground = false
        if (::usernameInput.isInitialized) Prefs.setStakeUsername(this, usernameInput.text.toString())
    }

    override fun onDestroy() {
        unregisterReceiver(ocrReceiver)
        super.onDestroy()
    }

    private fun refreshStatsSummary() {
        if (!::statsSummary.isInitialized) return
        val stats = RoundStatsCalculator.summarize(RoundStore.load(this))
        statsSummary.text = if (stats.total == 0) {
            "累计战绩：还没有记录"
        } else {
            val rate = stats.winRate?.let { "$it%" } ?: "—"
            "累计战绩：${stats.wins} 胜 ${stats.losses} 负 ${stats.pushes} 和 ｜ 胜率 $rate ｜ 待结算 ${stats.pending}"
        }
    }

    private fun showDiagnostics() {
        val snapshot = Diag.snapshot()
        if (snapshot.isBlank()) {
            AlertDialog.Builder(this)
                .setTitle("识别诊断")
                .setMessage("还没有识别数据。请先点击“授权屏幕采集”，回到牌桌等待 1–2 秒，再回到这里查看。")
                .setPositiveButton("知道了", null)
                .show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("识别诊断（最近一次）")
            .setMessage(snapshot)
            .setPositiveButton("复制") { _, _ ->
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("blackjack-ocr-diagnostic", snapshot))
                Toast.makeText(this, "已复制识别诊断信息", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("关闭", null)
            .show()
    }

    private fun analyzeHand() {
        try {
            val cards = parseCardList(playerInput.text.toString())
            val dealer = parseCardList(dealerInput.text.toString()).firstOrNull()
            if (cards.isEmpty() || dealer == null) throw IllegalArgumentException("missing cards")
            // A single number above 10 is a hand total (the OCR mirror fills the field that
            // way when the cards themselves could not be read), so use total-only advice.
            val advice = if (cards.size == 1 && cards[0] > 10) {
                BlackjackEngine.adviseTotal(cards[0], dealer)
            } else {
                BlackjackEngine.advise(cards, dealer)
            }
            result.text = "建议：${Labels.advice(advice.action)}\n${advice.reason}"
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

    private fun requestCapture() {
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(manager.createScreenCaptureIntent(), projectionRequest)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == projectionRequest && resultCode == RESULT_OK && data != null) {
            val service = Intent(this, ScreenCaptureService::class.java).apply {
                putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode)
                putExtra(ScreenCaptureService.EXTRA_DATA, data)
            }
            startForegroundService(service)
            Toast.makeText(this, "屏幕采集已启动", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openOverlaySettings() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        } else {
            startService(Intent(this, OverlayService::class.java))
            Toast.makeText(this, "悬浮窗已启动", Toast.LENGTH_SHORT).show()
        }
    }
}
