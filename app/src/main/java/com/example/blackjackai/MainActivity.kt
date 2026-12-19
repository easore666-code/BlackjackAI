package com.example.blackjackai

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    private fun label(text: String, size: Float, color: Int, bold: Boolean = false): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(color)
            gravity = Gravity.CENTER
            if (bold) setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(12, 12, 12, 12)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val bg = Color.rgb(15, 23, 42)
        val panel = Color.rgb(30, 41, 59)
        val white = Color.WHITE
        val mint = Color.rgb(45, 212, 191)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(20, 28, 20, 28)
            setBackgroundColor(bg)
        }

        root.addView(label("BLACKJACK AI", 28f, white, true))
        root.addView(label("Android prototype · v0.1.0", 14f, mint))

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(12, 18, 12, 18)
            setBackgroundColor(panel)
        }

        card.addView(label("开发环境已就绪", 22f, white, true))
        card.addView(label("这是第一个可安装的基础版本。", 16f, white))
        card.addView(label("下一步：加入手动输入牌面与概率计算。", 14f, mint))
        root.addView(card)

        root.addView(label("注意：当前为界面原型，尚未连接实时屏幕识别。", 12f, Color.LTGRAY))

        setContentView(root)
    }
}
