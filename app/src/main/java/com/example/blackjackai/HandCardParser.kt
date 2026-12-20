package com.example.blackjackai

/**
 * Reconstructs the user's hand from the OCR result of a cropped hand region.
 *
 * Every card shows its rank twice (top-left and upside-down bottom-right), so the extractor
 * accepts lines made up of one or more rank tokens and the hand search works on the distinct
 * ranks seen. A hand is accepted only when exactly one card combination adds up to the total
 * shown in the seat pill; otherwise the caller falls back to total-only advice.
 */
object HandCardParser {
    private val rankTokens = listOf("10", "2", "3", "4", "5", "6", "7", "8", "9", "A", "J", "Q", "K")
    private const val SUIT_SYMBOLS = "♠♥♦♣♤♡◇♧"
    private val suitLetters = setOf('S', 'H', 'D', 'C')
    private val IGNORED = " \t\n\r" + SUIT_SYMBOLS

    fun extractRanks(lines: List<OcrLine>): List<String> {
        val result = mutableListOf<String>()
        for (line in lines) {
            val ranks = parseRankLine(line.text) ?: continue
            result += ranks
        }
        return result
    }

    /**
     * Accepts short card-corner lines such as "10", "10♦", "A♣", "K", "10 10" or "J♦9♠".
     * Anything containing non-rank characters (table lettering, usernames, ...) is rejected.
     */
    private fun parseRankLine(text: String): List<String>? {
        val cleaned = text.uppercase()
            .replace('O', '0')
            .replace('I', '1')
            .replace('L', '1')
            .replace('|', '1')
            .filter { it !in suitLetters && it !in IGNORED }
        if (cleaned.isEmpty()) return null
        return segment(cleaned, 0)
    }

    private fun segment(value: String, start: Int): List<String>? {
        if (start == value.length) return emptyList()
        for (token in rankTokens) {
            if (value.startsWith(token, start)) {
                val rest = segment(value, start + token.length) ?: continue
                return listOf(token) + rest
            }
        }
        return null
    }

    /**
     * Returns a card list that matches [total], or null when the read is missing or ambiguous.
     *
     * Every distinct rank found in the crop must appear in the reconstructed hand, so a stray
     * rank from a neighbouring hand or the table lettering makes the result fall back instead
     * of producing confident but wrong cards. One or two distinct ranks may repeat (pair or a
     * three-card hand with a repeated rank); three distinct ranks must be a three-card hand.
     * Four or more distinct ranks are treated as too noisy.
     */
    fun findHand(ranks: List<String>, total: Int): List<String>? {
        val observed = ranks.distinct()
        if (observed.isEmpty() || observed.size > 3) return null
        val targetCount = maxOf(2, observed.size)
        val maxCount = when (observed.size) {
            1 -> 4
            2 -> 3
            else -> 3
        }
        val maxCopies = when (observed.size) {
            1 -> 4
            2 -> 2
            else -> 1
        }
        for (count in targetCount..maxCount) {
            val matches = combinations(observed, count, maxCopies)
                .filter { it.toSet().size == observed.size }
                .filter { handTotal(it) == total }
            if (matches.size == 1) return matches[0]
            if (matches.size > 1) return null
        }
        return null
    }

    fun toValues(ranks: List<String>): List<Int> = ranks.map { cardValue(it) }

    fun label(ranks: List<String>): String = ranks.joinToString("+")

    private fun combinations(symbols: List<String>, count: Int, maxCopies: Int): List<List<String>> {
        val result = mutableListOf<List<String>>()
        val used = IntArray(symbols.size)
        fun build(start: Int, current: MutableList<String>) {
            if (current.size == count) {
                result.add(current.toList())
                return
            }
            for (i in start until symbols.size) {
                if (used[i] >= maxCopies) continue
                used[i]++
                current.add(symbols[i])
                build(i, current)
                current.removeAt(current.size - 1)
                used[i]--
            }
        }
        build(0, mutableListOf())
        return result
    }

    private fun cardValue(rank: String): Int = when (rank.uppercase()) {
        "A" -> 1
        "J", "Q", "K", "10" -> 10
        else -> rank.toIntOrNull() ?: 0
    }

    private fun handTotal(hand: List<String>): Int {
        val values = hand.map { cardValue(it) }
        var total = values.sum()
        var aces = values.count { it == 1 }
        while (aces > 0 && total + 10 <= 21) {
            total += 10
            aces--
        }
        return total
    }
}
