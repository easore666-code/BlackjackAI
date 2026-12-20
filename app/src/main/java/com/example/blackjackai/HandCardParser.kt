package com.example.blackjackai

/**
 * Reconstructs a blackjack hand from OCR text of the cards area.
 *
 * ML Kit may read a card's top-left rank, its upside-down bottom-right rank, suit glyphs as
 * stray characters, or table lettering (for example "3 TO 2") that happens to contain a
 * digit. This parser is therefore deliberately tolerant:
 *  - ranks are extracted token by token, ignoring suit symbols and short suit-like tails;
 *  - 6 and 9 are treated as one confusable class (an upside-down 6 reads as 9);
 *  - the hand is rebuilt from the subset of recognized ranks that gives a unique hand
 *    totaling the pill value; fewer cards are tried first, so a two-card hand is preferred
 *    over a longer hand that happens to add up to the same total.
 *
 * The result is only accepted when it is unambiguous; otherwise the caller falls back to
 * advice based on the total alone.
 */
object HandCardParser {
    private val rankTokens = listOf("10", "A", "J", "Q", "K", "2", "3", "4", "5", "6", "7", "8", "9")
    private const val SUIT_SYMBOLS = "♠♥♦♣♤♡◇♧"
    private val suitLike = "SHDCVWMYX©®°·•,".toSet()
    private val separator = Regex("[\\s,;/|]+")

    fun extractRanks(lines: List<OcrLine>): List<String> {
        val result = mutableListOf<String>()
        for (line in lines) {
            result += ranksFromLine(line.text)
        }
        return result
    }

    fun extractRanks(text: String): List<String> = ranksFromLine(text)

    /**
     * Splits an OCR line into rank tokens. Tokens like "10", "10♦", "Qv", "6Y", "10S" or "Q6"
     * yield ranks; words such as "BLACKJACK", "PAYS" or "AND" are rejected.
     */
    private fun ranksFromLine(text: String): List<String> {
        val normalized = text.uppercase()
            .replace("1O", "10").replace("IO", "10").replace("LO", "10")
            .replace("I0", "10").replace("L0", "10")
            .replace('O', '0')
            .replace('I', '1').replace('L', '1').replace('|', '1')
            .filter { it !in SUIT_SYMBOLS && it.code != 0xFE0F }
        val result = mutableListOf<String>()
        for (raw in normalized.split(separator)) {
            val token = raw.trim { !(it in 'A'..'Z') && !(it in '0'..'9') }
            if (token.isEmpty()) continue
            // A stray suit glyph (for example a heart read as "V") is harmless. Any other
            // non-rank token means this line is table lettering or a name, so the whole line
            // is discarded; that prevents "BLACKJACK PAYS 3 TO 2" from donating a 3 or 2.
            if (token.length <= 2 && token.all { it in suitLike }) continue
            val ranks = rankTokensFromToken(token) ?: return emptyList()
            result += ranks
        }
        return result
    }

    private fun rankTokensFromToken(token: String): List<String>? {
        val segmented = segment(token)
        if (segmented != null) return segmented
        val prefix = rankPrefix(token)
        if (prefix != null) {
            val rest = token.substring(prefix.length)
            if (rest.isNotEmpty() && rest.length <= 2 && rest.all { it in suitLike }) return listOf(prefix)
        }
        return null
    }

    private fun segment(value: String, start: Int = 0): List<String>? {
        if (start == value.length) return emptyList()
        for (token in rankTokens) {
            if (value.startsWith(token, start)) {
                val rest = segment(value, start + token.length) ?: continue
                return listOf(token) + rest
            }
        }
        return null
    }

    private fun rankPrefix(token: String): String? {
        for (rank in rankTokens) {
            if (token.startsWith(rank)) return rank
        }
        return null
    }

    /**
     * Returns a hand matching [total], or null when the read is missing or ambiguous.
     */
    fun findHand(ranks: List<String>, total: Int): List<String>? {
        val observed = ranks.distinct()
        if (observed.isEmpty()) return null
        val classes = classes(observed)
        val maxSize = minOf(classes.size, 3)
        for (size in maxSize downTo 1) {
            val minCount = maxOf(2, size)
            val maxCount = when (size) {
                1 -> 4
                2 -> 3
                else -> 3
            }
            for (count in minCount..maxCount) {
                val matches = mutableSetOf<List<String>>()
                for (subset in subsets(classes, size)) {
                    val pool = subset.flatMap { it }.distinct()
                    for (hand in multisets(pool, count)) {
                        if (!subset.all { cls -> hand.any { it in cls } }) continue
                        if (handTotal(hand) != total) continue
                        matches += hand.sorted()
                    }
                }
                if (matches.size == 1) return matches.first().toList()
                if (matches.size > 1) return null
            }
        }
        return null
    }

    fun toValues(ranks: List<String>): List<Int> = ranks.map { cardValue(it) }

    fun label(ranks: List<String>): String = ranks.joinToString("+")

    private fun classes(observed: List<String>): List<Set<String>> {
        val result = mutableListOf<Set<String>>()
        var sixNine = false
        for (rank in observed) {
            if (rank == "6" || rank == "9") {
                if (!sixNine) {
                    result.add(setOf("6", "9"))
                    sixNine = true
                }
            } else {
                result.add(setOf(rank))
            }
        }
        return result
    }

    private fun subsets(classes: List<Set<String>>, size: Int): List<List<Set<String>>> {
        val result = mutableListOf<List<Set<String>>>()
        fun build(start: Int, current: MutableList<Set<String>>) {
            if (current.size == size) {
                result.add(current.toList())
                return
            }
            for (i in start until classes.size) {
                current.add(classes[i])
                build(i + 1, current)
                current.removeAt(current.size - 1)
            }
        }
        build(0, mutableListOf())
        return result
    }

    private fun multisets(pool: List<String>, count: Int): List<List<String>> {
        val result = mutableListOf<List<String>>()
        fun build(start: Int, current: MutableList<String>) {
            if (current.size == count) {
                result.add(current.toList())
                return
            }
            for (i in start until pool.size) {
                current.add(pool[i])
                build(i, current)
                current.removeAt(current.size - 1)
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
