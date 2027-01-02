package com.example.savor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.util.UUID

private val PortionOlive = Color(0xFFA8C88E)
private val PortionInk = Color(0xFFE8EBE2)
private val PortionPanel = Color(0xFF1D231A)
private val PortionPanelRaised = Color(0xFF2A3326)
private val PortionMuted = Color(0xFFB4BCAE)

@Composable
internal fun DailyNutritionAndPortionsCard(
    members: List<FamilyMember>,
    dayMeals: List<Meal>
) {
    if (dayMeals.isEmpty()) return
    val year = LocalDate.now().year
    var showMoreMacros by remember { mutableStateOf(false) }

    val allocations = remember(members, year, dayMeals) {
        members.allocateWholeServings(year, dayMeals)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { showMoreMacros = !showMoreMacros }
            .padding(horizontal = 2.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (allocations.isEmpty()) {
            val kcal = dayMeals.sumOf { it.calories }
            val p = dayMeals.sumOf { it.protein }
            val c = dayMeals.sumOf { it.carbs }
            val f = dayMeals.sumOf { it.fat }
            val fib = dayMeals.sumOf { it.fiber }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Day total", fontSize = 12.sp, color = PortionMuted, modifier = Modifier.weight(1f))
                Text("$kcal kcal · ${p}g P · ${fib}g fib", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = PortionOlive)
            }
            if (showMoreMacros) {
                Text("${c}g carbs · ${f}g fat", fontSize = 11.sp, color = PortionMuted)
            }
        } else if (!showMoreMacros && allocations.size > 1 &&
            allocations.map { it.dayMacros(dayMeals).calories }.distinct().size == 1
        ) {
            // When everyone eats 1 serving each (same daily macros), show a single calm line instead of repeating numbers per person!
            val shared = allocations.first().dayMacros(dayMeals)
            val targets = allocations.mapNotNull { it.targets?.calories }
            val targetLabel = when {
                targets.isEmpty() -> "${shared.calories} kcal"
                targets.min() == targets.max() -> "${shared.calories} / ${targets.first()} kcal"
                else -> "${shared.calories} kcal (goals ${targets.min()}–${targets.max()})"
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "$targetLabel · ${shared.protein}g P · ${shared.fiber}g fib",
                    fontSize = 12.sp,
                    color = PortionMuted,
                    modifier = Modifier.weight(1f)
                )
                Text("Details", fontSize = 11.sp, color = PortionOlive)
            }
        } else {
            allocations.forEach { plan ->
                val totals = plan.dayMacros(dayMeals)
                val target = plan.targets
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            plan.member.name,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = PortionInk,
                            modifier = Modifier.weight(1f)
                        )
                        val kcalText = if (target != null) "${totals.calories}/${target.calories} kcal" else "${totals.calories} kcal"
                        Text(
                            "$kcalText · ${totals.protein}g P · ${totals.fiber}g fib",
                            fontSize = 12.sp,
                            color = PortionMuted
                        )
                    }
                    if (showMoreMacros) {
                        val extras = dayMeals.mapNotNull { meal ->
                            val count = plan.servingsFor(meal)
                            if (count > 1) "${count}× ${meal.type.lowercase()}" else null
                        }.joinToString(", ")
                        val extraPrefix = if (extras.isNotBlank()) "$extras · " else ""
                        val sub = if (target != null) {
                            "${extraPrefix}Goal ${target.protein}g P · ${totals.carbs}/${target.carbs}g C · ${totals.fat}/${target.fat}g F · ${target.fiber}g fib"
                        } else {
                            "$extraPrefix${totals.carbs}g C · ${totals.fat}g F"
                        }
                        Text(sub, fontSize = 11.sp, color = PortionMuted)
                    }
                }
            }
        }
    }
}

@Composable
internal fun MealFamilyPortionsBox(
    members: List<FamilyMember>,
    meal: Meal,
    dayMeals: List<Meal> = emptyList()
) {
    val year = LocalDate.now().year
    val whoLine = remember(members, meal, dayMeals, year) {
        mealPortionSummaryLine(members, meal, dayMeals, year)
    }
    val cleanSize = meal.servingSize.trim()
        .takeIf { it.isNotBlank() && !it.equals("1 serving", ignoreCase = true) && !it.startsWith("1/") }

    val pieces = listOfNotNull(
        cleanSize?.let { "1 serving: $it" },
        whoLine.takeIf(String::isNotBlank)
    )
    if (pieces.isEmpty()) return

    Surface(
        color = PortionPanelRaised,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            pieces.joinToString("  ·  "),
            fontSize = 12.sp,
            color = PortionOlive,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
        )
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
                Text("Sex")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NutritionSex.entries.forEach { value ->
                        FilterChip(selected = sex == value, onClick = { sex = value }, label = { Text(value.label) })
                    }
                }
                if (adult) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Nutrition targets", Modifier.weight(1f))
                        Switch(checked = useTargets, onCheckedChange = { useTargets = it })
                    }
                    if (useTargets) {
                        Text("Activity")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ActivityLevel.entries.forEach { value ->
                                FilterChip(selected = activity == value, onClick = { activity = value }, label = { Text(value.label) })
                            }
                        }
                        Text(activity.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Goal")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            WeightGoal.entries.forEach { value ->
                                FilterChip(selected = profile?.goal == value || (profile == null && goal == value),
                                    enabled = value != WeightGoal.Lose || canSetLoss, onClick = { goal = value },
                                    label = { Text(value.label) })
                            }
                        }
                        profile?.nutritionTargets(year)?.let { Text(it.detailLabel(), style = MaterialTheme.typography.bodySmall) }
                    }
                } else if (inputYear != null) {
                    Text("General meal planning", style = MaterialTheme.typography.bodySmall)
                }
                if (member != null) TextButton(onClick = onRemove) { Text("Remove") }
            }
        },
        confirmButton = { TextButton(enabled = profile != null, onClick = { profile?.let(onSave) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
