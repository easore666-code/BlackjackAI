package com.example.blackjackai

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Settlement history and win/loss statistics. */
class StatsActivity : Activity() {
    private lateinit var content: LinearLayout
    private val timeFormat = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scroll = ScrollView(this).apply { setBackgroundColor(Color.rgb(15, 23, 42)) }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 40, 40, 40)
        }
        scroll.addView(content)
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        AppUiState.foreground = true
        refresh()
    }

    override fun onPause() {
        super.onPause()
        AppUiState.foreground = false
    }

    private fun refresh() {
        content.removeAllViews()
        val records = RoundStore.load(this)
        val stats = RoundStatsCalculator.summarize(records)

        content.addView(title("战绩统计", 26f))
        content.addView(body("已结算 ${stats.settled} 局（共记录 ${stats.total} 局）"))
        content.addView(body("赢 ${stats.wins} ｜ 输 ${stats.losses} ｜ 和 ${stats.pushes} ｜ 待结算 ${stats.pending}"))
        content.addView(body("胜率（不含和局）：${stats.winRate?.let { "$it%" } ?: "—"}"))
        RoundStatsCalculator.currentStreak(records)?.let { content.addView(body(it)) }
        content.addView(space(12))

        if (records.isNotEmpty()) {
            content.addView(section("按建议统计"))
            val byAdvice = RoundStatsCalculator.byAdvice(records).toList().sortedByDescending { it.second.total }
            for ((action, s) in byAdvice) {
                val rate = s.winRate?.let { "$it%" } ?: "—"
                content.addView(
                    body("${Labels.advice(action)}：${s.wins} 胜 ${s.losses} 负 ${s.pushes} 和，胜率 $rate")
                )
            }
            content.addView(space(12))
        }

        content.addView(section("最近记录"))
        if (records.isEmpty()) {
            content.addView(
                body("还没有记录。授权屏幕采集后，每完成一局会出现在这里；结算后自动统计胜负。")
            )
        } else {
            for (record in records.sortedByDescending { it.time }.take(100)) {
                content.addView(recordView(record))
            }
        }
        content.addView(space(16))

        content.addView(Button(this).apply {
            text = "清空战绩"
            setOnClickListener { confirmClear() }
        })
        content.addView(Button(this).apply {
            text = "返回"
            setOnClickListener { finish() }
        })
    }

    private fun confirmClear() {
        AlertDialog.Builder(this)
            .setTitle("清空战绩")
            .setMessage("会删除全部已记录的对局和统计，确定吗？")
            .setPositiveButton("清空") { _, _ ->
                RoundStore.clear(this)
                Toast.makeText(this, "已清空", Toast.LENGTH_SHORT).show()
                refresh()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun recordView(record: RoundRecord): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 18, 24, 18)
            setBackgroundColor(Color.rgb(30, 41, 59))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 16 }
        }
        row.addView(TextView(this).apply {
            text = "${timeFormat.format(Date(record.time))}  ${Labels.handSummary(record)}"
            setTextColor(Color.WHITE)
            textSize = 13f
        })
        if (record.outcome == null) {
            row.addView(TextView(this).apply {
                text = "待结算：点一下记入战绩"
                setTextColor(Color.rgb(148, 163, 184))
                textSize = 12f
            })
            val buttons = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 10, 0, 0)
            }
            for ((label, outcome) in listOf("赢" to "WIN", "输" to "LOSS", "和" to "PUSH")) {
                buttons.addView(Button(this).apply {
                    text = label
                    textSize = 13f
                    setOnClickListener {
                        RoundStore.settle(this@StatsActivity, record.id, outcome)
                        Toast.makeText(this@StatsActivity, "已记录：$label", Toast.LENGTH_SHORT).show()
                        refresh()
                    }
                })
            }
            row.addView(buttons)
        } else {
            row.addView(TextView(this).apply {
                text = "本局结果：${Labels.outcome(record.outcome)}"
                setTextColor(
                    when (record.outcome) {
                        "WIN" -> Color.rgb(74, 222, 128)
                        "LOSS" -> Color.rgb(248, 113, 113)
                        else -> Color.rgb(148, 163, 184)
                    }
                )
                textSize = 13f
            })
        }
        return row
    }

    private fun title(text: String, size: Float): TextView = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(Color.WHITE)
        setPadding(0, 8, 0, 8)
    }

    private fun section(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 16f
        setTextColor(Color.rgb(45, 212, 191))
        setPadding(0, 12, 0, 6)
    }

    private fun body(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 14f
        setTextColor(Color.rgb(226, 232, 240))
        setPadding(0, 4, 0, 4)
    }

    private fun space(height: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(1, height)
    }
}
