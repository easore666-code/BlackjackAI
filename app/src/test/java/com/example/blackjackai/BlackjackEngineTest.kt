package com.example.blackjackai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlackjackEngineTest {
    private fun action(cards: List<Int>, up: Int): String = BlackjackEngine.advise(cards, up).action

    @Test
    fun hardTotalsFollow8dS17DasChart() {
        assertEquals("HIT", action(listOf(2, 3), 2))            // 5
        assertEquals("HIT", action(listOf(4, 4), 6))            // 8
        assertEquals("DOUBLE", action(listOf(4, 5), 3))         // 9 vs 3
        assertEquals("HIT", action(listOf(4, 5), 2))            // 9 vs 2
        assertEquals("HIT", action(listOf(4, 5), 7))            // 9 vs 7
        assertEquals("DOUBLE", action(listOf(6, 4), 9))         // 10 vs 9
        assertEquals("HIT", action(listOf(6, 4), 10))           // 10 vs 10
        assertEquals("HIT", action(listOf(6, 4), 1))            // 10 vs A
        assertEquals("DOUBLE", action(listOf(6, 5), 10))        // 11 vs 10
        assertEquals("HIT", action(listOf(6, 5), 1))            // 11 vs A
        assertEquals("STAND", action(listOf(10, 2), 4))         // 12 vs 4
        assertEquals("HIT", action(listOf(10, 2), 3))           // 12 vs 3
        assertEquals("HIT", action(listOf(10, 2), 7))           // 12 vs 7
        assertEquals("STAND", action(listOf(10, 3), 2))         // 13 vs 2
        assertEquals("HIT", action(listOf(10, 3), 7))           // 13 vs 7
        assertEquals("STAND", action(listOf(10, 6), 6))         // 16 vs 6
        assertEquals("HIT", action(listOf(10, 6), 7))           // 16 vs 7
        assertEquals("STAND", action(listOf(10, 7), 1))         // 17 vs A
        assertEquals("STAND", action(listOf(10, 9), 6))         // 19
    }

    @Test
    fun doublingIsOnlyAllowedOnTwoCards() {
        assertEquals("HIT", action(listOf(5, 3, 3), 6))   // 3-card 11
        assertEquals("HIT", action(listOf(2, 3, 5), 6))   // 3-card 10
        assertEquals("HIT", action(listOf(4, 5), 6))      // 2-card 9 can double
    }

    @Test
    fun softHandsFollowChart() {
        assertEquals("DOUBLE", action(listOf(1, 2), 5))   // soft 13 vs 5
        assertEquals("HIT", action(listOf(1, 2), 4))      // soft 13 vs 4
        assertEquals("HIT", action(listOf(1, 2), 2))      // soft 13 vs 2
        assertEquals("DOUBLE", action(listOf(1, 3), 5))   // soft 14 vs 5
        assertEquals("DOUBLE", action(listOf(1, 4), 4))   // soft 15 vs 4
        assertEquals("HIT", action(listOf(1, 4), 3))      // soft 15 vs 3
        assertEquals("DOUBLE", action(listOf(1, 5), 4))   // soft 16 vs 4
        assertEquals("DOUBLE", action(listOf(1, 6), 3))   // soft 17 vs 3
        assertEquals("HIT", action(listOf(1, 6), 2))      // soft 17 vs 2
        assertEquals("STAND", action(listOf(1, 7), 2))    // soft 18 vs 2
        assertEquals("DOUBLE", action(listOf(1, 7), 3))   // soft 18 vs 3
        assertEquals("STAND", action(listOf(1, 7), 7))    // soft 18 vs 7
        assertEquals("HIT", action(listOf(1, 7), 9))      // soft 18 vs 9
        assertEquals("HIT", action(listOf(1, 7), 1))      // soft 18 vs A
        assertEquals("STAND", action(listOf(1, 4, 3), 6)) // 3-card soft 18 cannot double
        assertEquals("STAND", action(listOf(1, 8), 6))    // soft 19
        assertEquals("STAND", action(listOf(1, 9), 6))    // soft 20
    }

    @Test
    fun pairStrategy() {
        assertEquals("SPLIT", action(listOf(1, 1), 6))    // A,A
        assertEquals("SPLIT", action(listOf(8, 8), 1))    // 8,8 vs A
        assertEquals("SPLIT", action(listOf(9, 9), 2))    // 9,9 vs 2
        assertEquals("STAND", action(listOf(9, 9), 7))    // 9,9 vs 7
        assertEquals("SPLIT", action(listOf(9, 9), 8))    // 9,9 vs 8
        assertEquals("STAND", action(listOf(9, 9), 10))
        assertEquals("STAND", action(listOf(9, 9), 1))
        assertEquals("SPLIT", action(listOf(7, 7), 7))    // 7,7 vs 7
        assertEquals("HIT", action(listOf(7, 7), 8))      // 7,7 vs 8
        assertEquals("SPLIT", action(listOf(6, 6), 6))    // 6,6 vs 6
        assertEquals("HIT", action(listOf(6, 6), 7))      // 6,6 vs 7
        assertEquals("SPLIT", action(listOf(4, 4), 5))    // 4,4 vs 5
        assertEquals("HIT", action(listOf(4, 4), 4))      // 4,4 vs 4
        assertEquals("SPLIT", action(listOf(3, 3), 7))    // 3,3 vs 7
        assertEquals("HIT", action(listOf(3, 3), 8))      // 3,3 vs 8
        assertEquals("SPLIT", action(listOf(2, 2), 2))    // 2,2 vs 2
        assertEquals("HIT", action(listOf(2, 2), 8))      // 2,2 vs 8
        assertEquals("DOUBLE", action(listOf(5, 5), 6))   // 5,5 -> hard 10
        assertEquals("HIT", action(listOf(5, 5), 10))     // 5,5 -> hard 10 vs 10
        assertEquals("STAND", action(listOf(10, 10), 6))  // 10,10
    }

    @Test
    fun blackjackAndBust() {
        assertEquals("BLACKJACK", action(listOf(1, 10), 6))
        assertEquals("STAND", action(listOf(7, 7, 7), 6))      // 21 with three cards
        assertEquals("爆牌", action(listOf(10, 6, 9), 6))      // 25
        assertEquals("爆牌", BlackjackEngine.adviseTotal(22, 6).action)
    }

    @Test
    fun totalOnlyFallbackDoesNotReturnInputError() {
        assertEquals("STAND", BlackjackEngine.adviseTotal(16, 6).action)
        assertEquals("HIT", BlackjackEngine.adviseTotal(16, 10).action)
        assertEquals("HIT", BlackjackEngine.adviseTotal(11, 6).action)   // no double without card count
        assertEquals("HIT", BlackjackEngine.adviseTotal(9, 5).action)
        assertEquals("STAND", BlackjackEngine.adviseTotal(19, 7).action)
        assertEquals("输入牌面", BlackjackEngine.adviseTotal(0, 6).action)
        assertEquals("输入牌面", BlackjackEngine.adviseTotal(16, 0).action)
    }

    @Test
    fun softFlagOnlySetWhenAnAceCountsAsEleven() {
        assertEquals(17 to true, BlackjackEngine.handValue(listOf(1, 6)))
        assertEquals(17 to false, BlackjackEngine.handValue(listOf(1, 6, 10)))
        assertEquals(13 to false, BlackjackEngine.handValue(listOf(1, 2, 10)))
        assertEquals(12 to true, BlackjackEngine.handValue(listOf(1, 1)))
        assertEquals(21 to true, BlackjackEngine.handValue(listOf(1, 1, 9)))
        assertEquals(16 to false, BlackjackEngine.handValue(listOf(10, 6)))
        assertEquals(13 to true, BlackjackEngine.handValue(listOf(1, 1, 1)))
    }

    @Test
    fun insuranceNoteOnlyWithAce() {
        assertNotNull(BlackjackEngine.insuranceNote(1))
        assertNotNull(BlackjackEngine.insuranceNote(11))
        assertNull(BlackjackEngine.insuranceNote(10))
        assertNull(BlackjackEngine.insuranceNote(6))
    }

    @Test
    fun invalidPlayerCardIsRejected() {
        assertEquals("输入牌面", BlackjackEngine.advise(listOf(0), 6).action)
        assertEquals("输入牌面", BlackjackEngine.advise(listOf(11), 6).action)
        assertEquals("输入牌面", BlackjackEngine.advise(emptyList(), 6).action)
    }
}
