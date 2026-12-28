package com.example.savor

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.text.NumberFormat
import java.util.UUID

@Composable
internal fun FamilyPortions(members: List<FamilyMember>, plannedCalories: Int) {
    val year = LocalDate.now().year
    val format = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }
    val portions = members.mapNotNull { member ->
        val target = member.nutritionTargets(year) ?: return@mapNotNull null
        val ratio = target.calories.toDouble() / plannedCalories
        if (ratio in 0.5..1.5) "${member.name} · ≈${format.format(ratio)}× standard portions" else null
    }
    if (portions.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Family portions for this day", fontWeight = FontWeight.SemiBold)
        portions.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
internal fun FamilyGoalsSection(members: List<FamilyMember>, onChange: (List<FamilyMember>) -> Unit) {
    val year = LocalDate.now().year
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<FamilyMember?>(null) }
    var removing by remember { mutableStateOf<FamilyMember?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Family goals", fontWeight = FontWeight.SemiBold)
        Text("Use one meal plan with different portions for each person.", style = MaterialTheme.typography.bodySmall)
        members.forEach { member ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(member.name, fontWeight = FontWeight.Medium)
                    Text(member.nutritionTargets(year)?.label() ?: "General meal planning", style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { editing = member }) { Text("Edit") }
            }
        }
        TextButton(onClick = { adding = true }, enabled = members.size < 12) { Text("Add family member") }
    }
    if (adding || editing != null) {
        val member = editing
        FamilyMemberEditor(
            member = member,
            year = year,
            onDismiss = { adding = false; editing = null },
            onSave = { updated ->
                val next = if (member == null) members + updated else members.map { if (it.id == updated.id) updated else it }
                onChange(next)
                adding = false
                editing = null
            },
            onRemove = { removing = member; editing = null }
        )
    }
    removing?.let { member ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${member.name}?") },
            confirmButton = {
                TextButton(onClick = {
                    onChange(members.filterNot { it.id == member.id })
                    removing = null
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FamilyMemberEditor(member: FamilyMember?, year: Int, onDismiss: () -> Unit,
                               onSave: (FamilyMember) -> Unit, onRemove: () -> Unit) {
    var name by remember { mutableStateOf(member?.name.orEmpty()) }
    var birthYear by remember { mutableStateOf(member?.birthYear?.toString().orEmpty()) }
    var height by remember { mutableStateOf(member?.heightCm?.toString().orEmpty()) }
    var weight by remember { mutableStateOf(member?.weightKg?.toString().orEmpty()) }
    var sex by remember { mutableStateOf(member?.sex) }
    var activity by remember { mutableStateOf(member?.activity ?: ActivityLevel.Inactive) }
    var goal by remember { mutableStateOf(member?.goal ?: WeightGoal.Maintain) }
    var useTargets by remember { mutableStateOf(member?.useTargets ?: true) }
    val id = remember { member?.id ?: UUID.randomUUID().toString() }
    val inputYear = birthYear.toIntOrNull()?.takeIf { it in (year - 120)..year }
    val inputHeight = height.replace(',', '.').toDoubleOrNull()?.takeIf { it in 30.0..260.0 }
    val inputWeight = weight.replace(',', '.').toDoubleOrNull()?.takeIf { it in 2.0..450.0 }
    val selectedSex = sex
    val draft = if (name.isNotBlank() && inputYear != null && inputHeight != null && inputWeight != null && selectedSex != null) {
        FamilyMember(id, name.trim(), inputYear, inputHeight, inputWeight, selectedSex, activity, goal, useTargets)
    } else null
    val adult = inputYear != null && year - inputYear >= 20
    val canSetLoss = draft?.canSetLossGoal(year) == true
    val profile = draft?.copy(goal = if (adult && (goal != WeightGoal.Lose || canSetLoss)) goal else WeightGoal.Maintain)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (member == null) "Add family member" else "Edit family member") },
        text = {
            Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it.take(60) }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(birthYear, { birthYear = it.filter(Char::isDigit).take(4) },
                    label = { Text("Birth year") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(height, { height = it }, label = { Text("Height (cm)") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(weight, { weight = it }, label = { Text("Weight (kg)") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                Text("Sex for nutrition estimates")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NutritionSex.entries.forEach { value ->
                        FilterChip(selected = sex == value, onClick = { sex = value }, label = { Text(value.label) })
                    }
                }
                if (adult) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Use adult nutrition targets", Modifier.weight(1f))
                        Switch(checked = useTargets, onCheckedChange = { useTargets = it })
                    }
                    if (useTargets) {
                        Text("Activity level")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ActivityLevel.entries.forEach { value ->
                                FilterChip(selected = activity == value, onClick = { activity = value }, label = { Text(value.label) })
                            }
                        }
                        Text(activity.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Weight goal")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            WeightGoal.entries.forEach { value ->
                                FilterChip(selected = profile?.goal == value || (profile == null && goal == value),
                                    enabled = value != WeightGoal.Lose || canSetLoss, onClick = { goal = value },
                                    label = { Text(value.label) })
                            }
                        }
                        if (draft != null && !canSetLoss) {
                            Text("Weight-loss deficit is disabled below BMI 19 for safety.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        profile?.nutritionTargets(year)?.let { Text(it.label(), style = MaterialTheme.typography.bodySmall) }
                        Text("Use general meal planning during pregnancy or breastfeeding.", style = MaterialTheme.typography.bodySmall)
                    }
                } else if (inputYear != null) {
                    Text("Uses general meal planning for growth.", style = MaterialTheme.typography.bodySmall)
                }
                if (member != null) TextButton(onClick = onRemove) { Text("Remove family member") }
            }
        },
        confirmButton = { TextButton(enabled = profile != null, onClick = { profile?.let(onSave) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
