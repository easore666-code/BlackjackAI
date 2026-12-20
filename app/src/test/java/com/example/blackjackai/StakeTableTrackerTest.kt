package com.example.blackjackai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StakeTableTrackerTest {
    private fun l(text: String, left: Int, top: Int, right: Int, bottom: Int) =
        OcrLine(text, left, top, right, bottom)

    /** A frame shaped like the live "独占二十一点 17" table (coordinates measured from the recording). */
    private fun tableFrame(includePill: Boolean = true, includeDealer: Boolean = true): List<OcrLine> {
        val lines = mutableListOf(
            l("BLACKJACK AI", 676, 204, 931, 233),
            l("庄家 6 ｜ 我 16", 677, 254, 928, 292),
            l("建议：停牌 STAND", 676, 311, 932, 346),
            l("注：未识别牌面，按硬牌计算", 564, 367, 1043, 403),
            l("Sahil", 84, 1222, 140, 1241),
            l("azerty97", 183, 1273, 288, 1296),
            l("Matiaslie2001", 457, 1325, 621, 1344),
            l("jul", 680, 1305, 710, 1324),
            l("kaps", 814, 1273, 870, 1296),
            l("Sasora..", 916, 1223, 1011, 1241),
            l("5", 85, 1170, 133, 1198),
            l("5", 207, 1220, 260, 1252),
            l("12", 668, 1253, 721, 1285),
            l("17", 813, 1220, 866, 1252),
            l("13", 943, 1170, 996, 1202),
            // A bet chip higher above the seats; must never be mistaken for a hand total.
            l("16", 620, 1080, 672, 1118),
            l("下一局游戏即将开始", 312, 1545, 770, 1592)
        )
        if (includePill) lines.add(l("16", 511, 1273, 564, 1305))
        if (includeDealer) lines.add(l("6", 327, 900, 393, 933))
        return lines
    }

    @Test
    fun findsSeatByUsernameAndReadsTotalAndDealer() {
        val tracker = StakeTableTracker()
        val result = tracker.parse(tableFrame(), "Matiaslie2001", 1080, 2340, 1000L)
        assertTrue(result.seatFound)
        assertEquals("Matiaslie2001", result.seatName)
        assertEquals(16, result.playerTotal)
        assertEquals(6, result.dealerUp)
        assertEquals(3, result.seatIndex)
        assertFalse(result.busted)
        val hand = result.hand ?: throw AssertionError("hand region missing")
        assertTrue(hand.left <= 512 && hand.right >= 573)
        assertTrue(hand.top <= 1050 && hand.bottom >= 1112)
    }

    @Test
    fun readsAnotherSeatTotal() {
        val tracker = StakeTableTracker()
        val result = tracker.parse(tableFrame(), "jul", 1080, 2340, 1000L)
        assertTrue(result.seatFound)
        assertEquals("jul", result.seatName)
        assertEquals(12, result.playerTotal)
        assertEquals(6, result.dealerUp)
        assertEquals(4, result.seatIndex)
    }

    @Test
    fun betChipIsNotUsedWhenTheRealTotalPillIsMissing() {
        val lines = listOf(
            l("jul", 680, 1305, 710, 1324),
            l("16", 620, 1080, 672, 1118),     // bet chip directly above the seat
            l("6", 327, 900, 393, 933),        // dealer up card
            l("下一局游戏即将开始", 312, 1545, 770, 1592)
        )
        val result = StakeTableTracker().parse(lines, "jul", 1080, 2340, 1000L)
        assertTrue(result.seatFound)
        assertEquals("jul", result.seatName)
        assertNull(result.playerTotal)
        assertNull(result.dealerUp)
    }

    @Test
    fun findsShortNamesDespiteOcrSlipsAndDetectsBustBadge() {
        val base = listOf(
            l("Dilu", 675, 1305, 718, 1324),
            l("Marcai", 803, 1272, 881, 1291),
            l("kin baba", 921, 1222, 1021, 1241),
            l("Sahil", 84, 1222, 140, 1241),
            l("Sasora..", 916, 1223, 1011, 1241),
            l("*", 668, 1252, 723, 1278),   // bust star above Dilu
            l("6", 327, 900, 393, 933),
            l("下一局游戏即将开始", 312, 1545, 770, 1592)
        )
        for (username in listOf("Dilu", "Dllu", "DiIu", "D1lu")) {
            val result = StakeTableTracker().parse(base, username, 1080, 2340, 1000L)
            assertTrue("username $username", result.seatFound)
            assertEquals("Dilu", result.seatName)
            assertNull(result.playerTotal)
            assertTrue(result.busted)
            assertEquals(4, result.seatIndex)
        }
    }

    @Test
    fun reportsRecognizedNamesWhenSeatIsMissing() {
        val result = StakeTableTracker().parse(tableFrame(), "easore", 1080, 2340, 1000L)
        assertFalse(result.seatFound)
        assertTrue(result.detectedNames.contains("Matiaslie2001"))
        assertTrue(result.detectedNames.contains("jul"))
        assertTrue(result.detectedNames.contains("Dilu").not())
    }

    @Test
    fun overlayTextIsNeverParsedAsTheTable() {
        val lines = listOf(
            l("BLACKJACK AI", 676, 204, 931, 233),
            l("未找到您的座位：Dilu", 676, 254, 928, 292),
            l("识别到：Sahil / jul", 676, 311, 932, 346),
            l("上一局：我 Q+6 = 16 ｜ 庄家 6 ｜ 建议 停牌 STAND", 676, 367, 1032, 403),
            l("下一局游戏即将开始", 312, 1545, 770, 1592)
        )
        val result = StakeTableTracker().parse(lines, "Dilu", 1080, 2340, 1000L)
        assertFalse(result.seatFound)
        assertTrue(result.detectedNames.isEmpty())
    }

    @Test
    fun seatLockSurvivesAFrameWithoutTheUsername() {
        val tracker = StakeTableTracker()
        val first = tracker.parse(tableFrame(), "Matiaslie2001", 1080, 2340, 1000L)
        assertTrue(first.seatFound)
        val second = tracker.parse(tableFrame(includePill = true, includeDealer = true).filter {
            it.text != "Matiaslie2001" && it.text != "Sahil" && it.text != "azerty97" &&
                it.text != "jul" && it.text != "kaps" && it.text != "Sasora.."
        }, "Matiaslie2001", 1080, 2340, 2000L)
        assertTrue(second.seatFound)
        assertEquals(16, second.playerTotal)
        assertEquals(6, second.dealerUp)
        assertNull(second.seatName)
    }

    @Test
    fun seatLockIsDroppedWhenAnotherPlayerSitsAtTheLockedSeat() {
        val tracker = StakeTableTracker()
        assertTrue(tracker.parse(tableFrame(), "Matiaslie2001", 1080, 2340, 1000L).seatFound)
        val switched = tableFrame(includePill = false).filter {
            it.text != "Matiaslie2001" && it.text != "jul" && it.text != "Sahil" &&
                it.text != "azerty97" && it.text != "kaps" && it.text != "Sasora.."
        } + l("kaps", 500, 1305, 580, 1324)
        val result = tracker.parse(switched, "Matiaslie2001", 1080, 2340, 2000L)
        assertFalse(result.seatFound)
    }

    @Test
    fun videoFrameEndToEndGivesTheRightAdvice() {
        // Mirrors the recording: seat Matiaslie2001 shows 16, dealer shows 6, and the
        // cards are Q-hearts + 6-hearts (an upside-down 6 corner may be read as 9).
        val tracker = StakeTableTracker()
        val parsed = tracker.parse(tableFrame(), "Matiaslie2001", 1080, 2340, 1000L)
        val handLines = listOf(
            l("BLACKJACK PAYS 3 TO 2", 230, 993, 850, 1028),
            l("Dealer must stand on 17 and must draw to 16", 150, 1030, 930, 1055),
            l("Q♥", 540, 1050, 573, 1080),
            l("6♥", 512, 1088, 535, 1112),
            l("9", 500, 1085, 525, 1110) // upside-down 6 corner
        )
        val ranks = HandCardParser.extractRanks(handLines)
        val hand = HandCardParser.findHand(ranks, parsed.playerTotal!!)
        assertEquals(setOf("Q", "6"), hand?.toSet())
        assertEquals("STAND", BlackjackEngine.advise(HandCardParser.toValues(hand!!), parsed.dealerUp!!).action)
    }

    @Test
    fun waitingTextIsRecognized() {
        val tracker = StakeTableTracker()
        assertTrue(tracker.isWaitingForNextRound(tableFrame(), 1080, 2340))
        assertFalse(tracker.isWaitingForNextRound(listOf(l("Stake", 34, 276, 191, 355)), 1080, 2340))
    }
}
