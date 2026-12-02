package com.example.savor

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID
import kotlin.math.roundToLong

internal val foodTypes = listOf(
    "Candy", "Dairy", "Fruit", "Vegetables", "Grains", "Meat & seafood", "Beans & nuts",
    "Drinks", "Mixed meal", "Other"
)

internal data class FoodEntry(
    val date: LocalDate,
    val name: String,
    val portion: String,
    val type: String,
    val nutrients: Map<String, Double>,
    val estimated: Set<String> = emptySet(),
    val id: String = UUID.randomUUID().toString()
) {
    fun toJson() = JSONObject()
        .put("id", id).put("date", date.toString()).put("name", name).put("portion", portion)
        .put("type", type).put("nutrition", JSONObject(nutrients)).put("estimated", JSONArray(estimated.toList()))
}

internal fun JSONObject?.foodNutrients(): Map<String, Double> = nutritionFields.mapNotNull { field ->
    val amount = this?.optDouble(field, Double.NaN) ?: return@mapNotNull null
    if (amount in 0.0..100_000.0) field to amount else null
}.toMap()

internal fun List<FoodEntry>.nutrientTotal(field: String): Double = sumOf { it.nutrients.getValue(field) }

internal fun foodAmount(amount: Double, approximate: Boolean = false): String {
    val tenths = (amount * 10).roundToLong()
    val display = if (tenths % 10 == 0L) (tenths / 10).toString() else "${tenths / 10}.${tenths % 10}"
    return if (approximate) "≈$display" else display
}

