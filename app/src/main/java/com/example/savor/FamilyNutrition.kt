package com.example.savor

import org.json.JSONObject
import kotlin.math.abs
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
        // Higher protein share during weight loss (25%) preserves lean mass and improves satiety.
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

internal data class MemberPortionPlan(
    val member: FamilyMember,
    val targets: NutritionTargets?,
    val multiplier: Double,
    val batchSharePercent: Int
) {
    val multiplierLabel: String get() = "${formatMultiplier(multiplier)}×"

    fun mealMacros(meal: Meal): NutritionTargets = NutritionTargets(
        calories = (meal.calories * multiplier).roundToInt(),
        protein = (meal.protein * multiplier).roundToInt(),
        carbs = (meal.carbs * multiplier).roundToInt(),
        fat = (meal.fat * multiplier).roundToInt(),
        fiber = (meal.fiber * multiplier).roundToInt()
    )

    fun dayMacros(dayMeals: List<Meal>): NutritionTargets = NutritionTargets(
        calories = (dayMeals.sumOf { it.calories } * multiplier).roundToInt(),
        protein = (dayMeals.sumOf { it.protein } * multiplier).roundToInt(),
        carbs = (dayMeals.sumOf { it.carbs } * multiplier).roundToInt(),
        fat = (dayMeals.sumOf { it.fat } * multiplier).roundToInt(),
        fiber = (dayMeals.sumOf { it.fiber } * multiplier).roundToInt()
    )

    fun mealPortionDetail(meal: Meal): String {
        val base = meal.servingSize.trim()
        return if (base.isNotBlank()) {
            base.scalePortionDescription(multiplier)
        } else {
            "$multiplierLabel standard serving ($batchSharePercent% of batch)"
        }
    }
}

/**
 * Computes the 1.0× standard-serving daily macro target for the household.
 * Uses the arithmetic mean of target calories so that individual portion multipliers sum to the
 * household serving count, while matching the highest protein-per-kcal and fiber-per-kcal density
 * needed by any member so nobody falls short on protein or fiber at their calorie portion.
 */
internal fun List<FamilyMember>.standardDailyTargets(year: Int): NutritionTargets? {
    val memberTargets = mapNotNull { it.nutritionTargets(year) }
    if (memberTargets.isEmpty()) return null
    val avgCalories = memberTargets.map { it.calories }.average()
    val avgMaint = memberTargets.map { it.maintenanceCalories }.average()
    val maxProteinDensity = memberTargets.maxOf { it.protein.toDouble() / it.calories.coerceAtLeast(1) }
    val maxFiberDensity = memberTargets.maxOf { it.fiber.toDouble() / it.calories.coerceAtLeast(1) }
    val avgCarbs = memberTargets.map { it.carbs }.average()
    val avgFat = memberTargets.map { it.fat }.average()
    return NutritionTargets(
        calories = avgCalories.roundToInt(),
        protein = maxOf(memberTargets.map { it.protein }.average(), avgCalories * maxProteinDensity).roundToInt(),
        carbs = avgCarbs.roundToInt(),
        fat = avgFat.roundToInt(),
        fiber = maxOf(memberTargets.map { it.fiber }.average(), avgCalories * maxFiberDensity, 26.0).roundToInt(),
        maintenanceCalories = avgMaint.roundToInt()
    )
}

/**
 * Computes per-person portion multipliers and exact % share of the cooked family batch.
 * When a full day of meals is planned (>=3 meals and >=900 kcal per standard serving), multipliers
 * adjust dynamically to that day's actual calorie total so each member still lands on their daily goal.
 */
