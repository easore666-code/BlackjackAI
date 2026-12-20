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

/** Screen rectangle of the user's cards, used for the second (cropped) OCR pass. */
data class HandRegion(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

data class StakeParseResult(
    val seatFound: Boolean,
    val seatName: String?,
    val playerTotal: Int?,
    val busted: Boolean,
    val dealerUp: Int?,
    val seatIndex: Int,
    val hand: HandRegion?,
    val detectedNames: List<String>
)

/**
 * Stateful reader for a Stake live blackjack table ("Speed Blackjack", 7 seats).
 *
 * The user's seat is found by username, so it may be any of the 7 seats. Seat x positions are
 * fixed fractions of the screen width for this table; the hand total pill, dealer up-card pill
 * and the card region are derived from those positions plus the OCR boxes. A short lock on the
 * last recognised seat keeps the overlay stable when one frame's username OCR is noisy.
 */
class StakeTableTracker {
    private var lockedSeatX: Int? = null
    private var lastMatchAt = 0L

    fun reset() {
        lockedSeatX = null
        lastMatchAt = 0L
    }

    fun parse(lines: List<OcrLine>, username: String, width: Int, height: Int, now: Long): StakeParseResult {
        val wanted = normalizeUsername(username)
        val visible = lines.filterNot { isOverlayLine(it, width, height) }
        val names = seatNames(visible, height)
        val detected = names.sortedBy { it.centerX }.map { it.text.trim() }.distinct().take(8)
        if (wanted.isEmpty()) return notFound(detected)

        var best: OcrLine? = null
        var bestDistance = Int.MAX_VALUE
        for (line in names) {
            val distance = usernameDistance(line.text, wanted)
            if (distance < bestDistance) {
                bestDistance = distance
                best = line
            }
        }
        val maxDistance = when {
            wanted.length >= 8 -> 2
            wanted.length >= 4 -> 1
            else -> 0
        }

        var chosen: OcrLine? = null
        if (best != null && bestDistance <= maxDistance) {
            chosen = best
            lockedSeatX = best.centerX
            lastMatchAt = now
        } else if (lockedSeatX != null && now - lastMatchAt <= LOCK_MILLIS) {
            val lockX = lockedSeatX!!
            val near = names.minByOrNull { abs(it.centerX - lockX) }
            if (near != null && abs(near.centerX - lockX) <= width * 0.055f) {
                if (usernameDistance(near.text, wanted) <= maxDistance + 1) {
                    chosen = near
                    lockedSeatX = near.centerX
                    lastMatchAt = now
                } else {
                    // Another name is at the locked seat: the user must have switched seats.
                    lockedSeatX = null
                    lastMatchAt = 0L
                }
            }
            // If no name was read near the lock, keep using the locked x below.
        } else if (lockedSeatX != null) {
            lockedSeatX = null
            lastMatchAt = 0L
        }

        val seatX = chosen?.centerX ?: lockedSeatX
        if (seatX == null) return notFound(detected)

        val seatIndex = seatIndexFor(seatX, width)
        var total: Int? = null
        var pill: OcrLine? = null
        var busted = false
        if (chosen != null) {
            val found = findTotalPill(visible, chosen, width, height)
            if (found != null) {
                pill = found.first
                total = found.second
            } else if (findBustBadge(visible, chosen, width, height)) {
                busted = true
            }
        } else {
            val found = findPillNear(visible, lockedSeatX!!, width, height)
            if (found != null) {
                pill = found.first
                total = found.second
            }
        }
        val dealer = pill?.let { findDealerUp(visible, it, width, height) }
        val hand = if (total != null && pill != null && seatIndex >= 0) {
            handRegion(pill, seatIndex, width, height)
        } else null
        return StakeParseResult(true, chosen?.text?.trim(), total, busted, dealer, seatIndex, hand, detected)
    }

    /** True while the table shows the "next round is about to start" text (between rounds). */
    fun isWaitingForNextRound(lines: List<OcrLine>, width: Int, height: Int): Boolean =
        lines.any { !isOverlayLine(it, width, height) && waitPattern.containsMatchIn(it.text) }

    private fun notFound(detected: List<String>) =
        StakeParseResult(false, null, null, false, null, -1, null, detected)

    private fun isOverlayLine(line: OcrLine, width: Int, height: Int): Boolean {
        if (line.centerY < height * 0.25f && line.centerX > width * 0.58f) return true
        // Belt and braces: never parse the text of our own overlay, even if the window layout
        // changes (for example the long "recognised names" debug line wrapping).
        return overlayMarkers.any { line.text.contains(it) }
    }

    private fun seatNames(lines: List<OcrLine>, height: Int): List<OcrLine> =
        lines.filter { line ->
            val y = line.centerY.toFloat() / height
            if (y < 0.49f || y > 0.64f) return@filter false
            val text = line.text.trim()
            if (text.length !in 1..28) return@filter false
            if (text.none { it.isLetter() }) return@filter false
            if (text.any { it.code in 0x4E00..0x9FFF }) return@filter false
            text.lowercase().replace(Regex("\\s+"), "") !in tableLabels
        }

    private fun normalizeUsername(value: String): String =
        value.trim().lowercase().filter { it.isLetterOrDigit() }

    private fun usernameDistance(text: String, wanted: String): Int {
        val normalized = normalizeUsername(text)
        if (normalized.isEmpty()) return Int.MAX_VALUE
        if (normalized == wanted) return 0
        if (normalized.length >= 4 && wanted.startsWith(normalized)) return 1 // truncated name
        if (normalized.startsWith(wanted)) return 1
        return levenshtein(normalized, wanted)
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
            // Hand-total pills sit directly above the name. Bet chips are much higher and
            // offset horizontally, so a tight window avoids treating a chip as the total.
            if (dx > width * 0.06f) return@mapNotNull null
            if (dy < -height * 0.01f || dy > height * 0.045f) return@mapNotNull null
            Triple(line, value, dx * 2.0 + abs(dy))
        }.minByOrNull { it.third }?.let { it.first to it.second }
    }

    private fun findBustBadge(lines: List<OcrLine>, nameLine: OcrLine, width: Int, height: Int): Boolean =
        lines.any { line ->
            val dx = abs(line.centerX - nameLine.centerX)
            val dy = nameLine.top - line.bottom
            dx <= width * 0.06f && dy >= -height * 0.01f && dy <= height * 0.05f &&
                bustPattern.containsMatchIn(line.text)
        }

    private fun findPillNear(
        lines: List<OcrLine>,
        x: Int,
        width: Int,
        height: Int
    ): Pair<OcrLine, Int>? {
        return lines.mapNotNull { line ->
            val value = parseTotalValue(line.text) ?: return@mapNotNull null
            if (abs(line.centerX - x) > width * 0.05f) return@mapNotNull null
            val y = line.centerY.toFloat() / height
            if (y < 0.49f || y > 0.58f) return@mapNotNull null
            Triple(line, value, abs(line.centerX - x))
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

    private fun seatIndexFor(x: Int, width: Int): Int {
        val fraction = x.toFloat() / width
        var best = -1
        var bestDistance = Float.MAX_VALUE
        for (i in seatXFractions.indices) {
            val distance = abs(fraction - seatXFractions[i])
            if (distance < bestDistance) {
                bestDistance = distance
                best = i
            }
        }
        return if (bestDistance <= 0.06f) best else -1
    }

    private fun handRegion(pill: OcrLine, seatIndex: Int, width: Int, height: Int): HandRegion {
        val scale = width / 1080f
        // The centre shifts slightly up-left when a third card is dealt.
        val cx = pill.centerX + (handDx[seatIndex] - 4f) * scale
        val cy = pill.centerY + (handDy[seatIndex] - 6f) * scale
        val halfW = 68f * scale
        val halfH = 70f * scale
        val left = maxOf(0, (cx - halfW).toInt())
        val top = maxOf(0, (cy - halfH).toInt())
        val right = minOf(width, (cx + halfW).toInt())
        val bottom = minOf(height, (cy + halfH).toInt())
        return HandRegion(left, top, right, bottom)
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

    private companion object {
        const val LOCK_MILLIS = 20_000L
        val waitPattern = Regex("下一局|即将开始")
        val bustPattern = Regex("(?i)bust|\\*|★|☆|✳|✦|✧|✺|✹")
        val tableLabels = setOf(
            "bet", "behind", "betbehind", "pairs", "perfectpairs", "perfect",
            "speed", "blackjack", "dealer", "muststand", "pays", "21+3"
        )
        val overlayMarkers = listOf(
            "BLACKJACK AI", "识别到：", "识别到:", "未找到您的座位", "已定位座位",
            "等待庄家", "等待发牌", "注：未识别", "本轮已结束", "本轮结果", "定位：",
            "上一局", "这一局结果", "已记录", "屏幕采集已停止", "请回到 App", "保险：不买"
        )
        val seatXFractions = floatArrayOf(0.101f, 0.216f, 0.350f, 0.497f, 0.643f, 0.777f, 0.897f)
        // Offsets (at 1080x2340) from the seat's total pill to the centre of its cards.
        val handDx = floatArrayOf(146f, 95f, 55f, 3f, -15f, -81f, -126f)
        val handDy = floatArrayOf(-169f, -179f, -186f, -198f, -188f, -176f, -168f)
    }
}
