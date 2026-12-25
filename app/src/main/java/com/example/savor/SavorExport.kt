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
