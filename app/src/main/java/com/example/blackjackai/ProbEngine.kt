package com.example.blackjackai

import kotlin.random.Random

object ProbEngine {
    data class Result(
        val action: String,
        val winRate: Double,
        val pushRate: Double,
        val bustRate: Double,
        val ev: Double,
        val dealerHole: Map<Int, Double>
    )

    private const val SIMS = 4000

    fun evaluate(
        player: List<Int>,
        dealerUp: Int,
        shoe: IntArray,
        twoCards: Boolean = player.size == 2
    ): List<Result> {
        if (player.isEmpty() || dealerUp !in 1..10) return emptyList()
        val actions = possibleActions(player, dealerUp, twoCards)
        return actions.map { action ->
            simulate(player, dealerUp, shoe.copyOf(), action)
        }.sortedByDescending { it.ev }
    }

    fun dealerHoleDistribution(dealerUp: Int, shoe: IntArray): Map<Int, Double> {
        val total = shoe.sum().coerceAtLeast(1)
        val dist = mutableMapOf<Int, Double>()
        for (r in 1..10) {
            val p = shoe[r].toDouble() / total
            if (p > 0) dist[r] = p
        }
        return dist
    }

    private fun possibleActions(player: List<Int>, dealerUp: Int, twoCards: Boolean): List<String> {
        val list = mutableListOf("HIT", "STAND")
        if (twoCards) {
            list.add("DOUBLE")
            if (player.size == 2 && player[0] == player[1]) list.add("SPLIT")
        }
        return list
    }

    private fun simulate(
        player: List<Int>,
        dealerUp: Int,
        shoe: IntArray,
        action: String
    ): Result {
        var wins = 0
        var pushes = 0
        var busts = 0
        var totalEv = 0.0
        val holeCount = IntArray(11)

        repeat(SIMS) {
            val s = shoe.copyOf()
            for (c in player) if (c in 1..10 && s[c] > 0) s[c]--
            if (dealerUp in 1..10 && s[dealerUp] > 0) s[dealerUp]--

            val hole = draw(s) ?: 10
            holeCount[hole]++

            val (pFinal, playerBust, betMult) = playPlayer(player.toMutableList(), s, action)
            val dFinal = playDealer(dealerUp, hole, s)

            when {
                playerBust -> {
                    busts++
                    totalEv -= betMult
                }
                dFinal > 21 -> {
                    wins++
                    totalEv += betMult
                }
                pFinal > dFinal -> {
                    wins++
                    totalEv += betMult
                }
                pFinal < dFinal -> totalEv -= betMult
                else -> pushes++
            }
        }

        val n = SIMS.toDouble()
        val holeDist = (1..10).associateWith { holeCount[it] / n }.filter { it.value > 0 }
        return Result(
            action = action,
            winRate = wins / n,
            pushRate = pushes / n,
            bustRate = busts / n,
            ev = totalEv / n,
            dealerHole = holeDist
        )
    }

    private fun playPlayer(
        cards: MutableList<Int>,
        shoe: IntArray,
        action: String
    ): Triple<Int, Boolean, Double> {
        var bet = 1.0
        when (action) {
            "STAND" -> { }
            "HIT" -> {
                val c = draw(shoe) ?: 10
                cards.add(c)
                while (handTotal(cards).first < 17 && handTotal(cards).first <= 21) {
                    val next = draw(shoe) ?: break
                    cards.add(next)
                    if (handTotal(cards).first >= 17) break
                }
            }
            "DOUBLE" -> {
                bet = 2.0
                val c = draw(shoe) ?: 10
                cards.add(c)
            }
            "SPLIT" -> {
                bet = 2.0
                if (cards.size >= 2) cards.removeAt(1)
                val c = draw(shoe) ?: 10
                cards.add(c)
                if (handTotal(cards).first < 17) {
                    val c2 = draw(shoe) ?: 10
                    cards.add(c2)
                }
            }
        }
        val (total, _) = handTotal(cards)
        return Triple(total, total > 21, bet)
    }

    private fun playDealer(up: Int, hole: Int, shoe: IntArray): Int {
        val cards = mutableListOf(up, hole)
        while (true) {
            val (total, soft) = handTotal(cards)
            if (total > 21) return total
            if (total > 17 || (total == 17 && !soft)) return total
            val c = draw(shoe) ?: return total
            cards.add(c)
        }
    }

    private fun handTotal(cards: List<Int>): Pair<Int, Boolean> {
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

    private fun draw(shoe: IntArray): Int? {
        val total = shoe.sum()
        if (total <= 0) return null
        var r = Random.nextInt(total)
        for (rank in 1..10) {
            if (r < shoe[rank]) {
                shoe[rank]--
                return rank
            }
            r -= shoe[rank]
        }
        return null
    }
}