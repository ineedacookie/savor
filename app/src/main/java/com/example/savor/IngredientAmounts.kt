package com.example.savor

import java.math.RoundingMode

private val vulgarFractions = mapOf(
    '¼' to 0.25, '½' to 0.5, '¾' to 0.75, '⅓' to 1.0 / 3, '⅔' to 2.0 / 3,
    '⅛' to 0.125, '⅜' to 0.375, '⅝' to 0.625, '⅞' to 0.875
)
private val fraction = """\d+\s*[/⁄]\s*\d+"""
private val vulgar = "[${vulgarFractions.keys.joinToString("")}]"
private val amount = """(?:\d+\s+$fraction|\d*\s*$vulgar|$fraction|\d*\.\d+|\d+)"""
private val leadingAmount = Regex("""^(\s*)($amount)(?:(\s*[-–—]\s*|\s+to\s+)($amount))?(?![\d./⁄])""", RegexOption.IGNORE_CASE)
private val mixedFraction = Regex("""^(?:(\d+)\s+)?(\d+)\s*[/⁄]\s*(\d+)$""")
private val packageSize = Regex("""^\s*-\s*(?:ounce|oz|gram|g|ml|liter|lb|pound)\b""", RegexOption.IGNORE_CASE)

internal fun String.scaleIngredient(fromServings: Int, toServings: Int): String {
    if (fromServings <= 0 || toServings <= 0 || fromServings == toServings) return this
    val match = leadingAmount.find(this) ?: return this
    val suffix = substring(match.range.last + 1)
    if (packageSize.containsMatchIn(suffix)) return this

    fun scaled(raw: String): String? {
        val text = raw.trim()
        val tail = vulgarFractions[text.lastOrNull()]
        val parts = mixedFraction.matchEntire(text)
        val value = when {
            tail != null -> (text.dropLast(1).trim().toDoubleOrNull() ?: 0.0) + tail
            parts != null -> {
                val (_, whole, numerator, denominator) = parts.groupValues
                (whole.toDoubleOrNull() ?: 0.0) + numerator.toDouble() / denominator.toDouble()
            }
            else -> text.toDoubleOrNull() ?: return null
        }
        val result = value * toServings / fromServings
        if (!result.isFinite()) return null
        return result.toBigDecimal().setScale(3, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    }

    val (_, whitespace, first, separator, last) = match.groupValues
    val firstAmount = scaled(first) ?: return this
    val lastAmount = if (last.isEmpty()) "" else scaled(last) ?: return this
    return whitespace + firstAmount + separator + lastAmount + suffix
}