internal fun List<FamilyMember>.calculatePortionPlans(
    year: Int,
    dayMeals: List<Meal> = emptyList()
): List<MemberPortionPlan> {
    if (isEmpty()) return emptyList()
    val standardDaily = standardDailyTargets(year)
    val plannedDayCalories = dayMeals.sumOf { it.calories }.takeIf { dayMeals.size >= 3 && it >= 900 }
    val referenceCalories = (plannedDayCalories ?: standardDaily?.calories)?.toDouble()?.takeIf { it > 0.0 }

    val rawMultipliers = map { member ->
        val t = member.nutritionTargets(year)
        val mult = if (t != null && referenceCalories != null) {
            (t.calories.toDouble() / referenceCalories).coerceIn(0.45, 2.4)
        } else 1.0
        Triple(member, t, mult)
    }

    val totalUnits = rawMultipliers.sumOf { it.third }.takeIf { it > 0.0 } ?: size.toDouble()
    val roundedShares = rawMultipliers.map { ((it.third / totalUnits) * 100.0).roundToInt() }.toMutableList()
    val diff = 100 - roundedShares.sum()
    if (diff != 0 && roundedShares.isNotEmpty()) {
        val largestIdx = rawMultipliers.indices.maxByOrNull { rawMultipliers[it].third } ?: 0
        roundedShares[largestIdx] = (roundedShares[largestIdx] + diff).coerceAtLeast(1)
    }

    return rawMultipliers.mapIndexed { idx, (member, targets, mult) ->
        MemberPortionPlan(
            member = member,
            targets = targets,
            multiplier = mult,
            batchSharePercent = roundedShares[idx]
        )
    }
}

internal fun List<FamilyMember>.householdFocusPriorities(year: Int): List<String> {
    val adults = filter { it.isAdult(year) }
    val losingWeight = adults.any { it.useTargets && it.goal == WeightGoal.Lose && it.canSetLossGoal(year) }
    val gainingWeight = adults.any { it.useTargets && it.goal == WeightGoal.Gain }
    val activeMembers = adults.any { it.activity == ActivityLevel.Active || it.activity == ActivityLevel.VeryActive }
    val premenopausalFemale = adults.any { it.sex == NutritionSex.Female && (year - it.birthYear) in 20..52 }
    val olderAdult = adults.any { (year - it.birthYear) >= 55 }
    val youngerMembers = any { !it.isAdult(year) }

    return buildList {
        if (losingWeight) {
            add("Calorie-deficit lean-mass & satiety protection: hit 100% of daily protein and high fiber (26–35g+) within the calorie budget using high-volume vegetables, legumes/lentils, Greek yogurt/cottage cheese, eggs, tofu/tempeh, or lean poultry.")
        }
        if (gainingWeight) {
            add("Healthy energy density: include extra virgin olive oil, nuts/nut butters, seeds, avocado, and whole grains to support lean mass.")
        }
        // Fish and mushrooms are always excluded in Savor, so proactively cover their signature nutrients!
        add("Fish-free & mushroom-free nutrient coverage: include plant Omega-3 ALA sources (walnuts, chia, ground flax, hemp seeds) plus Vitamin D, Calcium & B12 sources (Greek yogurt, kefir, eggs, fortified dairy/plant milk, cheese) across the week.")
        if (premenopausalFemale || activeMembers) {
            add("Iron, Folate & Magnesium support: pair iron-rich legumes, lentils, pumpkin seeds, and dark leafy greens with Vitamin C foods (bell peppers, citrus, tomatoes, berries) to maximize non-heme iron absorption.")
        }
        if (olderAdult) {
            add("Bone & cardiovascular support: emphasize calcium, potassium-rich produce/beans, extra virgin olive oil polyphenols, and evenly distributed protein across all 3 main meals.")
        }
        if (youngerMembers) {
            add("Family-friendly shared dishes: keep flavors approachable for younger household members with customizable toppings/spices and apply no weight-loss restrictions to children/teens.")
        }
    }
}

