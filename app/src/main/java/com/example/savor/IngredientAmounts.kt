package com.example.savor

import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.roundToInt

private val vulgarFractions = mapOf(
    '¼' to 0.25, '½' to 0.5, '¾' to 0.75, '⅓' to 1.0 / 3, '⅔' to 2.0 / 3,
    '⅛' to 0.125, '⅜' to 0.375, '⅝' to 0.625, '⅞' to 0.875
)
private val fraction = """\d+\s*[/⁄]\s*\d+"""
private val vulgar = "[${vulgarFractions.keys.joinToString("")}]"
private val amount = """(?:\d+\s+$fraction|\d*\s*$vulgar|$fraction|\d*\.\d+|\d+)"""
private val leadingAmount = Regex("""^(\s*)($amount)(?:(\s*[-–—]\s*|\s+to\s+)($amount))?(?![\d./⁄])""", RegexOption.IGNORE_CASE)
private val inlineAmount = Regex("""(^|[\s(+,/&])($amount)(?![\d./⁄%])""")
private val mixedFraction = Regex("""^(?:(\d+)\s+)?(\d+)\s*[/⁄]\s*(\d+)$""")
private val packageSize = Regex("""^\s*-\s*(?:ounce|oz|gram|g|ml|liter|lb|pound)\b""", RegexOption.IGNORE_CASE)

private fun parseQuantityToken(raw: String): Double? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    val tail = vulgarFractions[text.lastOrNull()]
    val parts = mixedFraction.matchEntire(text)
    val value = when {
        tail != null -> (text.dropLast(1).trim().toDoubleOrNull() ?: 0.0) + tail
        parts != null -> {
            val (_, whole, numerator, denominator) = parts.groupValues
            val den = denominator.toDoubleOrNull()?.takeIf { it != 0.0 } ?: return null
            (whole.toDoubleOrNull() ?: 0.0) + numerator.toDouble() / den
        }
        else -> text.toDoubleOrNull() ?: return null
    }
    return value.takeIf { it.isFinite() && it > 0.0 }
}

internal fun String.scaleIngredient(fromServings: Int, toServings: Int): String {
    if (fromServings <= 0 || toServings <= 0 || fromServings == toServings) return this
    val match = leadingAmount.find(this) ?: return this
    val suffix = substring(match.range.last + 1)
    if (packageSize.containsMatchIn(suffix)) return this

    fun scaled(raw: String): String? {
        val value = parseQuantityToken(raw) ?: return null
        val result = value * toServings / fromServings
        if (!result.isFinite()) return null
        return result.toBigDecimal().setScale(3, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    }

    val (_, whitespace, first, separator, last) = match.groupValues
    val firstAmount = scaled(first) ?: return this
    val lastAmount = if (last.isEmpty()) "" else scaled(last) ?: return this
    return whitespace + firstAmount + separator + lastAmount + suffix
}

/**
 * Scales human-readable 1x serving descriptions (e.g. "5 oz chicken, 3/4 cup farro + 2 tbsp tzatziki")
 * by a per-person portion multiplier while preserving percentages like "2% Greek yogurt".
 */
internal fun String.scalePortionDescription(factor: Double): String {
    val clean = trim()
    if (clean.isEmpty() || !factor.isFinite() || factor <= 0.0 || abs(factor - 1.0) < 0.04) return clean
    if (Regex("""^1/\d+\s+of\b""", RegexOption.IGNORE_CASE).containsMatchIn(clean)) {
        return "${formatMultiplier(factor)}× ($clean)"
    }
    var changed = false
    val replaced = inlineAmount.replace(clean) { match ->
        val prefix = match.groupValues[1]
        val token = match.groupValues[2]
        val afterIdx = match.range.last + 1
        val tailText = if (afterIdx < clean.length) clean.substring(afterIdx) else ""
        if (packageSize.containsMatchIn(tailText)) return@replace match.value
        val parsed = parseQuantityToken(token) ?: return@replace match.value
        val scaled = parsed * factor
        changed = true
        prefix + formatKitchenAmount(scaled)
    }
    return if (changed) replaced else "${formatMultiplier(factor)}× ($clean)"
}

internal fun formatKitchenAmount(value: Double): String {
    if (!value.isFinite() || value <= 0.0) return "0"
    if (value >= 15.0) return value.roundToInt().toString()
    val whole = value.toInt()
    val frac = value - whole
    val friendlyFractions = listOf(
        0.0 to "",
        0.25 to "¼",
        1.0 / 3.0 to "⅓",
        0.5 to "½",
        2.0 / 3.0 to "⅔",
        0.75 to "¾",
        1.0 to "+"
    )
    val nearest = friendlyFractions.minByOrNull { abs(frac - it.first) }
    if (nearest != null && abs(frac - nearest.first) <= 0.06) {
        return when (nearest.second) {
            "" -> whole.coerceAtLeast(1).toString()
            "+" -> (whole + 1).toString()
            else -> if (whole == 0) nearest.second else "$whole${nearest.second}"
        }
    }
    return value.toBigDecimal().setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
}

internal fun formatMultiplier(factor: Double): String =
    factor.toBigDecimal().setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
