package com.example.blackjackai

class ShoeTracker(private val decks: Int = 8) {
    private val remaining = IntArray(11)

    init {
        reset()
    }

    fun reset() {
        for (r in 1..9) remaining[r] = 4 * decks
        remaining[10] = 16 * decks
        remaining[0] = 0
    }

    fun totalLeft(): Int = remaining.sum()

    fun remainingOf(rank: Int): Int {
        return if (rank in 1..10) remaining[rank] else 0
    }

    fun remove(ranks: List<Int>) {
        for (r in ranks) {
            if (r in 1..10 && remaining[r] > 0) remaining[r]--
        }
    }

    fun removeOne(rank: Int) {
        if (rank in 1..10 && remaining[rank] > 0) remaining[rank]--
    }

    fun snapshot(): IntArray = remaining.copyOf()

    fun compositionText(): String {
        val parts = (1..10).map { r ->
            val label = if (r == 1) "A" else r.toString()
            label + ":" + remaining[r]
        }
        return "剩余 " + totalLeft() + " 张 | " + parts.joinToString(" ")
    }
}