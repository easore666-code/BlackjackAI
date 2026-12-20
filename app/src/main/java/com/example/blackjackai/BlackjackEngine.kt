package com.example.blackjackai

/**
 * Basic strategy for an 8-deck, dealer-stands-on-soft-17, double-after-split table
 * (blackjack pays 3:2, double on any two cards, splits allowed, no surrender).
 *
 * This follows the standard 8D S17 DAS chart. Pairs are returned as SPLIT; play after a
 * split is not modelled. The `probability` field is only a legacy UI label, not a real
 * probability, and is no longer shown to the user.
 */
object BlackjackEngine {
    data class Advice(val action: String, val reason: String, val probability: Int)

    fun handValue(cards: List<Int>): Pair<Int, Boolean> {
        var total = cards.sum()
        var aces = cards.count { it == 1 }
        var soft = false
        while (aces > 0 && total + 10 <= 21) {
            total += 10
            aces--
            soft = true
        }
        return total to soft
    }

    fun advise(player: List<Int>, dealerUp: Int): Advice {
        val up = if (dealerUp == 1) 11 else dealerUp
        if (player.isEmpty() || up !in 2..11) return Advice("输入牌面", "请输入玩家牌和庄家明牌", 0)
        if (player.any { it !in 1..10 }) {
            return Advice("输入牌面", "牌值只能是 1-10（A=1，J/Q/K=10）", 0)
        }
        val (total, soft) = handValue(player)
        if (total > 21) return Advice("爆牌", "玩家点数为 $total", 0)

        val twoCards = player.size == 2
        if (twoCards && total == 21) return Advice("BLACKJACK", "两张牌 21 点", 100)

        if (twoCards && player[0] == player[1]) {
            val pair = pairAction(player[0], up)
            if (pair != null) {
                return Advice(pair, "对子 ${rankLabel(player[0])}，对庄家 ${upLabel(up)}", confidence(pair))
            }
        }

        val action = if (soft) softAction(total, up, twoCards) else hardAction(total, up, twoCards)
        return Advice(action, "玩家 ${if (soft) "软" else "硬"} $total，对庄家 ${upLabel(up)}", confidence(action))
    }

    /**
     * Advice when only the hand total is known (cards were not recognized). The total is
     * treated as a hard total and doubling is never suggested because the card count is
     * unknown. This keeps the total-only fallback useful instead of returning "输入牌面".
     */
    fun adviseTotal(total: Int, dealerUp: Int): Advice {
        val up = if (dealerUp == 1) 11 else dealerUp
        if (up !in 2..11) return Advice("输入牌面", "请输入庄家明牌", 0)
        if (total > 21) return Advice("爆牌", "玩家点数为 $total", 0)
        if (total < 4) return Advice("输入牌面", "玩家点数无效", 0)
        val action = hardAction(total, up, twoCards = false)
        return Advice(action, "按点数 $total（硬牌），对庄家 ${upLabel(up)}", confidence(action))
    }

    /** Basic strategy never takes insurance (useful note when the dealer shows an ace). */
    fun insuranceNote(dealerUp: Int): String? =
        if (dealerUp == 1 || dealerUp == 11) "保险：不买（基本策略）" else null

    private fun pairAction(rank: Int, up: Int): String? = when (rank) {
        1 -> "SPLIT" // A,A
        2, 3 -> if (up in 2..7) "SPLIT" else "HIT"
        4 -> if (up in 5..6) "SPLIT" else "HIT"
        5 -> null // treat 5,5 as hard 10 (double if allowed, otherwise hit)
        6 -> if (up in 2..6) "SPLIT" else "HIT"
        7 -> if (up in 2..7) "SPLIT" else "HIT"
        8 -> "SPLIT"
        9 -> if (up in 2..6 || up == 8 || up == 9) "SPLIT" else "STAND"
        10 -> "STAND"
        else -> null
    }

    private fun hardAction(total: Int, up: Int, twoCards: Boolean): String {
        val action = when {
            total <= 8 -> "HIT"
            total == 9 -> if (up in 3..6) "DOUBLE" else "HIT"
            total == 10 -> if (up in 2..9) "DOUBLE" else "HIT"
            total == 11 -> if (up in 2..10) "DOUBLE" else "HIT"
            total == 12 -> if (up in 4..6) "STAND" else "HIT"
            total in 13..16 -> if (up in 2..6) "STAND" else "HIT"
            else -> "STAND"
        }
        return if (action == "DOUBLE" && !twoCards) "HIT" else action
    }

    private fun softAction(total: Int, up: Int, twoCards: Boolean): String {
        return when (total) {
            13, 14 -> when {
                up in 5..6 -> if (twoCards) "DOUBLE" else "HIT"
                else -> "HIT"
            }
            15, 16 -> when {
                up in 4..6 -> if (twoCards) "DOUBLE" else "HIT"
                else -> "HIT"
            }
            17 -> when {
                up in 3..6 -> if (twoCards) "DOUBLE" else "HIT"
                else -> "HIT"
            }
            18 -> when {
                up == 2 || up == 7 || up == 8 -> "STAND"
                up in 3..6 -> if (twoCards) "DOUBLE" else "STAND"
                else -> "HIT"
            }
            else -> "STAND" // soft 19, 20, 21
        }
    }

    private fun rankLabel(value: Int): String = if (value == 1) "A" else value.toString()

    private fun upLabel(up: Int): String = if (up == 11) "A" else up.toString()

    private fun confidence(action: String): Int = when (action) {
        "BLACKJACK" -> 100
        "STAND" -> 78
        "DOUBLE" -> 72
        "SPLIT" -> 70
        "爆牌" -> 0
        else -> 68
    }
}
