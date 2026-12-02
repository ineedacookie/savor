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
internal fun RecipeFilterControls(filters: RecipeFilters, onChange: (RecipeFilters) -> Unit) {
    var menuOpen by remember { mutableStateOf(false) }
    var editingMetric by remember { mutableStateOf<RecipeMetric?>(null) }
    var editingSort by remember { mutableStateOf(false) }
    Column {
        Box {
            OutlinedButton(onClick = { menuOpen = true }) { Text("Add filters") }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                RecipeMetric.entries.forEach { metric ->
                    DropdownMenuItem(text = { Text(metric.label) }, onClick = {
                        menuOpen = false
                        editingMetric = metric
                    })
                }
                DropdownMenuItem(text = { Text("Sort by") }, onClick = {
                    menuOpen = false
                    editingSort = true
                })
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Sort by") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box {
                    OutlinedButton(onClick = { fieldsOpen = true }) { Text(sort.metric?.label ?: "Name") }
                    DropdownMenu(expanded = fieldsOpen, onDismissRequest = { fieldsOpen = false }) {
                        (listOf(null) + RecipeMetric.entries).forEach { metric ->
                            DropdownMenuItem(text = { Text(metric?.label ?: "Name") }, onClick = {
                                sort = sort.copy(metric = metric)
                                fieldsOpen = false
                            })
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !sort.descending, onClick = { sort = sort.copy(descending = false) },
                        label = { Text(if (sort.metric == null) "A–Z" else "Low to high") })
                    FilterChip(selected = sort.descending, onClick = { sort = sort.copy(descending = true) },
                        label = { Text(if (sort.metric == null) "Z–A" else "High to low") })
                }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(sort) }) { Text("Apply") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}
