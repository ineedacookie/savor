package com.example.savor

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RecipeFilterControls(
    filters: RecipeFilters,
    availableCategories: List<String> = emptyList(),
    availableTags: List<String> = emptyList(),
    onChange: (RecipeFilters) -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    var editingMetric by remember { mutableStateOf<RecipeMetric?>(null) }
    var editingSort by remember { mutableStateOf(false) }
    var editingCategory by remember { mutableStateOf(false) }
    var editingTag by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box {
                OutlinedButton(onClick = { menuOpen = true }) { Text("Filter / Sort") }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("Sort by") }, onClick = {
                        menuOpen = false
                        editingSort = true
                    })
                    if (availableCategories.isNotEmpty()) {
                        DropdownMenuItem(text = { Text("Chapter / Category") }, onClick = {
                            menuOpen = false
                            editingCategory = true
                        })
                    }
                    if (availableTags.isNotEmpty()) {
                        DropdownMenuItem(text = { Text("Tag") }, onClick = {
                            menuOpen = false
                            editingTag = true
                        })
                    }
                    HorizontalDivider()
                    RecipeMetric.entries.forEach { metric ->
                        DropdownMenuItem(text = { Text(metric.label) }, onClick = {
                            menuOpen = false
                            editingMetric = metric
                        })
                    }
                }
            }
            FilterChip(
                selected = filters.favoritesOnly,
                onClick = { onChange(filters.copy(favoritesOnly = !filters.favoritesOnly)) },
                label = { Text("Favorites") }
            )
            filters.category?.let { cat ->
                RemovableFilterTag("Chapter: $cat") { onChange(filters.copy(category = null)) }
            }
            filters.tag?.let { tag ->
                RemovableFilterTag("#$tag") { onChange(filters.copy(tag = null)) }
            }
            RecipeMetric.entries.forEach { metric ->
                filters.ranges[metric]?.let { range ->
                    RemovableFilterTag(range.label(metric)) { onChange(filters.copy(ranges = filters.ranges - metric)) }
                }
            }
            filters.sort?.let { sort ->
                RemovableFilterTag("Sort: ${sort.label}") { onChange(filters.copy(sort = null)) }
            }
        }
    }
    editingMetric?.let { metric ->
        RecipeRangeDialog(metric, filters.ranges[metric], onDismiss = { editingMetric = null }) { range ->
            onChange(filters.copy(ranges = filters.ranges + (metric to range)))
            editingMetric = null
        }
    }
    if (editingSort) RecipeSortDialog(filters.sort ?: RecipeSort(), onDismiss = { editingSort = false }) { sort ->
        onChange(filters.copy(sort = sort))
        editingSort = false
    }
    if (editingCategory) {
        AlertDialog(
            onDismissRequest = { editingCategory = false },
            title = { Text("Filter by chapter") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    availableCategories.forEach { cat ->
                        TextButton(onClick = {
                            onChange(filters.copy(category = cat))
                            editingCategory = false
                        }, modifier = Modifier.fillMaxWidth()) { Text(cat) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { editingCategory = false }) { Text("Close") } }
        )
    }
    if (editingTag) {
        AlertDialog(
            onDismissRequest = { editingTag = false },
            title = { Text("Filter by tag") },
            text = {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    availableTags.forEach { tag ->
                        FilterChip(
                            selected = filters.tag == tag,
                            onClick = {
                                onChange(filters.copy(tag = tag))
                                editingTag = false
                            },
                            label = { Text("#$tag") }
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { editingTag = false }) { Text("Close") } }
        )
    }
}

@Composable
private fun RemovableFilterTag(label: String, onRemove: () -> Unit) {
    InputChip(selected = true, onClick = onRemove, label = { Text(label) },
        trailingIcon = { Icon(Icons.Default.Close, contentDescription = "Remove $label", modifier = Modifier.size(16.dp)) })
}

@Composable
private fun RecipeRangeDialog(metric: RecipeMetric, range: RecipeRange?, onDismiss: () -> Unit, onApply: (RecipeRange) -> Unit) {
    var minimumText by remember(metric) { mutableStateOf(range?.minimum?.toString().orEmpty()) }
    var maximumText by remember(metric) { mutableStateOf(range?.maximum?.toString().orEmpty()) }
    val minimum = minimumText.trim().toIntOrNull()
    val maximum = maximumText.trim().toIntOrNull()
    val invalidValue = (minimumText.isNotEmpty() && (minimum == null || !metric.accepts(minimum))) ||
        (maximumText.isNotEmpty() && (maximum == null || !metric.accepts(maximum)))
    val reversed = minimum != null && maximum != null && minimum > maximum
    val error = when {
        invalidValue && metric == RecipeMetric.RATING -> "Enter a rating from 1 to 5."
        invalidValue -> "Enter a nonnegative whole number."
        reversed -> "The minimum must be at most the maximum."
        else -> null
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(metric.label) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(minimumText, { minimumText = it },
                    label = { Text("Minimum (${metric.unit})") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(maximumText, { maximumText = it },
                    label = { Text("Maximum (${metric.unit})") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = error == null && (minimum != null || maximum != null),
                onClick = { onApply(RecipeRange(minimum, maximum)) }) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
private fun RecipeSortDialog(initial: RecipeSort, onDismiss: () -> Unit, onApply: (RecipeSort) -> Unit) {
    var sort by remember { mutableStateOf(initial) }
    var fieldsOpen by remember { mutableStateOf(false) }
    val currentLabel = sort.metric?.label ?: sort.field.label
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Sort by") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box {
                    OutlinedButton(onClick = { fieldsOpen = true }) { Text(currentLabel) }
                    DropdownMenu(expanded = fieldsOpen, onDismissRequest = { fieldsOpen = false }) {
                        RecipeSortField.entries.forEach { field ->
                            DropdownMenuItem(text = { Text(field.label) }, onClick = {
                                sort = sort.copy(field = field, metric = null)
                                fieldsOpen = false
                            })
                        }
                        HorizontalDivider()
                        RecipeMetric.entries.forEach { metric ->
                            DropdownMenuItem(text = { Text(metric.label) }, onClick = {
                                sort = sort.copy(metric = metric)
                                fieldsOpen = false
                            })
                        }
                    }
                }
                if (sort.metric != null || sort.field != RecipeSortField.FAVORITES) {
                    val ascLabel = when {
                        sort.metric != null -> "Low to high"
                        sort.field == RecipeSortField.NAME || sort.field == RecipeSortField.CATEGORY -> "A–Z"
                        sort.field == RecipeSortField.RECENT -> "Newest first"
                        else -> "Low to high"
                    }
                    val descLabel = when {
                        sort.metric != null -> "High to low"
                        sort.field == RecipeSortField.NAME || sort.field == RecipeSortField.CATEGORY -> "Z–A"
                        sort.field == RecipeSortField.RECENT -> "Oldest first"
                        else -> "High to low"
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !sort.descending, onClick = { sort = sort.copy(descending = false) },
                            label = { Text(ascLabel) })
                        FilterChip(selected = sort.descending, onClick = { sort = sort.copy(descending = true) },
                            label = { Text(descLabel) })
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(sort) }) { Text("Apply") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}
