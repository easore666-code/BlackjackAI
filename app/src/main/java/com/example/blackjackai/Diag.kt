package com.example.blackjackai

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** In-memory snapshot of the latest recognition, shown by the "识别诊断" dialog. */
object Diag {
    @Volatile private var fullText = ""
    @Volatile private var regionLines = ""
    @Volatile private var cropTexts = ""
    @Volatile private var summary = ""
    @Volatile private var updatedAt = 0L

    fun update(full: String? = null, region: String? = null, summary: String? = null) {
        if (full != null) fullText = full.take(3000)
        if (region != null) regionLines = region.take(1500)
        if (summary != null) this.summary = summary.take(600)
        updatedAt = System.currentTimeMillis()
    }

    fun resetCrop() {
        cropTexts = ""
        updatedAt = System.currentTimeMillis()
    }

    fun appendCrop(text: String) {
        cropTexts = (if (cropTexts.isEmpty()) "" else "$cropTexts\n---\n") + text
        if (cropTexts.length > 2500) cropTexts = cropTexts.takeLast(2500)
        updatedAt = System.currentTimeMillis()
    }

    fun snapshot(): String {
        if (updatedAt == 0L) return ""
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(updatedAt))
        return buildString {
            appendLine("最近更新：$time")
            appendLine()
            appendLine("【解析结果】")
            appendLine(summary.ifEmpty { "（无）" })
            appendLine()
            appendLine("【手牌区域 OCR】")
            appendLine(regionLines.ifEmpty { "（无）" })
            appendLine()
            appendLine("【手牌裁剪 OCR（自动旋转）】")
            appendLine(cropTexts.ifEmpty { "（未进行裁剪识别）" })
            appendLine()
            appendLine("【全屏 OCR 原文】")
            appendLine(fullText.ifEmpty { "（无）" })
        }
    }
}
