package com.example.blackjackai

/** Converts common OCR card labels into blackjack values. */
object CardTextParser {
    private val rankRegex = Regex("(?i)(10|[2-9AJQK])")

    fun parse(text: String): List<Int> {
        return rankRegex.findAll(text.replace("一", "1").replace("O", "0"))
            .mapNotNull { tokenToValue(it.value) }
            .toList()
    }

    private fun tokenToValue(token: String): Int = when (token.uppercase()) {
        "A" -> 1
        "J", "Q", "K", "10" -> 10
        else -> token.toIntOrNull()?.coerceIn(2, 9) ?: 0
    }
}
