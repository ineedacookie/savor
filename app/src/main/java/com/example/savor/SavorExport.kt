package com.example.savor

import org.json.JSONArray
import org.json.JSONObject

internal fun savorExport(recipes: List<Recipe>, plan: List<Meal>, shopping: ShoppingListSnapshot): String {
    val recipeData = recipes.map { recipe ->
        JSONObject()
            .put("id", recipe.id)
            .put("title", recipe.title)
            .put("cuisine", recipe.cuisine)
            .put("servings", recipe.servings)
            .put("ingredients", JSONArray(recipe.ingredients))
            .put("steps", JSONArray(recipe.steps))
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
    return JSONObject()
        .put("version", 1)
        .put("recipes", JSONArray(recipeData))
        .put("meals", JSONArray(plan.map(Meal::toJson)))
        .put("shoppingList", JSONObject(shopping.toJson()))
        .toString(2)
}
