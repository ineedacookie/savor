package com.example.savor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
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
import kotlin.math.roundToInt

private val PortionOlive = Color(0xFFA8C88E)
private val PortionTerracotta = Color(0xFFE39A77)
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
    var expanded by remember { mutableStateOf(true) }

    val stdCalories = dayMeals.sumOf { it.calories }
    val stdProtein = dayMeals.sumOf { it.protein }
    val stdCarbs = dayMeals.sumOf { it.carbs }
    val stdFat = dayMeals.sumOf { it.fat }
    val stdFiber = dayMeals.sumOf { it.fiber }

    val standardTarget = remember(members, year) { members.standardDailyTargets(year) }
    val portionPlans = remember(members, year, dayMeals) {
        members.calculatePortionPlans(year, dayMeals)
    }

    Surface(
        color = PortionPanel,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (members.isNotEmpty()) "Daily Nutrients & Family Portions" else "Daily Planned Nutrition",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = PortionOlive
                    )
                    val targetSub = if (standardTarget != null) {
                        "1× base: ≈$stdCalories / ${standardTarget.calories} kcal · ${stdProtein}/${standardTarget.protein}g P · ${stdFiber}/${standardTarget.fiber}g fiber"
                    } else {
                        "1× serving total: ≈$stdCalories kcal · ${stdProtein}g P · ${stdCarbs}g C · ${stdFat}g F · ${stdFiber}g fiber"
                    }
                    Text(targetSub, fontSize = 12.sp, color = PortionMuted)
                }
                Icon(
                    if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Collapse" else "Expand",
                    tint = PortionMuted
                )
            }

            if (expanded) {
                // Macro summary pills for 1x standard serving
                Surface(color = PortionPanelRaised, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        NutrientPill("Calories", "≈$stdCalories", standardTarget?.calories?.let { "/ $it" }, "kcal")
                        NutrientPill("Protein", "${stdProtein}g", standardTarget?.protein?.let { "/ ${it}g" }, proteinColor(stdProtein, standardTarget?.protein))
                        NutrientPill("Carbs", "${stdCarbs}g", standardTarget?.carbs?.let { "/ ${it}g" })
                        NutrientPill("Fat", "${stdFat}g", standardTarget?.fat?.let { "/ ${it}g" })
                        NutrientPill("Fiber", "${stdFiber}g", standardTarget?.fiber?.let { "/ ${it}g" }, proteinColor(stdFiber, standardTarget?.fiber))
                    }
                }

                if (portionPlans.isNotEmpty()) {
                    val totalUnits = portionPlans.sumOf { it.multiplier }
                    Text(
                        "Per-person daily portions (${dayMeals.size} meal${if (dayMeals.size == 1) "" else "s"} · ${formatMultiplier(totalUnits)}× total standard servings):",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = PortionMuted
                    )
                    portionPlans.forEach { plan ->
                        val personTotals = plan.dayMacros(dayMeals)
                        val t = plan.targets
                        Surface(
                            color = PortionPanelRaised,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        plan.member.name,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp,
                                        color = PortionInk,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        "${plan.multiplierLabel} portion · ${plan.batchSharePercent}% of batch",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = PortionOlive
                                    )
                                }
                                val macroLine = if (t != null && dayMeals.size >= 3) {
                                    "Gets ≈${personTotals.calories}/${t.calories} kcal · ${personTotals.protein}/${t.protein}g P · ${personTotals.carbs}/${t.carbs}g C · ${personTotals.fat}/${t.fat}g F · ${personTotals.fiber}/${t.fiber}g fiber"
                                } else if (t != null) {
                                    "So far: ≈${personTotals.calories} kcal, ${personTotals.protein}g P, ${personTotals.fiber}g fiber (daily goal: ≈${t.calories} kcal, ${t.protein}g P)"
                                } else {
                                    "Gets ≈${personTotals.calories} kcal · ${personTotals.protein}g P · ${personTotals.carbs}g C · ${personTotals.fat}g F · ${personTotals.fiber}g fiber"
                                }
                                Text(macroLine, fontSize = 11.sp, color = PortionMuted)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NutrientPill(
    label: String,
    value: String,
    targetSuffix: String? = null,
    subOrTint: Any? = null
) {
    val valueColor = (subOrTint as? Color) ?: PortionInk
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, fontSize = 10.sp, color = PortionMuted)
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = valueColor)
        if (targetSuffix != null) {
            Text(targetSuffix, fontSize = 10.sp, color = PortionMuted)
        } else if (subOrTint is String) {
            Text(subOrTint, fontSize = 10.sp, color = PortionMuted)
        }
    }
}

private fun proteinColor(actual: Int, target: Int?): Color {
    if (target == null || target <= 0) return PortionInk
    return when {
        actual >= (target * 0.92).roundToInt() -> PortionOlive
        actual < (target * 0.75).roundToInt() -> PortionTerracotta
        else -> PortionInk
    }
}

@Composable
internal fun MealFamilyPortionsBox(
    members: List<FamilyMember>,
    meal: Meal,
    dayMeals: List<Meal> = emptyList()
) {
    if (members.isEmpty() && meal.servingSize.isBlank()) return
    val year = LocalDate.now().year
    val portionPlans = remember(members, year, dayMeals) {
        members.calculatePortionPlans(year, dayMeals)
    }

    Surface(
        color = PortionPanelRaised,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (meal.servingSize.isNotBlank()) {
                Text(
                    "1× standard portion: ${meal.servingSize}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = PortionOlive
                )
            }
            if (portionPlans.isNotEmpty()) {
                Text(
                    "Portions per family member:",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = PortionMuted
                )
                portionPlans.forEach { plan ->
                    val macros = plan.mealMacros(meal)
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "${plan.member.name} (${plan.multiplierLabel} · ${plan.batchSharePercent}%)",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = PortionInk,
                                modifier = Modifier.weight(1f)
                            )
                            if (meal.calories > 0) {
                                Text(
                                    "≈${macros.calories} kcal · ${macros.protein}g P · ${macros.fiber}g fib",
                                    fontSize = 11.sp,
                                    color = PortionOlive
                                )
                            }
                        }
                        if (meal.servingSize.isNotBlank()) {
                            Text(
                                plan.mealPortionDetail(meal),
                                fontSize = 12.sp,
                                color = PortionMuted
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun FamilyGoalsSection(members: List<FamilyMember>, onChange: (List<FamilyMember>) -> Unit) {
    val year = LocalDate.now().year
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<FamilyMember?>(null) }
    var removing by remember { mutableStateOf<FamilyMember?>(null) }
    val portionPreview = remember(members, year) { members.calculatePortionPlans(year) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Family goals", fontWeight = FontWeight.SemiBold)
        Text("Use one meal plan with different portions for each person.", style = MaterialTheme.typography.bodySmall)
        portionPreview.forEach { plan ->
            val member = plan.member
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "${member.name} · ${plan.multiplierLabel} portion (${plan.batchSharePercent}% of batch)",
                        fontWeight = FontWeight.Medium
                    )
                    Text(plan.targets?.label() ?: "General meal planning", style = MaterialTheme.typography.bodySmall)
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
