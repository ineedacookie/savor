package com.example.savor

import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class NutritionSex(val label: String) { Female("Female"), Male("Male") }
internal enum class ActivityLevel(val label: String, val multiplier: Double, val detail: String) {
    Inactive("Inactive", 1.2, "Mostly sitting, little exercise"),
    LowActive("Low active", 1.375, "Light exercise 1–3 days/week"),
    Active("Active", 1.55, "Moderate exercise 3–5 days/week"),
    VeryActive("Very active", 1.725, "Hard exercise 6–7 days/week")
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
    fun isAdult(year: Int) = year - birthYear >= 20

    fun bmi(): Double {
        val heightM = heightCm / 100.0
        return if (heightM > 0.0) weightKg / (heightM * heightM) else 0.0
    }

    fun canSetLossGoal(year: Int) = isAdult(year) && bmi() >= 19.0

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
    fun label(): String =
        "$calories kcal · ${protein}g P · ${carbs}g C · ${fat}g F · ${fiber}g fib"

    fun detailLabel(): String {
        val delta = calories - maintenanceCalories
        val note = when {
            delta < 0 -> " ($delta from $maintenanceCalories)"
            delta > 0 -> " (+$delta from $maintenanceCalories)"
            else -> ""
        }
        return "$calories kcal$note · ${protein}g P · ${carbs}g C · ${fat}g F · ${fiber}g fib"
    }

    fun compactLabel(): String = label()
}

/**
 * Whole-number serving plan for a single family member across a day's meals.
 * Every person always gets whole servings (1, 2, or 3) of each meal — never awkward decimals.
 */
internal data class MemberWholePortions(
    val member: FamilyMember,
    val targets: NutritionTargets?,
    val servingsByMealId: Map<String, Int>
) {
    fun servingsFor(meal: Meal): Int = servingsByMealId[meal.id] ?: 1

    fun dayMacros(dayMeals: List<Meal>): NutritionTargets = NutritionTargets(
        calories = dayMeals.sumOf { it.calories * servingsFor(it) },
        protein = dayMeals.sumOf { it.protein * servingsFor(it) },
        carbs = dayMeals.sumOf { it.carbs * servingsFor(it) },
        fat = dayMeals.sumOf { it.fat * servingsFor(it) },
        fiber = dayMeals.sumOf { it.fiber * servingsFor(it) }
    )
}

/**
 * Base 1-serving daily target: anchored to the smallest adult calorie target in the household
 * so that 1 whole serving per meal fits the lowest-calorie member without fractional splitting,
 * while members with higher targets receive +1 whole serving on the snack or meal(s) that match their gap.
 */
internal fun List<FamilyMember>.baseOneServingDailyTargets(year: Int): NutritionTargets? {
    val memberTargets = mapNotNull { it.nutritionTargets(year) }
    if (memberTargets.isEmpty()) return null
    val baseCalories = memberTargets.minOf { it.calories }.toDouble()
    val maxProteinDensity = memberTargets.maxOf { it.protein.toDouble() / it.calories.coerceAtLeast(1) }
    val maxFiberDensity = memberTargets.maxOf { it.fiber.toDouble() / it.calories.coerceAtLeast(1) }
    return NutritionTargets(
        calories = baseCalories.roundToInt(),
        protein = (baseCalories * maxProteinDensity).roundToInt(),
        carbs = (baseCalories * 0.45 / 4.0).roundToInt(),
        fat = (baseCalories * 0.30 / 9.0).roundToInt(),
        fiber = maxOf(baseCalories * maxFiberDensity, 24.0).roundToInt()
    )
}

/**
 * Allocates whole integer servings (1 or 2) per meal for each family member.
 * The lowest-target adult always stays at 1 serving of each meal. Higher-target members only
 * receive +1 extra serving (max 2 per slot) when their target exceeds the household base by ≥140 kcal
 * and adding +1 serving brings them closer to their personal target without overshooting.
 */
internal fun List<FamilyMember>.allocateWholeServings(
    year: Int,
    dayMeals: List<Meal>
): List<MemberWholePortions> {
    if (isEmpty()) return emptyList()
    val fullDay = dayMeals.size >= 3 && dayMeals.sumOf { it.calories } >= 700
    val minTarget = mapNotNull { it.nutritionTargets(year)?.calories }.minOrNull()
    val baseDayCalories = dayMeals.sumOf { it.calories }

    return map { member ->
        val targets = member.nutritionTargets(year)
        val counts = dayMeals.associate { it.id to 1 }.toMutableMap()
        val gapFromBase = if (targets != null && minTarget != null) targets.calories - minTarget else 0
        if (fullDay && targets != null && gapFromBase >= 140) {
            var currentCalories = baseDayCalories
            var extraCaloriesAdded = 0
            repeat(3) {
                val currentError = abs(targets.calories - currentCalories)
                val bestExtra = dayMeals
                    .filter { candidate ->
                        candidate.calories in 80..650 &&
                            (counts[candidate.id] ?: 1) < 2 &&
                            extraCaloriesAdded + candidate.calories <= gapFromBase + 90 &&
                            currentCalories + candidate.calories <= targets.calories + 85
                    }
                    .minByOrNull { candidate ->
                        val err = abs(targets.calories - (currentCalories + candidate.calories))
                        // Slight preference for Snack or Lunch when calorie fit is similar
                        val slotBias = if (candidate.type == "Snack") -12 else if (candidate.type == "Lunch") -6 else 0
                        err + slotBias
                    }
                if (bestExtra != null) {
                    val newError = abs(targets.calories - (currentCalories + bestExtra.calories))
                    if (newError + 25 < currentError) {
                        counts[bestExtra.id] = (counts[bestExtra.id] ?: 1) + 1
                        currentCalories += bestExtra.calories
                        extraCaloriesAdded += bestExtra.calories
                    } else return@repeat
                } else return@repeat
            }
        }
        MemberWholePortions(member, targets, counts)
    }
}

