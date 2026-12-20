package com.example.blackjackai

import kotlin.math.roundToInt

/** One recorded blackjack round. [outcome] is null while the round is waiting for settlement. */
data class RoundRecord(
    val id: Long,
    val time: Long,
    val cards: String,
    val total: Int,
    val dealerUp: Int,
    val advice: String,
    val outcome: String?,
    val busted: Boolean = false
)

data class RoundStats(
    val total: Int,
    val wins: Int,
    val losses: Int,
    val pushes: Int,
    val pending: Int
) {
    val settled: Int get() = wins + losses + pushes

    /** Win rate over decided hands (pushes excluded), or null when there is no decided hand. */
    val winRate: Int? get() = if (wins + losses > 0) (wins * 100.0 / (wins + losses)).roundToInt() else null
}

/** Pure statistics helpers (no Android dependencies, covered by JVM unit tests). */
object RoundStatsCalculator {
    fun summarize(records: List<RoundRecord>): RoundStats {
        var wins = 0
        var losses = 0
        var pushes = 0
        var pending = 0
        for (record in records) {
            when (record.outcome) {
                "WIN" -> wins++
                "LOSS" -> losses++
                "PUSH" -> pushes++
                else -> pending++
            }
        }
        return RoundStats(records.size, wins, losses, pushes, pending)
    }

    /** Stats keyed by the advice action ("STAND", "HIT", ...). */
    fun byAdvice(records: List<RoundRecord>): Map<String, RoundStats> =
        records.groupBy { if (it.advice.isBlank()) "UNKNOWN" else it.advice }
            .mapValues { (_, list) -> summarize(list) }

    /** "当前 3 连胜" / "当前 2 连败"; pushes and pending hands do not break the streak. */
    fun currentStreak(records: List<RoundRecord>): String? {
        var kind: String? = null
        var count = 0
        for (record in records.sortedByDescending { it.time }) {
            val outcome = record.outcome ?: continue
            if (outcome == "PUSH") continue
            if (kind == null) {
                kind = outcome
                count = 1
            } else if (outcome == kind) {
                count++
            } else {
                break
            }
        }
        return when (kind) {
            "WIN" -> "当前 $count 连胜"
            "LOSS" -> "当前 $count 连败"
            else -> null
        }
    }
}
