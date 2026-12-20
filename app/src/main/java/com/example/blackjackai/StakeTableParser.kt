package com.example.blackjackai

import kotlin.math.abs

/** One line of text recognized by ML Kit together with its bounding box in screen pixels. */
data class OcrLine(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
}

data class StakeParseResult(
    val usernameFound: Boolean,
    val playerTotal: Int?,
    val dealerUp: Int?
)

/**
 * Reads a Stake live blackjack table ("Speed Blackjack") from OCR lines with boxes.
 *
 * The user's seat is located by username, so the user can sit at any of the seats. The hand
 * total is the white pill directly above the username and the dealer up card is the white pill
 * below the dealer's cards. Positions are derived from the OCR boxes, so no fixed seat position
 * or fixed screen resolution is required.
 */
object StakeTableParser {
    private val waitPattern = Regex("下一局|即将开始")

    fun parse(lines: List<OcrLine>, username: String, width: Int, height: Int): StakeParseResult {
        val wanted = normalizeUsername(username)
        if (wanted.isEmpty()) return StakeParseResult(false, null, null)

        // The overlay window is top-right and is captured by MediaProjection as well.
        // Ignore its text so the overlay's own advice can never be parsed as table content.
        val visible = lines.filterNot { isOverlayLine(it, width, height) }

        val nameMatches = visible.filter { matchesUsername(it.text, wanted) }
        if (nameMatches.isEmpty()) return StakeParseResult(false, null, null)

        var pill: OcrLine? = null
        var total: Int? = null
        for (nameLine in nameMatches) {
            val found = findTotalPill(visible, nameLine, width, height)
            if (found != null) {
                pill = found.first
                total = found.second
                break
            }
        }
        val dealer = pill?.let { findDealerUp(visible, it, width, height) }
        return StakeParseResult(true, total, dealer)
    }

    /** True while the table shows the "next round is about to start" text. */
    fun isWaitingForNextRound(lines: List<OcrLine>, width: Int, height: Int): Boolean =
        lines.any { !isOverlayLine(it, width, height) && waitPattern.containsMatchIn(it.text) }

    private fun isOverlayLine(line: OcrLine, width: Int, height: Int): Boolean =
        line.centerY < height * 0.25f && line.centerX > width * 0.58f

    private fun normalizeUsername(value: String): String =
        value.trim().lowercase().replace(Regex("\\s+"), "")

    private fun matchesUsername(text: String, wanted: String): Boolean {
        val normalized = normalizeUsername(text).trim('.', '…', ',', ':', '"')
        if (normalized.isEmpty()) return false
        if (normalized == wanted) return true
        // Stake truncates long names with "...".
        if (normalized.length >= 4 && wanted.startsWith(normalized)) return true
        if (normalized.startsWith(wanted)) return true
        // Tolerate a single OCR character slip in reasonably long names.
        if (wanted.length >= 5 && abs(normalized.length - wanted.length) <= 1 &&
            levenshtein(normalized, wanted) <= 1
        ) return true
        return false
    }

    private fun findTotalPill(
        lines: List<OcrLine>,
        nameLine: OcrLine,
        width: Int,
        height: Int
    ): Pair<OcrLine, Int>? {
        return lines.mapNotNull { line ->
            val value = parseTotalValue(line.text) ?: return@mapNotNull null
            val dx = abs(line.centerX - nameLine.centerX)
            val dy = nameLine.top - line.bottom
            if (dx > width * 0.08f) return@mapNotNull null
            if (dy < -height * 0.015f || dy > height * 0.06f) return@mapNotNull null
            Triple(line, value, dx * 2.0 + abs(dy))
        }.minByOrNull { it.third }?.let { it.first to it.second }
    }

    private fun findDealerUp(lines: List<OcrLine>, playerPill: OcrLine, width: Int, height: Int): Int? {
        return lines.mapNotNull { line ->
            val value = parseDealerValue(line.text) ?: return@mapNotNull null
            val x = line.centerX
            if (x < width * 0.24f || x > width * 0.43f) return@mapNotNull null
            val dy = playerPill.centerY - line.centerY
            if (dy < height * 0.10f || dy > height * 0.22f) return@mapNotNull null
            val score = abs(x - width * 0.333f) + abs(dy - height * 0.15f)
            Triple(line, value, score)
        }.minByOrNull { it.third }?.second
    }

    private fun parseTotalValue(text: String): Int? {
        val t = text.trim().lowercase().replace(Regex("\\s+"), "")
        if (t == "blackjack" || t == "bj") return 21
        if (t == "bust" || t == "busted") return 22
        if (!Regex("^[0-9ooldqilz|sbg!]{1,2}$").matches(t)) return null
        val digits = normalizeDigits(t)
        if (digits.length !in 1..2) return null
        val value = digits.toIntOrNull() ?: return null
        return value.takeIf { it in 4..30 }
    }

    private fun parseDealerValue(text: String): Int? {
        val t = text.trim().lowercase().replace(Regex("\\s+"), "").trim('.', ',')
        return when (t) {
            "a", "ace", "1", "11" -> 1
            "j", "q", "k", "10", "jack", "queen", "king" -> 10
            "2", "3", "4", "5", "6", "7", "8", "9" -> t.toIntOrNull()
            else -> null
        }
    }

    private fun normalizeDigits(value: String): String {
        val builder = StringBuilder()
        for (ch in value) {
            when (ch) {
                'o', 'd', 'q' -> builder.append('0')
                'l', 'i', '|', '!' -> builder.append('1')
                'z' -> builder.append('2')
                's' -> builder.append('5')
                'b' -> builder.append('8')
                'g' -> builder.append('9')
                in '0'..'9' -> builder.append(ch)
            }
        }
        return builder.toString()
    }

    private fun levenshtein(a: String, b: String): Int {
        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(
                    current[j - 1] + 1,
                    previous[j] + 1,
                    previous[j - 1] + cost
                )
            }
            val swap = previous
            previous = current
            current = swap
        }
        return previous[b.length]
    }
}
