package com.example.savor

import org.json.JSONArray
import org.json.JSONObject

internal const val importedRecipeNotePrefix = "Imported from "

internal val defaultBookCategories = listOf(
    "Breakfast", "Appetizers", "Soups & Salads", "Mains", "Sides", "Desserts", "Sauces & Basics", "Drinks"
)

internal val defaultNoteSections = listOf(
    "Tips & Tricks", "Foreword", "Conversions & Charts", "Kitchen Notes", "Substitutions"
)

data class RecipeBook(
    val id: Long = 0,
    val title: String,
    val subtitle: String = "",
    val description: String = "",
    val createdAt: Long = 0L
)

data class Recipe(
    val id: Long = 0,
    val title: String,
    val cuisine: String = "Mediterranean",
    val servings: Int = 2,
    val ingredients: List<String> = emptyList(),
    val steps: List<String> = emptyList(),
    val calories: Int = 0,
    val protein: Int = 0,
    val carbs: Int = 0,
    val fat: Int = 0,
    val fiber: Int = 0,
    val rating: Int = 0,
    val note: String = "",
    val estimatedNutrition: Set<String> = emptySet(),
    val reportedZeroNutrition: Set<String> = emptySet(),
    val category: String = "",
    val tags: List<String> = emptyList(),
    val prepTimeMinutes: Int = 0,
    val cookTimeMinutes: Int = 0,
    val tips: String = "",
    val pageNumber: Int? = null,
    val isFavorite: Boolean = false,
    val createdAt: Long = 0L,
    val bookId: Long? = null
) {
    val totalTimeMinutes: Int get() = prepTimeMinutes + cookTimeMinutes

    fun mergeWith(other: Recipe): Recipe {
        val mergedIngredients = (ingredients + other.ingredients.filter { it !in ingredients })
        val mergedSteps = (steps + other.steps.filter { it !in steps })
        val mergedTips = listOf(tips, other.tips).map(String::trim).filter(String::isNotBlank).distinct().joinToString("\n\n")
        val mergedNote = listOf(note, other.note).map(String::trim).filter(String::isNotBlank).distinct().joinToString("\n\n")
        val mergedTags = (tags + other.tags).map(String::trim).filter(String::isNotBlank).distinct()

        val thisNut = nutritionValues()
        val otherNut = other.nutritionValues()
        val reportedFromOther = otherNut.filterKeys { it !in other.estimatedNutrition }
        val estimatedFill = otherNut.filterKeys { it in other.estimatedNutrition && it !in thisNut }

        return copy(
            category = category.ifBlank { other.category },
            cuisine = if (cuisine.isBlank() || cuisine.equals("Other", true)) other.cuisine.ifBlank { cuisine } else cuisine,
            servings = if (servings > 0) servings else other.servings.coerceAtLeast(1),
            ingredients = mergedIngredients,
            steps = mergedSteps,
            tips = mergedTips,
            note = mergedNote,
            tags = mergedTags,
            prepTimeMinutes = if (prepTimeMinutes > 0) prepTimeMinutes else other.prepTimeMinutes,
            cookTimeMinutes = if (cookTimeMinutes > 0) cookTimeMinutes else other.cookTimeMinutes,
            pageNumber = pageNumber ?: other.pageNumber,
            rating = maxOf(rating, other.rating),
            isFavorite = isFavorite || other.isFavorite,
            bookId = bookId ?: other.bookId
        ).withNutrition(reportedFromOther, estimated = false)
            .withNutrition(estimatedFill, estimated = true)
    }
}

data class BookNote(
    val id: Long = 0,
    val title: String,
    val section: String = "Tips & Tricks",
    val content: String,
    val pageNumber: Int? = null,
    val tags: List<String> = emptyList(),
    val isPinned: Boolean = false,
    val updatedAt: Long = 0L,
    val bookId: Long? = null
) {
    fun mergeWith(other: BookNote): BookNote {
        val mergedContent = listOf(content, other.content)
            .map(String::trim)
            .filter(String::isNotBlank)
            .distinct()
            .joinToString("\n\n")
        val mergedTags = (tags + other.tags).map(String::trim).filter(String::isNotBlank).distinct()
        return copy(
            section = section.ifBlank { other.section },
            content = mergedContent,
            pageNumber = pageNumber ?: other.pageNumber,
            tags = mergedTags,
            isPinned = isPinned || other.isPinned,
            bookId = bookId ?: other.bookId,
            updatedAt = System.currentTimeMillis()
        )
    }
}

