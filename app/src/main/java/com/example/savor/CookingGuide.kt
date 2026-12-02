package com.example.savor

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.AlarmClock
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddShoppingCart
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException

data class CookingStep(val instruction: String, val ingredients: List<String>)
data class CookingChatContext(
    val meal: Meal,
    val stepIndex: Int? = null,
    val currentInstruction: String? = null,
    val currentAmounts: List<String>? = null
) {
    val label: String get() = stepIndex?.let { "Step ${it + 1} · ${meal.title}" } ?: meal.title

    fun reference(): String = buildString {
        appendLine("Recipe: ${meal.title} (${meal.servings} base servings, cooking ${meal.servingCount})")
        stepIndex?.let { appendLine("Current step ${it + 1}: $currentInstruction") }
        val nutrition = meal.nutritionValues().map { (field, value) ->
            "$field: ${meal.estimatedNutrition.nutritionAmount(field, value)}"
        }
        if (nutrition.isNotEmpty()) appendLine("Nutrition per serving in kcal or grams: ${nutrition.joinToString()}")
        currentAmounts?.takeIf { it.isNotEmpty() }?.let { appendLine("Amounts for the current step: ${it.joinToString()}") }
        appendLine("Ingredients for ${meal.servings} base servings:")
        meal.ingredients.forEach { appendLine(it) }
        appendLine("Recipe steps in order:")
        meal.steps.forEachIndexed { index, instruction ->
            val progress = when {
                index in meal.checkedSteps -> " (completed)"
                index == stepIndex -> " (current, may be in progress)"
                else -> ""
            }
            appendLine("${index + 1}$progress. $instruction")
        }
    }
}

@Composable
fun CookingGuide(
    modifier: Modifier,
    meal: Meal,
    hasApiKey: Boolean,
    canAsk: Boolean,
    index: Int,
    onIndexChange: (Int) -> Unit,
    onAddIngredient: (String) -> Unit,
    onAsk: (String, List<String>?) -> Unit,
    loadGuide: suspend (Meal) -> List<CookingStep>,
    onStepDone: (Int) -> Unit,
    onFinish: () -> Unit
) {
    var showIngredients by remember { mutableStateOf(false) }
    var guide by remember { mutableStateOf<List<CookingStep>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(hasApiKey, attempt) {
        if (!hasApiKey) return@LaunchedEffect
        failed = false
        loading = true
        try {
            guide = loadGuide(meal)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }
    val step = guide?.getOrNull(index)
    val scroll = rememberScrollState()
    LaunchedEffect(index) { scroll.scrollTo(0) }

    Column(modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(meal.title, style = MaterialTheme.typography.titleLarge)
            Text("Step ${index + 1} of ${meal.steps.size} · ${meal.servingCount} servings",
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(step?.instruction ?: meal.steps[index], style = MaterialTheme.typography.headlineSmall)
            step?.ingredients?.takeIf { it.isNotEmpty() }?.let { amounts ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("For this step", style = MaterialTheme.typography.labelLarge)
                    amounts.forEach { ShoppingIngredient(it, onAddIngredient) }
                }
            }
            when {
                loading -> Text("Loading step amounts…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                !hasApiKey -> Text("Add a Gemini key in Settings for step amounts.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                failed -> TextButton(onClick = { attempt++ }) { Text("Retry step amounts") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { showIngredients = true }) { Text("All ingredients") }
                CookingTimer(meal.title)
                IconButton(enabled = canAsk, onClick = { onAsk(step?.instruction ?: meal.steps[index], step?.ingredients) }) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = "Ask Gemini about this step")
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { onIndexChange(index - 1) }, enabled = index > 0) { Text("Previous") }
            Button(onClick = {
                onStepDone(index)
                if (index == meal.steps.lastIndex) onFinish() else onIndexChange(index + 1)
            }) { Text(if (index == meal.steps.lastIndex) "Finish" else "Next") }
        }
    }
    if (showIngredients) {
        AlertDialog(
            onDismissRequest = { showIngredients = false },
            title = { Text("Ingredients") },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    meal.ingredients.forEach { ShoppingIngredient(it.scaleIngredient(meal.servings, meal.servingCount), onAddIngredient) }
                }
            },
            confirmButton = { TextButton(onClick = { showIngredients = false }) { Text("Done") } }
        )
    }
}

@Composable
private fun ShoppingIngredient(amount: String, onAdd: (String) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(amount, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        AddIngredientButton(amount) { onAdd(amount) }
    }
}

@Composable
fun AddIngredientButton(ingredient: String, onAdd: () -> Unit) {
    IconButton(onClick = onAdd) {
        Icon(Icons.Default.AddShoppingCart, contentDescription = "Add $ingredient to shopping list", modifier = Modifier.size(18.dp))
    }
}

@Composable
fun CookingTimer(title: String) {
    val context = LocalContext.current
    TextButton(onClick = {
        try {
            context.startActivity(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_MESSAGE, title))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "No Clock app is available.", Toast.LENGTH_SHORT).show()
        }
    }) {
        Icon(Icons.Default.Timer, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("Timer")
    }
}
