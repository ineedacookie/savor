package com.example.savor

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun RecipeFixDialog(recipe: Recipe, onDismiss: () -> Unit, onSave: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Review recipe changes") },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(recipe.title, fontWeight = FontWeight.SemiBold)
                Text("Ingredients · ${recipe.servings} servings", fontWeight = FontWeight.Medium)
                recipe.ingredients.forEach { Text("• $it") }
                Text("Method", fontWeight = FontWeight.Medium)
                recipe.steps.forEachIndexed { index, step -> Text("${index + 1}. $step") }
                Text("Nutrition per serving", fontWeight = FontWeight.Medium)
                val nutrition = recipe.nutritionValues()
                Text(nutrition.entries.joinToString(" · ") { (field, value) ->
                    val amount = recipe.estimatedNutrition.nutritionAmount(field, value)
                    if (field == "calories") "$amount kcal" else "$amount g $field"
                })
            }
        },
        confirmButton = { TextButton(onClick = onSave) { Text("Save changes") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun RecipeEditor(recipe: Recipe?, onSave: (Recipe) -> Unit, onDelete: (Recipe) -> Unit, onDismiss: () -> Unit) {
    var title by remember(recipe?.id) { mutableStateOf(recipe?.title.orEmpty()) }
    var cuisine by remember(recipe?.id) { mutableStateOf(recipe?.cuisine ?: "") }
    var servings by remember(recipe?.id) { mutableStateOf((recipe?.servings ?: 2).toString()) }
    var ingredients by remember(recipe?.id) { mutableStateOf(recipe?.ingredients?.joinToString("\n").orEmpty()) }
    var steps by remember(recipe?.id) { mutableStateOf(recipe?.steps?.joinToString("\n").orEmpty()) }
    var showNutrition by remember(recipe?.id) { mutableStateOf(false) }
    val originalNutrition = recipe?.nutritionValues().orEmpty()
    val estimated = recipe?.estimatedNutrition.orEmpty()
    fun initialAmount(field: String) = originalNutrition[field]?.toString().orEmpty()
    fun label(field: String, text: String, amount: String) =
        if (field in estimated && amount.toIntOrNull() == originalNutrition[field]) "$text · ≈ estimated" else text
    var calories by remember(recipe?.id) { mutableStateOf(initialAmount("calories")) }
    var protein by remember(recipe?.id) { mutableStateOf(initialAmount("protein")) }
    var carbs by remember(recipe?.id) { mutableStateOf(initialAmount("carbs")) }
    var fat by remember(recipe?.id) { mutableStateOf(initialAmount("fat")) }
    var fiber by remember(recipe?.id) { mutableStateOf(initialAmount("fiber")) }
    var confirmDelete by remember(recipe?.id) { mutableStateOf(false) }
    var excludedFoodError by remember(recipe?.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(if (recipe == null) "Add recipe" else "Edit recipe", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(title, { title = it }, label = { Text("Name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(cuisine, { cuisine = it }, label = { Text("Cuisine") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(servings, { servings = it.filter(Char::isDigit) }, label = { Text("Servings") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(ingredients, { ingredients = it }, label = { Text("Ingredients (one per line)") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
        OutlinedTextField(steps, { steps = it }, label = { Text("Method (one step per line)") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
        TextButton(onClick = { showNutrition = !showNutrition }) { Text(if (showNutrition) "Hide nutrition" else "Add nutrition (optional)") }
        if (showNutrition) {
            OutlinedTextField(calories, { calories = it.filter(Char::isDigit) }, label = { Text(label("calories", "Calories (kcal)", calories)) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(protein, { protein = it.filter(Char::isDigit) }, label = { Text(label("protein", "Protein (g)", protein)) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(carbs, { carbs = it.filter(Char::isDigit) }, label = { Text(label("carbs", "Carbohydrates (g)", carbs)) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(fat, { fat = it.filter(Char::isDigit) }, label = { Text(label("fat", "Fat (g)", fat)) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(fiber, { fiber = it.filter(Char::isDigit) }, label = { Text(label("fiber", "Fiber (g)", fiber)) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        }
        if (excludedFoodError) Text("This collection excludes fish and mushrooms. Remove them before saving.", color = MaterialTheme.colorScheme.error)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onDismiss) { Text("Cancel") }
            Button(onClick = {
                val cleanIngredients = ingredients.lines().map(String::trim).filter(String::isNotEmpty)
                val cleanSteps = steps.lines().map(String::trim).filter(String::isNotEmpty)
                if (containsExcludedFoods(title, cuisine, *cleanIngredients.toTypedArray(), *cleanSteps.toTypedArray())) {
                    excludedFoodError = true
                    return@Button
                }
                excludedFoodError = false
                val entered = mapOf("calories" to calories, "protein" to protein, "carbs" to carbs, "fat" to fat, "fiber" to fiber)
                    .mapNotNull { (field, text) -> text.toIntOrNull()?.let { field to it } }.toMap()
                val keptEstimates = estimated.filterTo(mutableSetOf()) { field -> entered[field] == originalNutrition[field] }
                onSave(Recipe(id = recipe?.id ?: 0, title = title.trim(), cuisine = cuisine.trim().ifBlank { "Other" },
                    servings = servings.toIntOrNull()?.coerceAtLeast(1) ?: 1, ingredients = cleanIngredients,
                    steps = cleanSteps, rating = recipe?.rating ?: 0, note = recipe?.note.orEmpty())
                    .withNutrition(entered - keptEstimates)
                    .withNutrition(entered.filterKeys { it in keptEstimates }, estimated = true))
            }, enabled = title.isNotBlank()) { Text("Save") }
            if (recipe != null) TextButton(onClick = { confirmDelete = true }) { Text("Delete") }
        }
    }
    if (confirmDelete && recipe != null) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete recipe?") },
        text = { Text("${recipe.title} will be removed from your collection.") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete(recipe) }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
    )
}