internal val allMealTypes = listOf("Breakfast", "Lunch", "Dinner", "Snack")
internal fun mealOrder(type: String): Int = when (type) {
    "Breakfast" -> 0
    "Lunch" -> 1
    "Dinner" -> 2
    else -> 3
}

data class Meal(
    val id: String,
    val date: String,
    val type: String,
    val title: String,
    val summary: String,
    val ingredients: List<String>,
    val steps: List<String>,
    val calories: Int,
    val protein: Int,
    val carbs: Int,
    val fat: Int,
    val fiber: Int,
    val recipeId: Long? = null,
    val checkedIngredients: Set<Int> = emptySet(),
    val checkedSteps: Set<Int> = emptySet(),
    val notes: String = "",
    val servings: Int = 2,
    val servingOverride: Int? = null,
    val estimatedNutrition: Set<String> = emptySet(),
    val reportedZeroNutrition: Set<String> = emptySet(),
    val servingSize: String = "",
    val locked: Boolean = false
) {
    val servingCount: Int get() = servingOverride ?: servings

    fun toJson() = JSONObject().apply {
        put("id", id); put("date", date); put("type", type); put("title", title)
        put("summary", summary); put("ingredients", JSONArray(ingredients)); put("steps", JSONArray(steps))
        put("calories", calories); put("protein", protein); put("carbs", carbs); put("fat", fat); put("fiber", fiber)
        put("estimatedNutrition", JSONArray(estimatedNutrition.toList()))
        put("reportedZeroNutrition", JSONArray(reportedZeroNutrition.toList()))
        put("recipeId", recipeId ?: JSONObject.NULL)
        put("checkedIngredients", JSONArray(checkedIngredients.toList()))
        put("checkedSteps", JSONArray(checkedSteps.toList()))
        put("notes", notes)
        put("servings", servings)
        put("servingOverride", servingOverride)
        if (servingSize.isNotBlank()) put("servingSize", servingSize)
        if (locked) put("locked", true)
    }

    companion object {
        fun fromJson(json: JSONObject) = Meal(
            id = json.optString("id"), date = json.optString("date"), type = json.optString("type"),
            title = json.optString("title"), summary = json.optString("summary"),
            ingredients = json.optJSONArray("ingredients").toStrings(), steps = json.optJSONArray("steps").toStrings(),
            calories = json.optInt("calories"), protein = json.optInt("protein"), carbs = json.optInt("carbs"),
            fat = json.optInt("fat"), fiber = json.optInt("fiber"),
            recipeId = json.optLong("recipeId").takeIf { it > 0 },
            checkedIngredients = json.optJSONArray("checkedIngredients").toInts().toSet(),
            checkedSteps = json.optJSONArray("checkedSteps").toInts().toSet(), notes = json.optString("notes"),
            servings = json.optInt("servings", 2).coerceAtLeast(1),
            servingOverride = json.optInt("servingOverride").takeIf { it > 0 },
            estimatedNutrition = json.optJSONArray("estimatedNutrition").toStrings().toSet(),
            reportedZeroNutrition = json.optJSONArray("reportedZeroNutrition").toStrings().toSet(),
            servingSize = json.optString("servingSize").trim(),
            locked = json.optBoolean("locked", false)
        )
    }
}

data class ChatMessage(
    val role: String,
    val text: String,
    val photoAttached: Boolean = false,
    val attachments: List<String> = emptyList()
)

fun Recipe.asMeal(id: String, date: String = "", type: String = "", servingCount: Int = servings) = Meal(
    id, date, type, title, "Saved recipe", ingredients, steps, calories, protein, carbs, fat, fiber,
    recipeId = this.id,
    notes = note.lineSequence().filterNot { it.startsWith(importedRecipeNotePrefix) }.joinToString("\n").trim(),
    servings = servings,
    servingOverride = servingCount.takeIf { it != servings },
    estimatedNutrition = estimatedNutrition,
    reportedZeroNutrition = reportedZeroNutrition,
    servingSize = if (servings > 1) "1/$servings of recipe" else "1 serving"
)

fun JSONArray?.toStrings(): List<String> = this?.let { array ->
    (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }
} ?: emptyList()

fun JSONArray?.toInts(): List<Int> = this?.let { array ->
    (0 until array.length()).map { array.optInt(it) }
} ?: emptyList()
