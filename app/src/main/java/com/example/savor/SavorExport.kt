package com.example.savor

import org.json.JSONArray
import org.json.JSONObject

internal fun savorExport(
    recipes: List<Recipe>,
    plan: List<Meal>,
    shopping: ShoppingListSnapshot,
    bookNotes: List<BookNote> = emptyList(),
    recipeBooks: List<RecipeBook> = emptyList()
): String {
    val bookData = recipeBooks.map { book ->
        JSONObject()
            .put("id", book.id)
            .put("title", book.title)
            .put("subtitle", book.subtitle)
            .put("description", book.description)
    }
    val recipeData = recipes.map { recipe ->
        JSONObject()
            .put("id", recipe.id)
            .put("bookId", recipe.bookId ?: JSONObject.NULL)
            .put("title", recipe.title)
            .put("category", recipe.category)
            .put("cuisine", recipe.cuisine)
            .put("servings", recipe.servings)
            .put("prepTimeMinutes", recipe.prepTimeMinutes)
            .put("cookTimeMinutes", recipe.cookTimeMinutes)
            .put("pageNumber", recipe.pageNumber ?: JSONObject.NULL)
            .put("isFavorite", recipe.isFavorite)
            .put("tags", JSONArray(recipe.tags))
            .put("ingredients", JSONArray(recipe.ingredients))
            .put("steps", JSONArray(recipe.steps))
            .put("tips", recipe.tips)
            .put("calories", recipe.calories)
            .put("protein", recipe.protein)
            .put("carbs", recipe.carbs)
            .put("fat", recipe.fat)
            .put("fiber", recipe.fiber)
            .put("estimatedNutrition", JSONArray(recipe.estimatedNutrition.toList()))
            .put("reportedZeroNutrition", JSONArray(recipe.reportedZeroNutrition.toList()))
            .put("rating", recipe.rating)
            .put("note", recipe.note)
    }
    val noteData = bookNotes.map { note ->
        JSONObject()
            .put("id", note.id)
            .put("bookId", note.bookId ?: JSONObject.NULL)
            .put("title", note.title)
            .put("section", note.section)
            .put("content", note.content)
            .put("pageNumber", note.pageNumber ?: JSONObject.NULL)
            .put("tags", JSONArray(note.tags))
            .put("isPinned", note.isPinned)
    }
    return JSONObject()
        .put("version", 3)
        .put("recipeBooks", JSONArray(bookData))
        .put("recipes", JSONArray(recipeData))
        .put("bookNotes", JSONArray(noteData))
        .put("meals", JSONArray(plan.map(Meal::toJson)))
        .put("shoppingList", JSONObject(shopping.toJson()))
        .toString(2)
}

internal data class SavorImportResult(
    val addedBooks: Int,
    val addedRecipes: Int,
    val skippedRecipes: Int,
    val addedNotes: Int,
    val skippedNotes: Int,
    val mergedPlan: List<Meal>,
    val addedMeals: Int,
    val updatedShopping: ShoppingListSnapshot?
) {
    fun summaryMessage(): String {
        val parts = buildList {
            if (addedBooks > 0) add("$addedBooks book(s)")
            if (addedRecipes > 0) add("$addedRecipes recipe(s)")
            if (addedNotes > 0) add("$addedNotes note(s)")
            if (addedMeals > 0) add("$addedMeals meal(s)")
            if (updatedShopping != null) add("shopping list")
        }
        val skipped = skippedRecipes + skippedNotes
        return if (parts.isEmpty()) {
            if (skipped > 0) "Everything in that backup is already saved ($skipped existing item(s) skipped)."
            else "No recipes, notes, or plans found in that file."
        } else {
            val base = "Imported ${parts.joinToString(", ")}."
            if (skipped > 0) "$base ($skipped existing item(s) skipped.)" else base
        }
    }
}