internal class FoodLog(context: Context) {
    private val prefs = context.getSharedPreferences("savor_food_log", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(load())
    val entries = state.asStateFlow()

    @Synchronized
    fun save(entry: FoodEntry, editing: Boolean = false) {
        require(entry.date <= LocalDate.now() && entry.name.isNotBlank() && entry.portion.isNotBlank() && entry.type in foodTypes &&
            entry.nutrients.keys == nutritionFields && entry.nutrients.values.all { it in 0.0..100_000.0 }) {
            "Enter a food, portion, category, and all five nutrient values."
        }
        val previous = state.value.indexOfFirst { it.id == entry.id }
        require(!editing || previous >= 0) { "That food entry is no longer in the log." }
        val next = state.value.toMutableList()
        if (previous >= 0) next[previous] = entry else next.add(entry)
        persist(next)
    }

    @Synchronized
    fun remove(id: String): FoodEntry? {
        val entry = state.value.firstOrNull { it.id == id } ?: return null
        persist(state.value.filterNot { it.id == id })
        return entry
    }

    fun day(date: LocalDate, plan: List<Meal>): JSONObject {
        val logged = state.value.filter { it.date == date }
        return JSONObject().put("date", date.toString()).put("entries", JSONArray(logged.map(FoodEntry::toJson)))
            .put("totals", JSONObject(nutritionFields.associateWith { logged.nutrientTotal(it) }))
            .put("meals", JSONArray(plan.filter { it.date == date.toString() }.map { meal ->
                JSONObject().put("id", meal.id).put("meal", meal.type).put("name", meal.title)
                    .put("servings_made", meal.servingCount).put("base_servings", meal.servings)
                    .put("nutrition_per_serving", JSONObject(meal.nutrientsPerServing()))
                    .put("ingredients", JSONArray(meal.ingredients))
            }))
    }

    @Synchronized
    fun record(args: JSONObject, plan: List<Meal>, today: LocalDate): String {
        val id = args.optString("entry_id")
        val existing = if (id.isBlank()) null else requireNotNull(state.value.firstOrNull { it.id == id }) {
            "That food entry was not found. Check the log for the correct date."
        }
        if (args.optBoolean("remove")) {
            requireNotNull(existing) { "Choose an existing food entry to remove." }
            remove(existing.id)
            return "Removed ${existing.name} from ${existing.date}."
        }
        val date = args.optString("date").takeIf(String::isNotBlank)?.let(LocalDate::parse) ?: existing?.date ?: today
        val mealId = args.optString("meal_id")
        val meal = if (mealId.isBlank()) null else requireNotNull(plan.firstOrNull { it.id == mealId && it.date == date.toString() }) {
            "I couldn't find that meal on $date."
        }
        val entered = args.optJSONObject("nutrition").foodNutrients()
        val multiplier = args.optDouble("portion_multiplier", Double.NaN)
        val portion = args.optString("portion").trim().take(80)
        val name = args.optString("name").trim().take(120)
        val renamed = existing != null && name.isNotBlank() && !name.equals(existing.name, true)
        val portionChanged = existing != null && portion.isNotBlank() && portion != existing.portion
        val (values, estimates) = when {
            meal != null -> {
                val fraction = args.optDouble("batch_fraction", Double.NaN)
                val servings = args.optDouble("meal_servings", Double.NaN)
                val fractionalPortion = args.has("batch_fraction")
                require(if (fractionalPortion) fraction in 0.000001..1.0 && !args.has("meal_servings")
                    else servings in 0.000001..100.0) {
                    "Specify the fraction of the whole meal or the number of servings eaten."
                }
                val consumed = if (fractionalPortion) meal.servingCount * fraction else servings
                val scaled = meal.nutrientsPerServing().mapValues { it.value * consumed }
                val supplied = entered.filterKeys { it !in scaled }
                val missing = nutritionFields - scaled.keys - supplied.keys
                require(missing.isEmpty()) { "Estimate or ask for the missing nutrients for the portion eaten: ${missing.joinToString()}." }
                (scaled + supplied) to (meal.estimatedNutrition +
                    if (args.optBoolean("estimated", true)) supplied.keys else emptySet())
            }
            !multiplier.isNaN() -> {
                require(existing != null && portion.isNotBlank() && multiplier in 0.000001..100.0 && !renamed) {
                    "Specify the new portion for the existing food."
                }
                (existing.nutrients.mapValues { it.value * multiplier } + entered) to
                    ((existing.estimated - entered.keys) + if (args.optBoolean("estimated", true)) entered.keys else emptySet())
            }
            else -> {
                val base = if (renamed || portionChanged) emptyMap() else existing?.nutrients.orEmpty()
                val priorEstimates = if (base.isEmpty()) emptySet() else existing?.estimated.orEmpty()
                (base + entered) to ((priorEstimates - entered.keys) + if (args.optBoolean("estimated", true)) entered.keys else emptySet())
            }
        }
        val type = foodTypes.firstOrNull { it.equals(args.optString("type"), ignoreCase = true) }
            ?: if (meal != null) "Mixed meal" else existing?.type ?: "Other"
        val entry = FoodEntry(date, meal?.title ?: name.ifBlank { existing?.name.orEmpty() },
            portion.ifBlank { existing?.portion.orEmpty() }, type, values, estimates,
            existing?.id ?: UUID.randomUUID().toString())
        save(entry, editing = existing != null)
        return "${if (existing == null) "Logged" else "Updated"} ${entry.portion} of ${entry.name} on $date."
    }

    private fun load(): List<FoodEntry> {
        val stored = runCatching { JSONArray(prefs.getString("entries", "[]")) }.getOrNull()
        return stored.objects().mapNotNull { item ->
            runCatching {
                val values = item.optJSONObject("nutrition").foodNutrients()
                require(values.keys == nutritionFields)
                FoodEntry(LocalDate.parse(item.getString("date")), item.getString("name"), item.getString("portion"),
                    item.getString("type"), values, item.optJSONArray("estimated").toStrings().toSet(), item.getString("id"))
            }.getOrNull()
        }
    }

    private fun persist(next: List<FoodEntry>) {
        prefs.edit().putString("entries", JSONArray(next.map(FoodEntry::toJson)).toString()).apply()
        state.value = next
    }
}

private fun Meal.nutrientsPerServing() = nutritionValues().mapValues { it.value.toDouble() }
