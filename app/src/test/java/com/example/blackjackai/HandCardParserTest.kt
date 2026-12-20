package com.example.blackjackai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HandCardParserTest {
    private fun line(text: String) = OcrLine(text, 0, 0, 100, 40)

    @Test
    fun extractsRanksFromCardCornersWithSuitsAndOcrNoise() {
        assertEquals(listOf("Q", "6"), HandCardParser.extractRanks(listOf(line("Q♥"), line("6♥"))))
        assertEquals(listOf("Q", "6"), HandCardParser.extractRanks(listOf(line("Qv"), line("6Y"))))
        assertEquals(listOf("10"), HandCardParser.extractRanks(listOf(line("10S"))))
        assertEquals(listOf("A"), HandCardParser.extractRanks(listOf(line("A♣"))))
        assertEquals(listOf("K", "6"), HandCardParser.extractRanks(listOf(line("K♦ 6♦"))))
        assertEquals(listOf("J", "9"), HandCardParser.extractRanks(listOf(line("J♦9♠"))))
        assertEquals(listOf("10"), HandCardParser.extractRanks(listOf(line("1O"))))
        assertEquals(listOf("10", "10"), HandCardParser.extractRanks(listOf(line("1010"))))
        assertEquals(listOf("Q", "6"), HandCardParser.extractRanks(listOf(line("Q."), line("6)"))))
    }

    @Test
    fun ignoresWordsButAllowsTableDigitNoise() {
        assertEquals(emptyList<String>(), HandCardParser.extractRanks(listOf(line("BLACKJACK"))))
        assertEquals(emptyList<String>(), HandCardParser.extractRanks(listOf(line("PAYS"))))
        assertEquals(emptyList<String>(), HandCardParser.extractRanks(listOf(line("d on 17 and"))))
        assertEquals(emptyList<String>(), HandCardParser.extractRanks(listOf(line("Dealer must stand on 17"))))
        assertEquals(emptyList<String>(), HandCardParser.extractRanks(listOf(line("21+3"))))
        assertEquals(emptyList<String>(), HandCardParser.extractRanks(listOf(line("BLACKJACK PAYS 3 TO 2"))))
        assertEquals(emptyList<String>(), HandCardParser.extractRanks(listOf(line("3 TO 2"))))
        assertEquals(emptyList<String>(), HandCardParser.extractRanks(listOf(line("INSURANCE PAYS 2 TO 1"))))
    }

    @Test
    fun reconstructsTwoCardHands() {
        assertEquals(setOf("Q", "6"), HandCardParser.findHand(listOf("Q", "6"), 16)?.toSet())
        assertEquals(setOf("A", "6"), HandCardParser.findHand(listOf("A", "6"), 17)?.toSet())
        assertEquals(setOf("Q", "9"), HandCardParser.findHand(listOf("Q", "9"), 19)?.toSet())
        assertEquals(setOf("10", "A"), HandCardParser.findHand(listOf("10", "A"), 21)?.toSet())
    }

    @Test
    fun handlesUpsideDownSixAsNine() {
        // A 6 card's upside-down corner reads as 9; both remain usable.
        assertEquals(setOf("Q", "6"), HandCardParser.findHand(listOf("Q", "6", "9"), 16)?.toSet())
        assertEquals(listOf("9", "9"), HandCardParser.findHand(listOf("9", "6"), 18))
        assertEquals(listOf("6", "6"), HandCardParser.findHand(listOf("6", "6"), 12))
        assertEquals(setOf("Q", "9"), HandCardParser.findHand(listOf("Q", "6", "9"), 19)?.toSet())
    }

    @Test
    fun handlesPairsAndRepeatedRanks() {
        assertEquals(listOf("8", "8"), HandCardParser.findHand(listOf("8"), 16))
        assertEquals(listOf("7", "7", "7"), HandCardParser.findHand(listOf("7"), 21))
        assertEquals(listOf("A", "A", "A"), HandCardParser.findHand(listOf("A"), 13))
        assertEquals(setOf("5", "5", "10"), HandCardParser.findHand(listOf("5", "10"), 20)?.toSet())
        assertEquals(setOf("10", "10", "3"), HandCardParser.findHand(listOf("10", "3"), 23)?.toSet())
        assertEquals(setOf("6", "6", "A"), HandCardParser.findHand(listOf("6", "A"), 13)?.toSet())
    }

    @Test
    fun handlesThreeCardHands() {
        assertEquals(setOf("A", "6", "10"), HandCardParser.findHand(listOf("A", "6", "10"), 17)?.toSet())
        assertEquals(setOf("A", "2", "10"), HandCardParser.findHand(listOf("A", "2", "10"), 13)?.toSet())
        assertEquals(setOf("2", "3", "10"), HandCardParser.findHand(listOf("2", "3", "10"), 15)?.toSet())
        assertEquals(setOf("A", "6", "10"), HandCardParser.findHand(listOf("A", "6", "9", "10"), 17)?.toSet())
    }

    @Test
    fun ignoresStrayRanksFromNeighbouringCards() {
        assertEquals(setOf("Q", "6"), HandCardParser.findHand(listOf("Q", "6", "3", "2"), 16)?.toSet())
        assertEquals(setOf("Q", "6"), HandCardParser.findHand(listOf("Q", "6", "9", "A"), 16)?.toSet())
        assertEquals(setOf("10", "9"), HandCardParser.findHand(listOf("10", "9", "2"), 19)?.toSet())
    }

    @Test
    fun ambiguousOrMissingReadsReturnNull() {
        assertNull(HandCardParser.findHand(emptyList(), 16))
        assertNull(HandCardParser.findHand(listOf("Q", "6", "9", "10"), 16))
        assertNull(HandCardParser.findHand(listOf("Q"), 19))
        assertNull(HandCardParser.findHand(listOf("2", "3"), 19))
    }

    @Test
    fun valuesAndLabels() {
        assertEquals(listOf(1, 10, 6), HandCardParser.toValues(listOf("A", "Q", "6")))
        assertEquals("A+Q+6", HandCardParser.label(listOf("A", "Q", "6")))
    }
}
