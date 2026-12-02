package com.example.savor

import org.json.JSONObject
import kotlin.math.roundToInt

internal val nutritionFields = setOf("calories", "protein", "carbs", "fat", "fiber")

internal data class RecipeNutritionRequest(val recipe: Recipe, val missing: Set<String>)

internal fun JSONObject?.nutritionValues(): Map<String, Int> = nutritionFields.mapNotNull { field ->
    val amount = this?.optDouble(field, Double.NaN) ?: return@mapNotNull null
    if (amount in 0.0..Int.MAX_VALUE.toDouble()) field to amount.roundToInt() else null
}.toMap()

internal fun Recipe.nutritionValues(): Map<String, Int> =
    mapOf("calories" to calories, "protein" to protein, "carbs" to carbs, "fat" to fat, "fiber" to fiber)
        .knownNutrition(estimatedNutrition, reportedZeroNutrition)

internal fun Meal.nutritionValues(): Map<String, Int> =
    mapOf("calories" to calories, "protein" to protein, "carbs" to carbs, "fat" to fat, "fiber" to fiber)
        .knownNutrition(estimatedNutrition, reportedZeroNutrition)

private fun Map<String, Int>.knownNutrition(estimates: Set<String>, reportedZeros: Set<String>): Map<String, Int> =
    filter { (field, amount) -> amount > 0 || amount == 0 && (field in estimates || field in reportedZeros) }

internal fun Recipe.withNutrition(values: Map<String, Int>, estimated: Boolean = false): Recipe = copy(
    calories = values["calories"] ?: calories,
    protein = values["protein"] ?: protein,
    carbs = values["carbs"] ?: carbs,
    fat = values["fat"] ?: fat,
    fiber = values["fiber"] ?: fiber,
    estimatedNutrition = if (estimated) estimatedNutrition + values.keys else estimatedNutrition - values.keys,
    reportedZeroNutrition = if (estimated) reportedZeroNutrition - values.keys
        else (reportedZeroNutrition - values.keys) + values.filterValues { it == 0 }.keys
)

internal fun Set<String>.nutritionAmount(field: String, amount: Int?): String = when {
    amount == null -> "—"
    field in this -> "≈$amount"
    else -> amount.toString()
}

internal fun Set<String>.nutritionSummary(nutrition: Map<String, Int>, vararg fields: Pair<String, String>): String =
    fields.mapNotNull { (field, unit) -> nutrition[field]?.let { "${nutritionAmount(field, it)} $unit" } }
        .joinToString(" · ")
