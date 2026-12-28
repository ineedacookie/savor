package com.example.savor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.ceil

private data class Nutrient(val field: String, val label: String, val unit: String, val color: Color)

private val nutrients = listOf(
    Nutrient("calories", "Calories", "kcal", Color(0xFFF5C273)),
    Nutrient("protein", "Protein", "g", Color(0xFFACD28F)),
    Nutrient("carbs", "Carbs", "g", Color(0xFF9BCDE8)),
    Nutrient("fat", "Fat", "g", Color(0xFFECA994)),
    Nutrient("fiber", "Fiber", "g", Color(0xFFD2B1F5))
)

@Composable
internal fun NutritionScreen(
    modifier: Modifier,
    log: FoodLog,
    date: LocalDate,
    familyMembers: List<FamilyMember> = emptyList(),
    onDateChange: (LocalDate) -> Unit
) {
    val entries by log.entries.collectAsState()
    val byDay = remember(entries) { entries.groupBy(FoodEntry::date) }
    val daily = byDay[date].orEmpty()
    val activeTargets = remember(familyMembers, date.year) {
        familyMembers.mapNotNull { member -> member.nutritionTargets(date.year)?.let { member.name to it } }
    }
    var editing by remember { mutableStateOf<FoodEntry?>(null) }
    var adding by remember { mutableStateOf(false) }
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onDateChange(date.minusDays(1)) }) {
                    Icon(Icons.Default.ChevronLeft, "Previous day")
                }
                Text(date.format(DateTimeFormatter.ofPattern("EEE, MMM d, yyyy")),
                    modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = { onDateChange(date.plusDays(1)) }, enabled = date < LocalDate.now()) {
                    Icon(Icons.Default.ChevronRight, "Next day")
                }
                if (date != LocalDate.now()) TextButton(onClick = { onDateChange(LocalDate.now()) }) { Text("Today") }
            }
        }
        item {
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        nutrients.forEach { nutrient ->
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                val amount = foodAmount(daily.nutrientTotal(nutrient.field), daily.any { nutrient.field in it.estimated })
                                Text(nutrient.label, style = MaterialTheme.typography.labelSmall, color = nutrient.color)
                                Text(amount, style = MaterialTheme.typography.titleMedium)
                                Text(nutrient.unit, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    if (activeTargets.isNotEmpty()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        val loggedCalories = daily.nutrientTotal("calories")
                        activeTargets.forEach { (memberName, target) ->
                            val remaining = (target.calories - loggedCalories).toInt()
                            val remText = if (remaining >= 0) "$remaining kcal left" else "${-remaining} kcal over"
                            Text(
                                text = "$memberName target: ${target.compactLabel()} ($remText)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
        item { NutritionChart(date, byDay) }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Food log", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { adding = true }) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Text("Add food")
                }
            }
            if (daily.isEmpty()) Text("No food logged for this day.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val groups = daily.groupBy(FoodEntry::type)
        foodTypes.forEach { type ->
            val group = groups[type].orEmpty()
            if (group.isNotEmpty()) {
                item(key = "type-$type") {
                    Text(type, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                }
                items(group, key = FoodEntry::id) { entry ->
                    ListItem(
                        headlineContent = { Text(entry.name) },
                        supportingContent = {
                            val summary = nutrients.joinToString(" · ") { nutrient ->
                                val value = foodAmount(entry.nutrients.getValue(nutrient.field), nutrient.field in entry.estimated)
                                if (nutrient.field == "calories") "$value kcal" else "$value g ${nutrient.label.lowercase()}"
                            }
                            Text("${entry.portion}\n$summary")
                        },
                        trailingContent = { IconButton(onClick = { editing = entry }) { Icon(Icons.Default.Edit, "Edit ${entry.name}") } }
                    )
                }
            }
        }
    }
    if (adding || editing != null) {
        val original = editing
        FoodEditor(original, date, onDismiss = { adding = false; editing = null },
            onSave = { log.save(it, editing = original != null); onDateChange(it.date); adding = false; editing = null },
            onRemove = { entry -> log.remove(entry.id); editing = null })
    }
}

@Composable
private fun NutritionChart(end: LocalDate, byDay: Map<LocalDate, List<FoodEntry>>) {
    val days = remember(end, byDay) { (8L downTo 0L).map { byDay[end.minusDays(it)] } }
    val grid = MaterialTheme.colorScheme.outlineVariant
    Text("Last 9 days", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
    if (days.none { it != null }) {
        Text("Log food to see your trend.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val calorieMax = chartMax(days.filterNotNull().maxOf { it.nutrientTotal("calories") }, 100.0)
    val gramMax = chartMax(days.filterNotNull().maxOf { day -> nutrients.drop(1).maxOf { day.nutrientTotal(it.field) } }, 10.0)
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("${foodAmount(calorieMax)} kcal", style = MaterialTheme.typography.labelSmall, color = nutrients.first().color)
        Text("${foodAmount(gramMax)} g", style = MaterialTheme.typography.labelSmall)
    }
    val description = days.mapIndexedNotNull { index, day ->
        day?.let {
            "${end.minusDays(8L - index)}: " + nutrients.joinToString { nutrient ->
                "${nutrient.label} ${foodAmount(day.nutrientTotal(nutrient.field))} ${nutrient.unit}"
            }
        }
    }.joinToString(". ")
    Canvas(Modifier.fillMaxWidth().height(116.dp).semantics { contentDescription = description }) {
        val inset = 4.dp.toPx()
        val width = size.width - inset * 2
        val height = size.height - inset * 2
        for (row in 0..2) {
            val y = inset + height * row / 2
            drawLine(grid, Offset(inset, y), Offset(inset + width, y))
        }
        nutrients.forEach { nutrient ->
            val max = if (nutrient.field == "calories") calorieMax else gramMax
            var previous: Offset? = null
            days.forEachIndexed { index, day ->
                val point = day?.let {
                    Offset(inset + width * index / 8, inset + height * (1 - day.nutrientTotal(nutrient.field) / max).toFloat())
                }
                if (point != null) {
                    previous?.let { drawLine(nutrient.color, it, point, 2.dp.toPx()) }
                    drawCircle(nutrient.color, 2.5.dp.toPx(), point)
                }
                previous = point
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        val format = DateTimeFormatter.ofPattern("MMM d")
        listOf(8L, 4L, 0L).forEach { Text(end.minusDays(it).format(format), style = MaterialTheme.typography.labelSmall) }
    }
    Text("Calories use the left scale. Nutrients in grams use the right scale.",
        Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelSmall)
}

private fun chartMax(value: Double, step: Double) = (ceil(value / step) * step).coerceAtLeast(step)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FoodEditor(
    entry: FoodEntry?,
    date: LocalDate,
    onDismiss: () -> Unit,
    onSave: (FoodEntry) -> Unit,
    onRemove: (FoodEntry) -> Unit
) {
    var name by remember { mutableStateOf(entry?.name.orEmpty()) }
    var portion by remember { mutableStateOf(entry?.portion.orEmpty()) }
    var type by remember { mutableStateOf(entry?.type ?: "Other") }
    var dateText by remember { mutableStateOf((entry?.date ?: date).toString()) }
    var fields by remember { mutableStateOf(nutritionFields.associateWith { entry?.nutrients?.get(it)?.toString().orEmpty() }) }
    var showTypes by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    if (confirmRemove && entry != null) {
        AlertDialog(onDismissRequest = { confirmRemove = false },
            title = { Text("Remove ${entry.name}?") },
            confirmButton = { TextButton(onClick = { onRemove(entry) }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } })
        return
    }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(if (entry == null) "Add food" else "Edit food") },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it.take(120) }, label = { Text("Food") }, singleLine = true)
                OutlinedTextField(portion, { portion = it.take(80) }, label = { Text("Portion") }, singleLine = true)
                OutlinedTextField(dateText, { dateText = it.take(10) }, label = { Text("Date (YYYY-MM-DD)") }, singleLine = true)
                ExposedDropdownMenuBox(expanded = showTypes, onExpandedChange = { showTypes = it }) {
                    OutlinedTextField(type, {}, Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable),
                        readOnly = true, label = { Text("Food type") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(showTypes) })
                    ExposedDropdownMenu(expanded = showTypes, onDismissRequest = { showTypes = false }) {
                        foodTypes.forEach { option ->
                            DropdownMenuItem(text = { Text(option) }, onClick = { type = option; showTypes = false })
                        }
                    }
                }
                Text("Nutrition for the portion eaten")
                nutrients.forEach { nutrient ->
                    OutlinedTextField(fields.getValue(nutrient.field), { fields = fields + (nutrient.field to it.take(12)) },
                        label = { Text("${nutrient.label} (${nutrient.unit})") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
                if (entry != null) TextButton(onClick = { confirmRemove = true }) { Text("Remove food") }
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val selectedDate = runCatching { LocalDate.parse(dateText) }.getOrNull()
                val values = fields.mapNotNull { (field, value) ->
                    value.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.0..100_000.0 }?.let { field to it }
                }.toMap()
                if (selectedDate == null || selectedDate > LocalDate.now() || values.keys != nutritionFields) {
                    error = "Enter a valid date and all five nutrient values."
                    return@TextButton
                }
                val next = if (entry == null) FoodEntry(selectedDate, name.trim(), portion.trim(), type, values) else
                    entry.copy(date = selectedDate, name = name.trim(), portion = portion.trim(), type = type, nutrients = values,
                        estimated = entry.estimated.filterTo(mutableSetOf()) { entry.nutrients[it] == values[it] })
                try { onSave(next) } catch (failed: IllegalArgumentException) { error = failed.message.orEmpty() }
            }, enabled = name.isNotBlank() && portion.isNotBlank()) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}