internal fun savorImport(
    rawJson: String,
    database: RecipeDatabase,
    currentPlan: List<Meal>,
    currentShopping: ShoppingListSnapshot
): SavorImportResult {
    val root = JSONObject(rawJson)

    // 1. Recipe Books (v3+)
    val existingBooks = database.allBooks().toMutableList()
    val bookIdMap = mutableMapOf<Long, Long>()
    var addedBooks = 0
    val booksArray = root.optJSONArray("recipeBooks")
    if (booksArray != null) {
        for (i in 0 until booksArray.length()) {
            val obj = booksArray.optJSONObject(i) ?: continue
            val oldId = obj.optLong("id", 0L)
            val title = obj.optString("title").trim()
            if (title.isBlank()) continue
            val match = existingBooks.firstOrNull { it.title.equals(title, ignoreCase = true) }
            val newId = if (match != null) {
                match.id
            } else {
                val created = RecipeBook(
                    title = title,
                    subtitle = obj.optString("subtitle").trim(),
                    description = obj.optString("description").trim()
                )
                val id = database.saveBook(created)
                if (id > 0) {
                    existingBooks += created.copy(id = id)
                    addedBooks++
                }
                id
            }
            if (oldId > 0 && newId > 0) bookIdMap[oldId] = newId
        }
    }

    // 2. Recipes (v1/v2/v3)
    val parsedRecipes = mutableListOf<Recipe>()
    val recipesArray = root.optJSONArray("recipes")
    if (recipesArray != null) {
        for (i in 0 until recipesArray.length()) {
            val obj = recipesArray.optJSONObject(i) ?: continue
            val title = obj.optString("title").trim()
            if (title.isBlank()) continue
            val oldBookId = if (obj.has("bookId") && !obj.isNull("bookId")) obj.optLong("bookId", -1L).takeIf { it > 0 } else null
            val pageNum = if (obj.has("pageNumber") && !obj.isNull("pageNumber")) obj.optInt("pageNumber", -1).takeIf { it > 0 } else null
            parsedRecipes += Recipe(
                title = title,
                cuisine = obj.optString("cuisine", "Mediterranean").trim().ifBlank { "Other" },
                servings = obj.optInt("servings", 2).coerceAtLeast(1),
                ingredients = obj.optJSONArray("ingredients").toStrings(),
                steps = obj.optJSONArray("steps").toStrings(),
                calories = obj.optInt("calories", 0).coerceAtLeast(0),
                protein = obj.optInt("protein", 0).coerceAtLeast(0),
                carbs = obj.optInt("carbs", 0).coerceAtLeast(0),
                fat = obj.optInt("fat", 0).coerceAtLeast(0),
                fiber = obj.optInt("fiber", 0).coerceAtLeast(0),
                rating = obj.optInt("rating", 0).coerceIn(0, 5),
                note = obj.optString("note").trim(),
                estimatedNutrition = obj.optJSONArray("estimatedNutrition").toStrings().toSet(),
                reportedZeroNutrition = obj.optJSONArray("reportedZeroNutrition").toStrings().toSet(),
                category = obj.optString("category").trim(),
                tags = obj.optJSONArray("tags").toStrings().distinct(),
                prepTimeMinutes = obj.optInt("prepTimeMinutes", 0).coerceAtLeast(0),
                cookTimeMinutes = obj.optInt("cookTimeMinutes", 0).coerceAtLeast(0),
                tips = obj.optString("tips").trim(),
                pageNumber = pageNum,
                isFavorite = obj.optBoolean("isFavorite", false),
                createdAt = System.currentTimeMillis(),
                bookId = oldBookId?.let { bookIdMap[it] }
            )
        }
    }
    val (addedRecipeList, existingRecipeTitles) = database.saveImported(parsedRecipes)

    // 3. Book Notes (v2/v3)
    val existingNotes = database.allNotes().toMutableList()
    var addedNotes = 0
    var skippedNotes = 0
    val notesArray = root.optJSONArray("bookNotes")
    if (notesArray != null) {
        for (i in 0 until notesArray.length()) {
            val obj = notesArray.optJSONObject(i) ?: continue
            val title = obj.optString("title").trim()
            val content = obj.optString("content").trim()
            val section = obj.optString("section", "Tips & Tricks").trim().ifBlank { "Tips & Tricks" }
            if (title.isBlank() || content.isBlank()) continue
            val duplicate = existingNotes.any {
                it.title.equals(title, ignoreCase = true) && it.section.equals(section, ignoreCase = true)
            }
            if (duplicate) {
                skippedNotes++
            } else {
                val oldBookId = if (obj.has("bookId") && !obj.isNull("bookId")) obj.optLong("bookId", -1L).takeIf { it > 0 } else null
                val pageNum = if (obj.has("pageNumber") && !obj.isNull("pageNumber")) obj.optInt("pageNumber", -1).takeIf { it > 0 } else null
                val note = BookNote(
                    title = title,
                    section = section,
                    content = content,
                    pageNumber = pageNum,
                    tags = obj.optJSONArray("tags").toStrings().distinct(),
                    isPinned = obj.optBoolean("isPinned", false),
                    bookId = oldBookId?.let { bookIdMap[it] }
                )
                val id = database.saveNote(note)
                if (id > 0) {
                    existingNotes += note.copy(id = id)
                    addedNotes++
                }
            }
        }
    }

    // 4. Meals (append slots not already planned)
    val allSavedRecipesByTitle = database.all().associateBy { it.title.trim().lowercase() }
    val existingMealIds = currentPlan.map { it.id }.toMutableSet()
    val newMeals = mutableListOf<Meal>()
    val mealsArray = root.optJSONArray("meals")
    if (mealsArray != null) {
        for (i in 0 until mealsArray.length()) {
            val obj = mealsArray.optJSONObject(i) ?: continue
            val meal = Meal.fromJson(obj)
            if (meal.id.isBlank() || meal.title.isBlank() || meal.id in existingMealIds) continue
            val remappedRecipeId = allSavedRecipesByTitle[meal.title.trim().lowercase()]?.id ?: meal.recipeId
            newMeals += meal.copy(recipeId = remappedRecipeId)
            existingMealIds += meal.id
        }
    }
    val mergedPlan = if (newMeals.isEmpty()) currentPlan else currentPlan + newMeals

    // 5. Shopping List (restore if current shopping list is empty)
    val importedShopping = if (currentShopping.text.isBlank()) {
        root.optJSONObject("shoppingList")?.toString()?.let {
            runCatching { ShoppingListSnapshot.fromJson(it) }.getOrNull()
        }?.takeIf { it.text.isNotBlank() }
    } else null

    return SavorImportResult(
        addedBooks = addedBooks,
        addedRecipes = addedRecipeList.size,
        skippedRecipes = existingRecipeTitles.size,
        addedNotes = addedNotes,
        skippedNotes = skippedNotes,
        mergedPlan = mergedPlan,
        addedMeals = newMeals.size,
        updatedShopping = importedShopping
    )
}
