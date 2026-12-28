package com.example.savor

import org.json.JSONObject
import kotlin.math.roundToInt

internal enum class NutritionSex(val label: String) { Female("Female"), Male("Male") }
internal enum class ActivityLevel(val label: String, val multiplier: Double, val detail: String) {
    Inactive("Inactive", 1.2, "Desk / mostly sitting, little intentional exercise"),
    LowActive("Low active", 1.375, "Light exercise or walking 1–3 days/week"),
    Active("Active", 1.55, "Moderate exercise 3–5 days/week"),
    VeryActive("Very active", 1.725, "Hard exercise 6–7 days/week or physical job")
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

    fun bmi(): Double {
        val heightM = heightCm / 100.0
        return if (heightM > 0.0) weightKg / (heightM * heightM) else 0.0
    }

    // Prevent weight-loss deficits only when already near the WHO underweight boundary (BMI < 19.0).
    fun canSetLossGoal(year: Int) = isAdult(year) && bmi() >= 19.0

    /**
     * Mifflin-St Jeor resting metabolic rate × standard activity multiplier (TDEE).
     * Endorsed by the Academy of Nutrition and Dietetics for accurate adult energy estimates,
     * avoiding the high-BMI overestimation of total-mass doubly-labeled-water EER equations.
     */
    fun maintenanceCalories(year: Int): Double? {
        if (!isAdult(year)) return null
        val age = year - birthYear
        val sexOffset = if (sex == NutritionSex.Male) 5.0 else -161.0
        val bmr = 10.0 * weightKg + 6.25 * heightCm - 5.0 * age + sexOffset
        val tdee = bmr * activity.multiplier
        return tdee.takeIf { it.isFinite() && it >= 1000.0 }
    }

    fun nutritionTargets(year: Int): NutritionTargets? {
        if (!useTargets || !isAdult(year)) return null
        val tdee = maintenanceCalories(year) ?: return null
        val minSafeCalories = if (sex == NutritionSex.Female) 1200.0 else 1500.0
        val energy = when (goal) {
            WeightGoal.Lose -> if (canSetLossGoal(year)) {
                if (tdee <= minSafeCalories) tdee
                else (tdee - WEIGHT_LOSS_DEFICIT_KCAL).coerceAtLeast(minSafeCalories)
            } else tdee
            WeightGoal.Maintain -> tdee
            WeightGoal.Gain -> tdee + WEIGHT_GAIN_SURPLUS_KCAL
        }
        if (!energy.isFinite() || energy < 1000.0) return null
        // Slightly higher protein share during weight loss (25%) helps preserve lean mass and satiety.
        val proteinShare = if (goal == WeightGoal.Lose && canSetLossGoal(year)) 0.25 else 0.20
        val carbShare = if (goal == WeightGoal.Lose && canSetLossGoal(year)) 0.45 else 0.50
        val fatShare = 0.30
        return NutritionTargets(
            calories = energy.roundToInt(),
            maintenanceCalories = tdee.roundToInt(),
            protein = (energy * proteinShare / 4.0).roundToInt(),
            carbs = (energy * carbShare / 4.0).roundToInt(),
            fat = (energy * fatShare / 9.0).roundToInt(),
            fiber = (energy * 0.014).roundToInt().coerceAtLeast(22)
        )
    }

    fun toJson() = JSONObject().put("id", id).put("name", name).put("birthYear", birthYear)
        .put("heightCm", heightCm).put("weightKg", weightKg).put("sex", sex.name)
        .put("activity", activity.name).put("goal", goal.name).put("useTargets", useTargets)

    companion object {
        const val WEIGHT_LOSS_DEFICIT_KCAL = 500.0
        const val WEIGHT_GAIN_SURPLUS_KCAL = 300.0

        fun fromJson(json: JSONObject): FamilyMember = FamilyMember(
            json.getString("id"), json.getString("name"), json.getInt("birthYear"),
            json.getDouble("heightCm"), json.getDouble("weightKg"),
            NutritionSex.valueOf(json.getString("sex")), ActivityLevel.valueOf(json.getString("activity")),
            WeightGoal.valueOf(json.getString("goal")), json.getBoolean("useTargets")
        )
    }
}

internal data class NutritionTargets(
    val calories: Int,
    val protein: Int,
    val carbs: Int,
    val fat: Int,
    val fiber: Int,
    val maintenanceCalories: Int = calories
) {
    fun label(): String {
        val delta = calories - maintenanceCalories
        val goalNote = when {
            delta < 0 -> " (${delta} kcal/day from ≈$maintenanceCalories maintenance)"
            delta > 0 -> " (+$delta kcal/day from ≈$maintenanceCalories maintenance)"
            else -> ""
        }
        return "≈$calories kcal$goalNote · ≈$protein g protein · ≈$carbs g carbs · ≈$fat g fat · ≈$fiber g fiber"
    }

    fun compactLabel(): String =
        "≈$calories kcal · ≈$protein g P · ≈$carbs g C · ≈$fat g F · ≈$fiber g fiber"
}

internal fun List<FamilyMember>.planningTargets(year: Int): String {
    if (isEmpty()) return ""
    val targets = mapNotNull { it.nutritionTargets(year) }
    val youngerMembers = count { !it.isAdult(year) }
    return buildString {
        appendLine("Plan one shared menu for $size family members.")
        if (youngerMembers > 0) appendLine("Include age-appropriate choices for $youngerMembers younger household members and apply no weight-change targets to them.")
        if (targets.isNotEmpty()) {
            val avgCalories = targets.map { it.calories }.average().roundToInt()
            appendLine("Adult daily planning targets (approximate, anonymous; average target ≈$avgCalories kcal/day):")
            targets.forEachIndexed { index, target -> appendLine("Adult ${index + 1}: ${target.compactLabel()}") }
            append("Choose meals whose daily totals for a standard serving average near ≈$avgCalories kcal/day (unless the user's meal preferences specify a stricter calorie cap, in which case obey the stricter cap). " +
                "Keep protein, carbs, fat, and fiber balanced across the week. Use the same dishes with adjustable portions for different needs. " +
                "Report nutrition per standard serving.")
        }
    }.trim()
}
