package com.example.blackjackai

/** Shared human-readable labels so the overlay, the main screen and the stats screen agree. */
object Labels {
    fun advice(action: String): String = when (action) {
        "HIT" -> "要牌 HIT"
        "STAND" -> "停牌 STAND"
        "DOUBLE" -> "加倍 DOUBLE"
        "SPLIT" -> "分牌 SPLIT"
        "BLACKJACK" -> "BLACKJACK"
        "UNKNOWN" -> "未知"
        else -> action
    }

    fun dealer(value: Int): String = when {
        value == 1 || value == 11 -> "A"
        value <= 0 -> "？"
        else -> value.toString()
    }

    fun outcome(outcome: String?): String = when (outcome) {
        "WIN" -> "赢"
        "LOSS" -> "输"
        "PUSH" -> "和"
        else -> "待结算"
    }

    /** e.g. "我 Q+6 = 16 ｜ 庄家 6 ｜ 建议 停牌 STAND". */
    fun handSummary(record: RoundRecord): String {
        val hand = if (record.cards.isBlank()) "我 ${record.total}" else "我 ${record.cards} = ${record.total}"
        val bust = if (record.busted) "（爆牌）" else ""
        return "$hand$bust ｜ 庄家 ${dealer(record.dealerUp)} ｜ 建议 ${advice(record.advice)}"
    }
}
