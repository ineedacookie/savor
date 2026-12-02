package com.example.savor

import org.json.JSONObject
import kotlin.math.roundToInt

internal enum class NutritionSex(val label: String) { Female("Female"), Male("Male") }
internal enum class ActivityLevel(val label: String) {
    Inactive("Inactive"), LowActive("Low active"), Active("Active"), VeryActive("Very active")
}
internal enum class WeightGoal(val label: String) { Lose("Lose weight"), Maintain("Maintain"), Gain("Gain weight") }

internal data class FamilyMember(
    val id: String,
    val name: String,
    val birthYear: Int,
    val heightCm: Double,
    val weightKg: Double,
    val sex: NutritionSex,
    val activity: ActivityLevel,
    val goal: WeightGoal,
    val useTargets: Boolean
) {
    fun isAdult(year: Int) = year - birthYear >= 20 // With only a birth year, part of the 19th year may still be age 18.

    fun canSetLossGoal(year: Int) = isAdult(year) && weightKg / (heightCm / 100 * (heightCm / 100)) >= 25

    fun nutritionTargets(year: Int): NutritionTargets? {
        if (!useTargets || !isAdult(year)) return null
        val age = year - birthYear
        // National Academies Dietary Reference Intakes for Energy (2023), Table 5-16.
        val baseline = when (sex) {
            NutritionSex.Female -> when (activity) {
                ActivityLevel.Inactive -> 584.90 + 5.72 * heightCm + 11.71 * weightKg
                ActivityLevel.LowActive -> 575.77 + 6.60 * heightCm + 12.14 * weightKg
                ActivityLevel.Active -> 710.25 + 6.54 * heightCm + 12.34 * weightKg
                ActivityLevel.VeryActive -> 511.83 + 9.07 * heightCm + 12.56 * weightKg
            } - 7.01 * age
            NutritionSex.Male -> when (activity) {
                ActivityLevel.Inactive -> 753.07 + 6.50 * heightCm + 14.10 * weightKg
                ActivityLevel.LowActive -> 581.47 + 8.30 * heightCm + 14.94 * weightKg
                ActivityLevel.Active -> 1004.82 + 6.52 * heightCm + 15.91 * weightKg
                ActivityLevel.VeryActive -> -517.88 + 15.61 * heightCm + 19.11 * weightKg
            } - 10.83 * age
        }
        val adjustment = (baseline * 0.05).coerceIn(0.0, 250.0)
        val energy = when (goal) {
            WeightGoal.Lose -> if (canSetLossGoal(year)) baseline - adjustment.coerceAtMost((baseline - 1500).coerceAtLeast(0.0)) else baseline
            WeightGoal.Maintain -> baseline
            WeightGoal.Gain -> baseline + adjustment
        }
        if (!energy.isFinite() || energy < 1000) return null
        return NutritionTargets(
            calories = energy.roundToInt(),
            protein = (energy * 0.20 / 4).roundToInt(),
            carbs = (energy * 0.50 / 4).roundToInt(),
            fat = (energy * 0.30 / 9).roundToInt(),
            fiber = (energy * 0.014).roundToInt()
        )
    }

    fun toJson() = JSONObject().put("id", id).put("name", name).put("birthYear", birthYear)
        .put("heightCm", heightCm).put("weightKg", weightKg).put("sex", sex.name)
        .put("activity", activity.name).put("goal", goal.name).put("useTargets", useTargets)

    companion object {
        fun fromJson(json: JSONObject): FamilyMember = FamilyMember(
            json.getString("id"), json.getString("name"), json.getInt("birthYear"),
            json.getDouble("heightCm"), json.getDouble("weightKg"),
            NutritionSex.valueOf(json.getString("sex")), ActivityLevel.valueOf(json.getString("activity")),
            WeightGoal.valueOf(json.getString("goal")), json.getBoolean("useTargets")
        )
    }
}

internal data class NutritionTargets(val calories: Int, val protein: Int, val carbs: Int, val fat: Int, val fiber: Int) {
    fun label() = "≈$calories kcal · ≈$protein g protein · ≈$carbs g carbs · ≈$fat g fat · ≈$fiber g fiber"
}

internal fun List<FamilyMember>.planningTargets(year: Int): String {
    if (isEmpty()) return ""
    val targets = mapNotNull { it.nutritionTargets(year) }
    val youngerMembers = count { !it.isAdult(year) }
    return buildString {
        appendLine("Plan one shared menu for $size family members.")
        if (youngerMembers > 0) appendLine("Include age-appropriate choices for $youngerMembers younger household members and apply no weight-change targets to them.")
        if (targets.isNotEmpty()) {
            appendLine("Adult daily planning targets (approximate, anonymous):")
            targets.forEachIndexed { index, target -> appendLine("Adult ${index + 1}: ${target.label()}") }
            append("Choose meals whose weekly-average daily totals for a standard serving are near the average of these targets. " +
                "Keep protein, carbs, fat, and fiber balanced across the week. Use the same dishes with adjustable portions for different needs. " +
                "Report nutrition per standard serving.")
        }
    }.trim()
}
