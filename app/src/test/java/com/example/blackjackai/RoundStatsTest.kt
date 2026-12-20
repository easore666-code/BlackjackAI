package com.example.blackjackai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RoundStatsTest {
    private fun record(
        id: Long,
        outcome: String?,
        advice: String = "STAND",
        time: Long = id * 1000
    ) = RoundRecord(
        id = id,
        time = time,
        cards = "Q+6",
        total = 16,
        dealerUp = 6,
        advice = advice,
        outcome = outcome
    )

    @Test
    fun summarizesWinsLossesPushesAndPending() {
        val records = listOf(
            record(1, "WIN"),
            record(2, "LOSS"),
            record(3, "PUSH"),
            record(4, "WIN"),
            record(5, "WIN"),
            record(6, null)
        )
        val stats = RoundStatsCalculator.summarize(records)
        assertEquals(6, stats.total)
        assertEquals(3, stats.wins)
        assertEquals(1, stats.losses)
        assertEquals(1, stats.pushes)
        assertEquals(1, stats.pending)
        assertEquals(5, stats.settled)
        assertEquals(75, stats.winRate) // 3 wins / 4 decided
    }

    @Test
    fun winRateIsNullWithoutDecidedHands() {
        assertNull(RoundStatsCalculator.summarize(emptyList()).winRate)
        assertNull(RoundStatsCalculator.summarize(listOf(record(1, "PUSH"), record(2, null))).winRate)
    }

    @Test
    fun groupsByAdvice() {
        val records = listOf(
            record(1, "WIN", "STAND"),
            record(2, "LOSS", "STAND"),
            record(3, "WIN", "HIT"),
            record(4, "LOSS", "HIT"),
            record(5, "PUSH", "HIT"),
            record(6, null, "STAND")
        )
        val byAdvice = RoundStatsCalculator.byAdvice(records)
        assertEquals(3, byAdvice["STAND"]?.total)
        assertEquals(1, byAdvice["STAND"]?.wins)
        assertEquals(1, byAdvice["STAND"]?.losses)
        assertEquals(1, byAdvice["STAND"]?.pending)
        assertEquals(3, byAdvice["HIT"]?.total)
        assertEquals(50, byAdvice["HIT"]?.winRate) // 1 win / 2 decided, push excluded
    }

    @Test
    fun streakSkipsPushesAndPending() {
        val records = listOf(
            record(1, "LOSS", time = 1000),
            record(2, "WIN", time = 2000),
            record(3, "WIN", time = 3000),
            record(4, "PUSH", time = 4000),
            record(5, "WIN", time = 5000),
            record(6, null, time = 6000)
        )
        assertEquals("当前 3 连胜", RoundStatsCalculator.currentStreak(records))
        assertEquals(
            "当前 2 连败",
            RoundStatsCalculator.currentStreak(
                listOf(record(1, "WIN", time = 1000), record(2, "LOSS", time = 2000), record(3, "LOSS", time = 3000))
            )
        )
        assertNull(RoundStatsCalculator.currentStreak(emptyList()))
        assertNull(RoundStatsCalculator.currentStreak(listOf(record(1, "PUSH"), record(2, null))))
    }

    @Test
    fun labelsAreConsistent() {
        assertEquals("停牌 STAND", Labels.advice("STAND"))
        assertEquals("A", Labels.dealer(1))
        assertEquals("A", Labels.dealer(11))
        assertEquals("？", Labels.dealer(0))
        assertEquals("赢", Labels.outcome("WIN"))
        assertEquals("输", Labels.outcome("LOSS"))
        assertEquals("和", Labels.outcome("PUSH"))
        assertEquals("待结算", Labels.outcome(null))
        assertEquals("我 Q+6 = 16 ｜ 庄家 6 ｜ 建议 停牌 STAND", Labels.handSummary(record(1, null)))
    }
}
