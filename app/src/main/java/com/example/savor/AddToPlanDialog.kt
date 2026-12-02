package com.example.savor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddToPlanDialog(recipe: Recipe, plan: List<Meal>, initialDate: LocalDate, onDismiss: () -> Unit,
                    onAdd: (LocalDate, String) -> Unit) {
    var date by remember { mutableStateOf(initialDate) }
    var type by remember { mutableStateOf("Dinner") }
    var pickingDate by remember { mutableStateOf(false) }
    val existing = plan.firstOrNull { it.id == "$date-$type" }
    if (pickingDate) {
        val picker = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                TextButton(enabled = picker.selectedDateMillis != null, onClick = {
                    picker.selectedDateMillis?.let { date = Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC).toLocalDate() }
                    pickingDate = false
                }) { Text("Done") }
            },
            dismissButton = { TextButton(onClick = { pickingDate = false }) { Text("Cancel") } }
        ) {
            DatePicker(picker, modifier = Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()))
        }
    } else AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to plan") },
        text = {
            Column {
                Text(recipe.title)
                TextButton(onClick = { pickingDate = true }, contentPadding = PaddingValues(0.dp)) {
                    Text("Change date · ${date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))}")
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Breakfast", "Lunch", "Dinner", "Snack").forEach { slot ->
                        FilterChip(selected = type == slot, onClick = { type = slot }, label = { Text(slot) })
                    }
                }
                existing?.let { Text("Replaces ${it.title}", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        },
        confirmButton = { TextButton(onClick = { onAdd(date, type) }) { Text(if (existing == null) "Add" else "Replace") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