internal fun List<FamilyMember>.planningTargets(year: Int): String {
    if (isEmpty()) {
        return """
            Nutrient & Portion Guidelines:
            - Aim for balanced daily whole-food nutrition (~1,800–2,000 kcal unless meal preferences specify another cap, ≥90g protein, ≥28g fiber, complex carbs, and healthy unsaturated fats from extra virgin olive oil, nuts, and seeds).
            - Cover essential micronutrients without fish or mushrooms: plant Omega-3s (walnuts, chia, flax), iron + Vitamin C pairings (legumes/greens + peppers/citrus/tomatoes), calcium/B12/Vitamin D (yogurt, eggs, dairy/fortified foods), potassium, and magnesium.
            - Provide a concrete 1× standard serving measurement in "servingSize" for every meal (e.g., "1.5 cups lentil stew + 1 slice whole-grain bread").
        """.trimIndent()
    }

    val standard = standardDailyTargets(year)
    val portions = calculatePortionPlans(year)
    val youngerCount = count { !it.isAdult(year) }
    val priorities = householdFocusPriorities(year)

    return buildString {
        appendLine("HOUSEHOLD NUTRIENT & PORTION SPECIFICATION ($size family members):")
        if (youngerCount > 0) {
            appendLine("- Include age-appropriate shared meals for $youngerCount younger household member(s) and apply no weight-change deficits to them.")
        }
        if (standard != null) {
            val minKcal = (standard.calories - 65).coerceAtLeast(1100)
            val maxKcal = standard.calories + 65
            appendLine("- Per-Member Daily Targets & Portion Split from 1 Shared Menu (anonymous):")
            portions.forEachIndexed { idx, plan ->
                val t = plan.targets
                if (t != null) {
                    appendLine("  * Member ${idx + 1} (${plan.member.sex.label}, ${plan.member.goal.label}): target ≈${t.calories} kcal, ≥${t.protein}g protein, ≈${t.carbs}g carbs, ≈${t.fat}g fat, ≥${t.fiber}g fiber -> plates ${plan.multiplierLabel} standard serving (${plan.batchSharePercent}% of cooked batch)")
                } else {
                    appendLine("  * Member ${idx + 1} (General growth/maintenance): plates 1× standard serving (${plan.batchSharePercent}% of cooked batch)")
                }
            }
            appendLine()
            appendLine("- REQUIRED DAILY TOTALS FOR 1.0× STANDARD SERVING (Breakfast + Lunch + Dinner + Snack combined each day):")
            appendLine("  * Daily Calories: ≈${standard.calories} kcal (keep every day within $minKcal–$maxKcal kcal so each member's portion multiplier hits their exact calorie deficit/goal!)")
            appendLine("  * Daily Protein: ≥${standard.protein} g (CRITICAL: meet or exceed ${standard.protein}g protein every single day — do not under-deliver protein!)")
            appendLine("  * Daily Fiber: ≥${standard.fiber} g (aim for ${standard.fiber}–36g from beans, lentils, chickpeas, vegetables, whole grains, berries, seeds)")
            appendLine("  * Daily Carbs: ≈${standard.carbs} g (whole grains, legumes, fruit, vegetables) | Daily Fat: ≈${standard.fat} g (extra virgin olive oil, nuts, seeds, avocado, yogurt/eggs)")
            appendLine()
            val bKcal = (standard.calories * 0.24).roundToInt()
            val lKcal = (standard.calories * 0.31).roundToInt()
            val dKcal = (standard.calories * 0.33).roundToInt()
            val sKcal = standard.calories - bKcal - lKcal - dKcal
            val bProt = (standard.protein * 0.24).roundToInt()
            val lProt = (standard.protein * 0.31).roundToInt()
            val dProt = (standard.protein * 0.33).roundToInt()
            val sProt = (standard.protein - bProt - lProt - dProt).coerceAtLeast(10)
            appendLine("- TARGET PER-MEAL-SLOT BUDGET (for 1.0× standard serving):")
            appendLine("  * Breakfast (~24%): ≈$bKcal kcal, ≥${bProt}g protein, ≥6g fiber")
            appendLine("  * Lunch (~31%): ≈$lKcal kcal, ≥${lProt}g protein, ≥8g fiber")
            appendLine("  * Dinner (~33%): ≈$dKcal kcal, ≥${dProt}g protein, ≥8g fiber")
            appendLine("  * Snack (~12%): ≈$sKcal kcal, ≥${sProt}g protein, ≥4g fiber (make snacks protein- & fiber-rich, e.g. Greek yogurt/cottage cheese + fruit/nuts, edamame, roasted chickpeas, hummus + veggies)")
        }
        if (priorities.isNotEmpty()) {
            appendLine()
            appendLine("- ESSENTIAL MICRONUTRIENT & WHOLE-FOOD PRIORITIES:")
            priorities.forEach { appendLine("  * $it") }
        }
        appendLine()
        append("- PORTIONING DESIGN: Make every meal easy to portion differentially on the plate (e.g., clearly measurable protein + grain/legume + vegetables + dressing/topping) and write a specific, measurable 1.0× standard portion in \"servingSize\" (such as \"5 oz herb chicken, 3/4 cup farro, 1 cup cucumber-tomato salad & 2 tbsp tzatziki\" or \"1.5 cups lentil soup + 1 slice whole-grain bread\"). Report \"nutrition\" per 1.0× standard serving, while scaling \"ingredients\" for the full household batch.")
    }.trim()
}
