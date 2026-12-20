package com.example.blackjackai

/** Basic-strategy helper for a common multi-deck blackjack table. */
object BlackjackEngine {
    data class Advice(val action: String, val reason: String, val probability: Int)

    fun handValue(cards: List<Int>): Pair<Int, Boolean> {
        var total = cards.sum()
        var aces = cards.count { it == 1 }
        while (total + 10 <= 21 && aces > 0) {
            total += 10
            aces--
        }
        return total to (cards.contains(1) && total <= 21)
    }

    fun advise(player: List<Int>, dealerUp: Int): Advice {
        if (player.isEmpty() || dealerUp !in 1..10) return Advice("输入牌面", "请输入玩家牌和庄家明牌", 0)
        val (total, soft) = handValue(player)
        if (total > 21) return Advice("爆牌", "玩家点数为 $total", 0)
        if (player.size == 2 && total == 21) return Advice("BLACKJACK", "两张牌 21 点", 100)
        val action = when {
            soft && total <= 17 -> if (dealerUp in 3..6 && total >= 15) "DOUBLE" else "HIT"
            total <= 8 -> "HIT"
            total == 9 -> if (dealerUp in 3..6) "DOUBLE" else "HIT"
            total == 10 -> if (dealerUp <= 9) "DOUBLE" else "HIT"
            total == 11 -> "DOUBLE"
            total == 12 -> if (dealerUp in 4..6) "STAND" else "HIT"
            total in 13..16 -> if (dealerUp in 2..6) "STAND" else "HIT"
            else -> "STAND"
        }
        val confidence = when (action) { "STAND" -> 78; "DOUBLE" -> 72; else -> 68 }
        return Advice(action, "玩家 ${if (soft) "软" else "硬"} $total，对庄家 $dealerUp", confidence)
    }
}