/**
 * Adjusts each day's planned Meal.servingOverride so the batch cooked & shopped equals the exact sum
 * of whole servings allocated across all family members (e.g. 2 servings for Dinner, 3 for Snack).
 */
internal fun List<Meal>.withWholeFamilyBatchServings(
    members: List<FamilyMember>,
    year: Int
): List<Meal> {
    if (members.isEmpty() || isEmpty()) return this
    val overridesByMealId = mutableMapOf<String, Int?>()
    groupBy { it.date }.values.forEach { dayMeals ->
        val allocations = members.allocateWholeServings(year, dayMeals)
        dayMeals.forEach { meal ->
            val totalWhole = allocations.sumOf { it.servingsFor(meal) }.coerceIn(1, 12)
            overridesByMealId[meal.id] = totalWhole.takeIf { it != meal.servings }
        }
    }
    return map { meal ->
        if (meal.id in overridesByMealId) meal.copy(servingOverride = overridesByMealId[meal.id]) else meal
    }
}

internal fun mealPortionSummaryLine(
    members: List<FamilyMember>,
    meal: Meal,
    dayMeals: List<Meal>,
    year: Int
): String {
    if (members.isEmpty()) return ""
    val allocations = members.allocateWholeServings(year, dayMeals.ifEmpty { listOf(meal) })
    val allOne = allocations.all { it.servingsFor(meal) == 1 }
    return if (allOne) {
        if (allocations.size == 1) "${allocations.single().member.name}: 1 serving"
        else "1 serving each"
    } else {
        allocations.joinToString(" · ") { "${it.member.name} ${it.servingsFor(meal)}" }
    }
}

internal fun List<FamilyMember>.planningTargets(year: Int): String {
    if (isEmpty()) {
        return "Target balanced daily whole-food nutrition (~1,800 kcal unless preferences say otherwise, ≥90g protein, ≥26g fiber) plus plant Omega-3s (walnuts/chia/flax), iron + vitamin C, and calcium/B12. Keep 'servingSize' a short whole unit (e.g. '1 bowl', '2 pitas')."
    }
    val base = baseOneServingDailyTargets(year)
    val adults = filter { it.isAdult(year) }
    val hasFemale = adults.any { it.sex == NutritionSex.Female && (year - it.birthYear) in 20..52 }
    val losing = adults.any { it.useTargets && it.goal == WeightGoal.Lose && it.canSetLossGoal(year) }
    val maxTarget = adults.mapNotNull { it.nutritionTargets(year)?.calories }.maxOrNull()

    return buildString {
        appendLine("FAMILY NUTRIENT & WHOLE-PORTION PLAN ($size members):")
        if (base != null) {
            val extraGap = ((maxTarget ?: base.calories) - base.calories).coerceAtLeast(0)
            val snackKcal = if (extraGap in 100..260) extraGap.coerceIn(140, 220) else (base.calories * 0.11).roundToInt()
            val rem = base.calories - snackKcal
            val bKcal = (rem * 0.27).roundToInt()
            val lKcal = (rem * 0.35).roundToInt()
            val dKcal = rem - bKcal - lKcal
            appendLine("- 1 WHOLE SERVING DAILY TARGET (base person eats 1 whole serving of Breakfast, Lunch, Dinner, and Snack):")
            appendLine("  * Daily total for 1 serving each: ≈${base.calories} kcal (${base.calories - 50}–${base.calories + 50} kcal), ≥${base.protein}g protein, ≥${base.fiber}g fiber, ≈${base.carbs}g carbs, ≈${base.fat}g fat.")
            appendLine("  * Per-slot 1-serving targets: Breakfast ≈$bKcal kcal | Lunch ≈$lKcal kcal | Dinner ≈$dKcal kcal | Snack ≈$snackKcal kcal (protein- & fiber-rich snack so anyone needing +$extraGap kcal can simply eat 2 whole snacks!).")
        }
        append("- Micronutrient focus (no fish/mushrooms): ")
        if (losing) append("high protein & high-volume veggies/legumes for lean mass & satiety; ")
        if (hasFemale) append("iron-rich beans/lentils/greens paired with vitamin C; ")
        appendLine("plant Omega-3s (walnuts, chia, flax) + calcium/vitamin D/B12 (Greek yogurt, eggs, dairy).")
        append("- Keep portions WHOLE and simple: write 'servingSize' as a short, natural whole unit for 1 serving (e.g. '1 bowl (1½ cups)', '2 tacos', '1 pita + 1 cup soup', '1 cup yogurt + 2 tbsp walnuts'). Keep 'summary' under 10 words.")
    }.trim()
}
