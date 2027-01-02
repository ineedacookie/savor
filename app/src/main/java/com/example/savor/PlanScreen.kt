package com.example.savor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs

private val PlanOlive = Color(0xFFA8C88E)
private val PlanCream = Color(0xFF11150F)
private val PlanTerracotta = Color(0xFFE39A77)
private val PlanAmber = Color(0xFFD9B878)
private val PlanSage = Color(0xFF8FB8A8)
private val PlanInk = Color(0xFFE8EBE2)
private val PlanPanel = Color(0xFF1D231A)
private val PlanPanelRaised = Color(0xFF2A3326)
private val PlanMuted = Color(0xFFB4BCAE)
private val PlanOutlineSubtle = Color(0xFF343D30)

private fun slotAccentColor(type: String): Color = when (type) {
    "Breakfast" -> PlanAmber
    "Lunch" -> PlanOlive
    "Dinner" -> PlanTerracotta
    else -> PlanSage
}

internal data class PlanViewConfig(
    val visibleMealTypes: Set<String> = allMealTypes.toSet(),
    val weekOverview: Boolean = false,
    val showCardMacros: Boolean = true,
    val showDailyTargets: Boolean = true
) {
    val orderedVisibleTypes: List<String>
        get() = allMealTypes.filter { it in visibleMealTypes }.ifEmpty { allMealTypes }

    val hasHiddenMealTypes: Boolean
        get() = orderedVisibleTypes.size < allMealTypes.size

    val hasCustomView: Boolean
        get() = hasHiddenMealTypes || weekOverview || !showCardMacros || !showDailyTargets
}

internal data class MealUndoSnapshot(
    val slotId: String,
    val date: String,
    val type: String,
    val previousMeal: Meal?,
    val newTitle: String
)

private val breakfastKeywords = listOf(
    "breakfast", "oat", "oats", "oatmeal", "porridge", "pancake", "waffle", "egg", "eggs",
    "frittata", "omelet", "omelette", "shakshuka", "yogurt", "granola", "smoothie", "chia",
    "toast", "muffin", "parfait", "berry", "scramble"
)

private val snackKeywords = listOf(
    "snack", "hummus", "dip", "tzatziki", "yogurt", "walnut", "almond", "nut", "chickpea",
    "fruit", "apple", "berry", "cottage", "toast", "pita", "olive", "bite", "bar", "parfait",
    "edamame", "crudite", "veggie"
)

private val lunchKeywords = listOf(
    "salad", "soup", "bowl", "wrap", "pita", "sandwich", "flatbread", "toast", "grain",
    "lentil", "chickpea", "white bean", "skillet", "lunch"
)

private val nonMealCategories = setOf(
    "dessert", "desserts", "drink", "drinks", "beverage", "beverages",
    "sauce", "sauces", "sauces & basics", "condiments"
)

private val primaryProteinTokens = listOf(
    "chicken", "turkey", "beef", "lamb", "pork", "tofu", "tempeh", "egg",
    "chickpea", "lentil", "white bean", "black bean", "cannellini", "feta", "halloumi"
)

internal fun recipeMatchesMealSlot(recipe: Recipe, slotType: String): Boolean {
    val cat = recipe.category.trim().lowercase()
    val hay = (recipe.title + " " + recipe.category + " " + recipe.tags.joinToString(" ")).lowercase()
    return when (slotType) {
        "Breakfast" -> cat == "breakfast" || breakfastKeywords.any { hay.contains(it) }
        "Snack" -> cat in listOf("snack", "snacks", "appetizers", "sides") ||
            (recipe.calories in 80..310 && cat !in setOf("desserts", "dessert", "drinks", "drink")) ||
            snackKeywords.any { hay.contains(it) }
        "Lunch" -> cat in listOf("lunch", "soups & salads", "mains", "sides", "appetizers") ||
            (cat !in nonMealCategories && cat != "breakfast")
        else -> cat in listOf("dinner", "mains", "soups & salads") ||
            (cat !in nonMealCategories && cat != "breakfast")
    }
}

/**
 * Picks the best next saved recipe from the user's library for 1-tap instant rotation.
 * Avoids excluded foods, avoids dishes already on the target week, avoids repeating the same
 * primary protein+legume pairing on the same day, and cycles cleanly past previously seen IDs.
 */
internal fun pickNextLibraryMeal(
    slotDate: String,
    slotType: String,
    currentMeal: Meal?,
    recipes: List<Recipe>,
    plan: List<Meal>,
    weekDates: Set<String>,
    defaultServings: Int,
    seenRecipeIds: Set<Long> = emptySet()
): Pair<Meal, Long>? {
    val eligible = recipes.filter { r ->
        !r.hasExcludedFoods() && r.ingredients.isNotEmpty() && r.steps.isNotEmpty()
    }
    if (eligible.size < 2) return null

    val weekTitles = plan
        .filter { it.date in weekDates && it.id != "$slotDate-$slotType" }
        .map { it.title.trim().lowercase() }
        .toSet()
    val dayOthers = plan.filter { it.date == slotDate && it.type != slotType }
    val dayProteinTokens = dayOthers.flatMap { m ->
        val low = m.title.lowercase()
        primaryProteinTokens.filter { low.contains(it) }
    }.toSet()

    val currentTitleLow = currentMeal?.title?.trim()?.lowercase()
    val currentRecipeId = currentMeal?.recipeId

    fun scoreCandidate(r: Recipe): Double {
        val cat = r.category.trim().lowercase()
        val hay = (r.title + " " + r.category + " " + r.tags.joinToString(" ")).lowercase()
        var score = 0.0

        when (slotType) {
            "Breakfast" -> {
                if (cat == "breakfast") score += 45.0
                if (breakfastKeywords.any { hay.contains(it) }) score += 28.0
                if (cat in nonMealCategories) score -= 40.0
                if (r.calories in 220..520) score += 16.0
                else if (r.calories > 650) score -= 18.0
            }
            "Snack" -> {
                if (cat in listOf("snack", "snacks", "appetizers", "sides")) score += 25.0
                if (snackKeywords.any { hay.contains(it) }) score += 24.0
                if (cat == "mains") score -= 22.0
                if (cat in setOf("dessert", "desserts")) score -= 25.0
                if (r.calories in 110..280) score += 24.0
                else if (r.calories > 380) score -= 25.0
                if (r.protein >= 6) score += 12.0
            }
            "Lunch" -> {
                if (cat in listOf("soups & salads", "lunch")) score += 32.0
                else if (cat == "mains") score += 22.0
                if (lunchKeywords.any { hay.contains(it) }) score += 12.0
                if (cat == "breakfast" || cat in nonMealCategories) score -= 40.0
                if (r.calories in 320..640) score += 16.0
                if (r.totalTimeMinutes in 1..35) score += 8.0
            }
            else -> { // Dinner
                if (cat in listOf("mains", "dinner")) score += 36.0
                else if (cat == "soups & salads") score += 20.0
                if (cat == "breakfast" || cat in nonMealCategories) score -= 45.0
                if (r.calories in 380..760) score += 16.0
                if (r.protein >= 18) score += 12.0
            }
        }

        // Match similar calorie budget to the meal being rotated if available
        val targetKcal = currentMeal?.calories?.takeIf { it > 0 }
        if (targetKcal != null && r.calories > 0) {
            score -= (abs(r.calories - targetKcal) / 45.0).coerceAtMost(14.0)
        }

        // Penalize sharing multiple primary protein/legume tokens with another meal on the same day
        val sharedTokens = primaryProteinTokens.count { it in dayProteinTokens && r.title.lowercase().contains(it) }
        if (sharedTokens >= 2) score -= 35.0
        else if (sharedTokens == 1) score -= 12.0

        if (r.isFavorite) score += 6.0
        if (r.rating >= 4) score += 5.0
        if (r.fiber >= 5) score += 5.0
        return score
    }

    val notCurrent = eligible.filter { r ->
        r.id != currentRecipeId && r.title.trim().lowercase() != currentTitleLow
    }
    val freshPool = notCurrent.filter { r ->
        r.title.trim().lowercase() !in weekTitles && r.id !in seenRecipeIds
    }
    val pool = when {
        freshPool.isNotEmpty() -> freshPool
        // Reset seen cycle if user rotated through everything, still avoiding current week duplicates
        notCurrent.any { it.title.trim().lowercase() !in weekTitles } ->
            notCurrent.filter { it.title.trim().lowercase() !in weekTitles }
        else -> notCurrent
    }
    if (pool.isEmpty()) return null

    val ranked = pool
        .map { it to scoreCandidate(it) }
        .filter { (_, s) -> s > 5.0 }
        .sortedByDescending { it.second }

    // Require at least 1 strong slot-appropriate match; otherwise caller can fall back to Gemini
    if (ranked.isEmpty()) return null
    val topWindow = ranked.take(minOf(8, ranked.size))
    val chosen = topWindow.random().first
    val servings = currentMeal?.servingCount ?: defaultServings
    val nextMeal = chosen.asMeal(
        id = "$slotDate-$slotType",
        date = slotDate,
        type = slotType,
        servingCount = servings
    )
    return nextMeal to chosen.id
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlanScreen(
    modifier: Modifier,
    plan: List<Meal>,
    recipes: List<Recipe>,
    weekStart: LocalDate,
    focusedDate: String,
    expanded: Set<String>,
    busy: Boolean,
    status: String,
    hasApiKey: Boolean,
    hasSharedContext: Boolean,
    familyMembers: List<FamilyMember>,
    viewConfig: PlanViewConfig,
    defaultServings: Int,
    undoSnapshot: MealUndoSnapshot?,
    canCopyPreviousWeek: Boolean,
    onUpdateViewConfig: (PlanViewConfig) -> Unit,
    onOpenSettings: () -> Unit,
    onCopyPreviousWeek: () -> Unit,
    onWeekChange: (LocalDate) -> Unit,
    onFocusDate: (String) -> Unit,
    onToggleExpanded: (String) -> Unit,
    onCook: (Meal) -> Unit,
    onQuickRotateSlot: (date: String, type: String, current: Meal?) -> Unit,
    onAiReplaceMeal: (Meal) -> Unit,
    onPickSavedRecipeForSlot: (date: String, type: String, recipe: Recipe, current: Meal?) -> Unit,
    onToggleLockMeal: (Meal) -> Unit,
    onUndoRotate: () -> Unit,
    onDismissUndo: () -> Unit,
    onSaveRecipe: (Meal) -> Unit,
    onGenerate: () -> Unit
) {
    val dates = remember(weekStart) { (0..6).map { weekStart.plusDays(it.toLong()).toString() } }
    val today = LocalDate.now().toString()
    val currentWeekStart = LocalDate.now().with(java.time.DayOfWeek.MONDAY)
    val activeDate = focusedDate.takeIf { it in dates } ?: today.takeIf { it in dates } ?: dates.first()
    val visibleTypes = viewConfig.orderedVisibleTypes
    val weekHasMeals = remember(plan, dates) { plan.any { it.date in dates } }

    var showMoreMenu by remember { mutableStateOf(false) }
    var showViewSheet by remember { mutableStateOf(false) }
    var swapTarget by remember { mutableStateOf<Triple<String, String, Meal?>?>(null) }

    Box(modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 18.dp,
                end = 18.dp,
                top = 8.dp,
                bottom = if (undoSnapshot != null) 76.dp else 18.dp
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1. Calm, never-truncating Top Header
            item(key = "plan-header") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        IconButton(
                            onClick = { onWeekChange(weekStart.minusWeeks(1)) },
                            enabled = !busy,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Default.ChevronLeft, contentDescription = "Previous week", tint = PlanMuted)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = !busy && weekStart != currentWeekStart) {
                                    onWeekChange(currentWeekStart)
                                }
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = planWeekLabel(dates),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = PlanInk
                            )
                            if (weekStart != currentWeekStart) {
                                Surface(
                                    color = PlanPanelRaised,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        "Today",
                                        fontSize = 10.sp,
                                        color = PlanOlive,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                        IconButton(
                            onClick = { onWeekChange(weekStart.plusWeeks(1)) },
                            enabled = !busy,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Default.ChevronRight, contentDescription = "Next week", tint = PlanMuted)
                        }

                        Spacer(Modifier.width(4.dp))

                        // View Options button with subtle active dot
                        Box {
                            IconButton(
                                onClick = { showViewSheet = true },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    Icons.Default.Tune,
                                    contentDescription = "View options",
                                    tint = if (viewConfig.hasCustomView) PlanOlive else PlanMuted,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            if (viewConfig.hasHiddenMealTypes || viewConfig.weekOverview) {
                                Box(
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(top = 6.dp, end = 6.dp)
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(PlanOlive)
                                )
                            }
                        }

                        FilledTonalButton(
                            onClick = { if (hasApiKey) onGenerate() else onOpenSettings() },
                            enabled = !busy,
                            contentPadding = PaddingValues(horizontal = 11.dp, vertical = 6.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Icon(
                                if (busy) Icons.Default.HourglassTop else Icons.Default.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                when {
                                    busy -> "Planning"
                                    hasSharedContext -> "From share"
                                    else -> "Plan"
                                },
                                fontSize = 12.sp,
                                maxLines = 1
                            )
                        }

                        Box {
                            IconButton(
                                onClick = { showMoreMenu = true },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Default.MoreVert, contentDescription = "More options", tint = PlanMuted)
                            }
                            DropdownMenu(expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("View options") },
                                    leadingIcon = { Icon(Icons.Default.Tune, null) },
                                    onClick = {
                                        showMoreMenu = false
                                        showViewSheet = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(if (viewConfig.weekOverview) "Switch to Day view" else "Switch to Week overview") },
                                    leadingIcon = {
                                        Icon(
                                            if (viewConfig.weekOverview) Icons.Default.CalendarViewDay else Icons.Default.CalendarViewWeek,
                                            null
                                        )
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        onUpdateViewConfig(viewConfig.copy(weekOverview = !viewConfig.weekOverview))
                                    }
                                )
                                if (canCopyPreviousWeek) {
                                    DropdownMenuItem(
                                        text = { Text("Copy previous week") },
                                        leadingIcon = { Icon(Icons.Default.ContentCopy, null) },
                                        enabled = !busy,
                                        onClick = {
                                            showMoreMenu = false
                                            onCopyPreviousWeek()
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Settings") },
                                    leadingIcon = { Icon(Icons.Default.Settings, null) },
                                    onClick = {
                                        showMoreMenu = false
                                        onOpenSettings()
                                    }
                                )
                            }
                        }
                    }

                    if (status.isNotBlank() && status != "Done") {
                        Text(
                            status,
                            color = if (status.startsWith("Gemini API") || status.contains("API key", true)) PlanTerracotta else PlanMuted,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            // Quiet filter summary chip bar when meal types are hidden or Week overview is active
            if (viewConfig.hasHiddenMealTypes || viewConfig.weekOverview) {
                item(key = "active-view-bar") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val mealSummary = if (viewConfig.hasHiddenMealTypes) {
                            visibleTypes.joinToString(", ")
                        } else "All meals"
                        val modeLabel = if (viewConfig.weekOverview) "7-day view · $mealSummary" else "Showing $mealSummary"
                        Surface(
                            color = PlanPanel,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, PlanOutlineSubtle),
                            modifier = Modifier.clickable { showViewSheet = true }
                        ) {
                            Row(
                                Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(modeLabel, fontSize = 12.sp, color = PlanOlive, fontWeight = FontWeight.Medium)
                                Text("Change", fontSize = 11.sp, color = PlanMuted)
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        if (viewConfig.hasHiddenMealTypes) {
                            Text(
                                "Show all",
                                fontSize = 12.sp,
                                color = PlanMuted,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onUpdateViewConfig(viewConfig.copy(visibleMealTypes = allMealTypes.toSet())) }
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            if (!viewConfig.weekOverview) {
                // =============================================================
                // DAY VIEW MODE (Full-width balanced 7-column calendar + Day)
                // =============================================================
                item(key = "calendar-strip") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        dates.forEach { date ->
                            val day = LocalDate.parse(date)
                            val isToday = date == today
                            val isActive = date == activeDate
                            val hasMealsOnDay = plan.any { it.date == date && it.type in visibleTypes }
                            Surface(
                                color = if (isActive) PlanPanelRaised else PlanPanel,
                                shape = RoundedCornerShape(12.dp),
                                border = when {
                                    isActive -> BorderStroke(1.dp, PlanOlive.copy(alpha = 0.75f))
                                    isToday -> BorderStroke(1.dp, PlanOlive.copy(alpha = 0.32f))
                                    else -> null
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onFocusDate(date) }
                            ) {
                                Column(
                                    Modifier.padding(vertical = 7.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        day.format(DateTimeFormatter.ofPattern("EEEEE")),
                                        color = if (isActive || isToday) PlanOlive else PlanMuted,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        day.dayOfMonth.toString(),
                                        color = PlanInk,
                                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 14.sp
                                    )
                                    Box(
                                        Modifier
                                            .size(4.dp)
                                            .clip(CircleShape)
                                            .background(
                                                when {
                                                    hasMealsOnDay && isActive -> PlanOlive
                                                    hasMealsOnDay -> PlanMuted.copy(alpha = 0.55f)
                                                    else -> Color.Transparent
                                                }
                                            )
                                    )
                                }
                            }
                        }
                    }
                }

                val allDayMeals = plan.filter { it.date == activeDate }.sortedBy { mealOrder(it.type) }
                val visibleDayMeals = allDayMeals.filter { it.type in visibleTypes }

                // Open, unboxed Day Header + quiet single-line nutrition summary
                item(key = "day-header-$activeDate") {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                LocalDate.parse(activeDate).format(DateTimeFormatter.ofPattern("EEEE, MMM d")),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = PlanInk,
                                modifier = Modifier.weight(1f)
                            )
                            val pinnedCount = visibleDayMeals.count { it.locked }
                            if (pinnedCount > 0) {
                                Text(
                                    "$pinnedCount pinned",
                                    fontSize = 11.sp,
                                    color = PlanOlive
                                )
                            }
                        }
                        if (viewConfig.showDailyTargets && allDayMeals.isNotEmpty()) {
                            val mealsForSummary = if (viewConfig.hasHiddenMealTypes) visibleDayMeals else allDayMeals
                            if (mealsForSummary.isNotEmpty()) {
                                DailyNutritionAndPortionsCard(familyMembers, mealsForSummary)
                            }
                        }
                    }
                }

                if (allDayMeals.isEmpty()) {
                    item(key = "empty-day-$activeDate") {
                        EmptyDayCard(
                            activeDate = activeDate,
                            visibleTypes = visibleTypes,
                            hasRecipes = recipes.isNotEmpty(),
                            canCopyPreviousWeek = canCopyPreviousWeek && !weekHasMeals,
                            busy = busy,
                            onGenerate = { if (hasApiKey) onGenerate() else onOpenSettings() },
                            onCopyPreviousWeek = onCopyPreviousWeek,
                            onQuickFillDay = {
                                visibleTypes.forEach { slotType ->
                                    onQuickRotateSlot(activeDate, slotType, null)
                                }
                            }
                        )
                    }
                } else {
                    visibleTypes.forEach { slotType ->
                        val meal = allDayMeals.firstOrNull { it.type == slotType }
                        if (meal != null) {
                            item(key = meal.id) {
                                PlanMealCard(
                                    meal = meal,
                                    expanded = meal.id in expanded,
                                    showMacrosOnCard = viewConfig.showCardMacros,
                                    familyMembers = familyMembers,
                                    dayMeals = allDayMeals,
                                    busy = busy,
                                    onExpand = { onToggleExpanded(meal.id) },
                                    onCook = { onCook(meal) },
                                    onQuickRotate = { onQuickRotateSlot(meal.date, meal.type, meal) },
                                    onOpenSwap = { swapTarget = Triple(meal.date, meal.type, meal) },
                                    onToggleLock = { onToggleLockMeal(meal) },
                                    onSaveRecipe = { onSaveRecipe(meal) }
                                )
                            }
                        } else {
                            item(key = "empty-slot-$activeDate-$slotType") {
                                EmptyMealSlotRow(
                                    slotType = slotType,
                                    busy = busy,
                                    onQuickFill = { onQuickRotateSlot(activeDate, slotType, null) },
                                    onChoose = { swapTarget = Triple(activeDate, slotType, null) }
                                )
                            }
                        }
                    }
                }
            } else {
                // =============================================================
                // 7-DAY WEEK OVERVIEW MODE (Scan & 1-tap rotate Mon–Sun at once)
                // =============================================================
                dates.forEach { date ->
                    val day = LocalDate.parse(date)
                    val isToday = date == today
                    val allDayMeals = plan.filter { it.date == date }.sortedBy { mealOrder(it.type) }

                    item(key = "week-day-$date") {
                        Surface(
                            color = PlanPanel,
                            shape = RoundedCornerShape(16.dp),
                            border = if (isToday) BorderStroke(1.dp, PlanOlive.copy(alpha = 0.45f)) else null,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            onFocusDate(date)
                                            onUpdateViewConfig(viewConfig.copy(weekOverview = false))
                                        },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        day.format(DateTimeFormatter.ofPattern("EEE, MMM d")),
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isToday) PlanOlive else PlanInk,
                                        modifier = Modifier.weight(1f)
                                    )
                                    val visibleMeals = allDayMeals.filter { it.type in visibleTypes }
                                    if (viewConfig.showDailyTargets && visibleMeals.isNotEmpty()) {
                                        val kcal = visibleMeals.sumOf { it.calories }
                                        val p = visibleMeals.sumOf { it.protein }
                                        if (kcal > 0) {
                                            Text(
                                                "$kcal kcal · ${p}g P",
                                                fontSize = 11.sp,
                                                color = PlanMuted
                                            )
                                        }
                                    }
                                }

                                visibleTypes.forEachIndexed { idx, slotType ->
                                    if (idx > 0) {
                                        HorizontalDivider(color = PlanOutlineSubtle.copy(alpha = 0.55f))
                                    }
                                    val meal = allDayMeals.firstOrNull { it.type == slotType }
                                    if (meal != null) {
                                        WeekOverviewMealRow(
                                            meal = meal,
                                            showSlotLabel = visibleTypes.size > 1,
                                            showMacros = viewConfig.showCardMacros,
                                            busy = busy,
                                            onOpen = { onCook(meal) },
                                            onQuickRotate = { onQuickRotateSlot(date, slotType, meal) },
                                            onOpenSwap = { swapTarget = Triple(date, slotType, meal) },
                                            onToggleLock = { onToggleLockMeal(meal) }
                                        )
                                    } else {
                                        Row(
                                            Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                if (visibleTypes.size > 1) "No ${slotType.lowercase()}" else "Nothing planned",
                                                fontSize = 13.sp,
                                                color = PlanMuted,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clickable(enabled = !busy) { swapTarget = Triple(date, slotType, null) }
                                            )
                                            IconButton(
                                                onClick = { onQuickRotateSlot(date, slotType, null) },
                                                enabled = !busy,
                                                modifier = Modifier.size(30.dp)
                                            ) {
                                                Icon(
                                                    Icons.Default.Autorenew,
                                                    contentDescription = "Fill $slotType",
                                                    tint = PlanMuted,
                                                    modifier = Modifier.size(17.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (hasSharedContext) {
                item(key = "shared-context") {
                    Text("Shared text will guide your next week plan.", color = PlanMuted, fontSize = 12.sp)
                }
            }
        }

        // Floating 1-tap Undo banner after quick rotation
        if (undoSnapshot != null) {
            Surface(
                color = PlanPanelRaised,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, PlanOlive.copy(alpha = 0.45f)),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 18.dp, vertical = 12.dp)
                    .fillMaxWidth()
            ) {
                Row(
                    Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Autorenew, contentDescription = null, tint = PlanOlive, modifier = Modifier.size(17.dp))
                    Text(
                        "Rotated ${undoSnapshot.type.lowercase()}",
                        fontSize = 13.sp,
                        color = PlanInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = onUndoRotate,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text("Undo", fontWeight = FontWeight.SemiBold, color = PlanOlive)
                    }
                    IconButton(onClick = onDismissUndo, modifier = Modifier.size(26.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = PlanMuted, modifier = Modifier.size(15.dp))
                    }
                }
            }
        }
    }

    if (showViewSheet) {
        PlanViewOptionsSheet(
            config = viewConfig,
            onChange = onUpdateViewConfig,
            onDismiss = { showViewSheet = false }
        )
    }

    swapTarget?.let { (slotDate, slotType, currentMeal) ->
        SwapMealDialog(
            slotDate = slotDate,
            slotType = slotType,
            currentMeal = currentMeal,
            recipes = recipes,
            busy = busy,
            defaultServings = defaultServings,
            onDismiss = { swapTarget = null },
            onQuickRotate = {
                swapTarget = null
                onQuickRotateSlot(slotDate, slotType, currentMeal)
            },
            onGenerateAi = {
                swapTarget = null
                val seed = currentMeal ?: Meal(
                    id = "$slotDate-$slotType",
                    date = slotDate,
                    type = slotType,
                    title = slotType,
                    summary = "",
                    ingredients = emptyList(),
                    steps = emptyList(),
                    calories = 0,
                    protein = 0,
                    carbs = 0,
                    fat = 0,
                    fiber = 0,
                    servings = defaultServings
                )
                onAiReplaceMeal(seed)
            },
            onSelectRecipe = { recipe ->
                swapTarget = null
                onPickSavedRecipeForSlot(slotDate, slotType, recipe, currentMeal)
            }
        )
    }
}

@Composable
private fun PlanMealCard(
    meal: Meal,
    expanded: Boolean,
    showMacrosOnCard: Boolean,
    familyMembers: List<FamilyMember>,
    dayMeals: List<Meal>,
    busy: Boolean,
    onExpand: () -> Unit,
    onCook: () -> Unit,
    onQuickRotate: () -> Unit,
    onOpenSwap: () -> Unit,
    onToggleLock: () -> Unit,
    onSaveRecipe: () -> Unit
) {
    val year = LocalDate.now().year
    val allocations = remember(familyMembers, dayMeals, year) {
        familyMembers.allocateWholeServings(year, dayMeals)
    }
    val extraBadges = remember(allocations, meal.id) {
        allocations.mapNotNull { p ->
            val count = p.servingsFor(meal)
            if (count > 1) "${count}× ${p.member.name}" else null
        }
    }
    val accent = slotAccentColor(meal.type)

    Surface(
        shape = RoundedCornerShape(15.dp),
        color = PlanPanel,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(15.dp))
            .clickable(onClick = onExpand)
    ) {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 13.dp, end = 8.dp, top = 11.dp, bottom = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Soft vertical meal-type accent bar
                Box(
                    Modifier
                        .width(3.dp)
                        .height(36.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(accent.copy(alpha = 0.85f))
                )
                Spacer(Modifier.width(11.dp))

                Column(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            meal.type,
                            fontSize = 11.sp,
                            color = accent,
                            fontWeight = FontWeight.Medium
                        )
                        if (meal.locked) {
                            Icon(
                                Icons.Default.PushPin,
                                contentDescription = "Pinned",
                                tint = PlanOlive,
                                modifier = Modifier.size(11.dp)
                            )
                        }
                        if (!expanded && extraBadges.isNotEmpty()) {
                            Text(
                                "· ${extraBadges.joinToString(", ")}",
                                fontSize = 11.sp,
                                color = PlanOlive
                            )
                        }
                    }

                    Text(
                        meal.title,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = PlanInk,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 20.sp
                    )

                    if (!expanded && showMacrosOnCard && meal.calories > 0) {
                        Text(
                            "${meal.calories} kcal · ${meal.protein}g protein",
                            fontSize = 12.sp,
                            color = PlanMuted,
                            maxLines = 1
                        )
                    }
                }

                // Trailing 1-tap Quick Rotate (or Pin indicator when locked)
                if (meal.locked) {
                    IconButton(
                        onClick = onToggleLock,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            Icons.Default.PushPin,
                            contentDescription = "Unpin ${meal.type}",
                            tint = PlanOlive,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                } else {
                    IconButton(
                        onClick = onQuickRotate,
                        enabled = !busy,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            Icons.Default.Autorenew,
                            contentDescription = "Rotate ${meal.type}",
                            tint = PlanMuted,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            if (expanded) {
                Column(
                    Modifier.padding(start = 27.dp, end = 14.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    if (meal.summary.isNotBlank() && meal.summary != "Saved recipe") {
                        Text(meal.summary, color = PlanMuted, fontSize = 13.sp)
                    }
                    if (meal.calories > 0) {
                        Text(
                            "${meal.calories} kcal · ${meal.protein}g P · ${meal.carbs}g C · ${meal.fat}g F · ${meal.fiber}g fib",
                            color = PlanMuted,
                            fontSize = 12.sp
                        )
                    }
                    MealFamilyPortionsBox(familyMembers, meal, dayMeals)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (meal.ingredients.isNotEmpty()) {
                            TextButton(
                                onClick = onCook,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) { Text("Cook") }
                        }
                        TextButton(
                            onClick = onQuickRotate,
                            enabled = !busy && !meal.locked,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) { Text("Rotate") }
                        TextButton(
                            onClick = onOpenSwap,
                            enabled = !busy,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) { Text("Swap…") }
                        TextButton(
                            onClick = onToggleLock,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) { Text(if (meal.locked) "Unpin" else "Pin") }
                        if (meal.recipeId == null && meal.ingredients.isNotEmpty() && meal.steps.isNotEmpty()) {
                            TextButton(
                                onClick = onSaveRecipe,
                                enabled = !busy,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) { Text("Save") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WeekOverviewMealRow(
    meal: Meal,
    showSlotLabel: Boolean,
    showMacros: Boolean,
    busy: Boolean,
    onOpen: () -> Unit,
    onQuickRotate: () -> Unit,
    onOpenSwap: () -> Unit,
    onToggleLock: () -> Unit
) {
    val accent = slotAccentColor(meal.type)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .width(3.dp)
                .height(28.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(accent.copy(alpha = 0.85f))
        )
        Spacer(Modifier.width(9.dp))
        Column(
            Modifier
                .weight(1f)
                .clickable(onClick = onOpen),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            if (showSlotLabel) {
                Text(meal.type, fontSize = 10.sp, color = accent, fontWeight = FontWeight.Medium)
            }
            Text(
                meal.title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = PlanInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (showMacros && meal.calories > 0) {
                Text(
                    "${meal.calories} kcal · ${meal.protein}g P",
                    fontSize = 11.sp,
                    color = PlanMuted
                )
            }
        }
        IconButton(
            onClick = onToggleLock,
            modifier = Modifier.size(30.dp)
        ) {
            Icon(
                if (meal.locked) Icons.Default.PushPin else Icons.Outlined.PushPin,
                contentDescription = if (meal.locked) "Unpin" else "Pin",
                tint = if (meal.locked) PlanOlive else PlanMuted.copy(alpha = 0.55f),
                modifier = Modifier.size(15.dp)
            )
        }
        IconButton(
            onClick = onOpenSwap,
            enabled = !busy,
            modifier = Modifier.size(30.dp)
        ) {
            Icon(
                Icons.Default.SwapHoriz,
                contentDescription = "Swap ${meal.type}",
                tint = PlanMuted,
                modifier = Modifier.size(17.dp)
            )
        }
        IconButton(
            onClick = onQuickRotate,
            enabled = !busy && !meal.locked,
            modifier = Modifier.size(32.dp)
        ) {
            Icon(
                Icons.Default.Autorenew,
                contentDescription = "Rotate ${meal.type}",
                tint = if (meal.locked) PlanMuted.copy(alpha = 0.25f) else PlanOlive,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun EmptyMealSlotRow(
    slotType: String,
    busy: Boolean,
    onQuickFill: () -> Unit,
    onChoose: () -> Unit
) {
    val accent = slotAccentColor(slotType)
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = PlanPanel.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, PlanOutlineSubtle),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = !busy, onClick = onChoose)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "+ Add ${slotType.lowercase()}",
                fontSize = 13.sp,
                color = accent.copy(alpha = 0.9f),
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onQuickFill,
                enabled = !busy,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    Icons.Default.Autorenew,
                    contentDescription = "Pick random $slotType",
                    tint = PlanMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun EmptyDayCard(
    activeDate: String,
    visibleTypes: List<String>,
    hasRecipes: Boolean,
    canCopyPreviousWeek: Boolean,
    busy: Boolean,
    onGenerate: () -> Unit,
    onCopyPreviousWeek: () -> Unit,
    onQuickFillDay: () -> Unit
) {
    Surface(
        color = PlanPanel,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "No meals planned for ${LocalDate.parse(activeDate).format(DateTimeFormatter.ofPattern("EEE, MMM d"))}",
                fontWeight = FontWeight.Medium,
                color = PlanInk
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onGenerate, enabled = !busy) {
                    Icon(Icons.Default.AutoAwesome, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Plan week")
                }
                if (hasRecipes) {
                    OutlinedButton(onClick = onQuickFillDay, enabled = !busy) {
                        Icon(Icons.Default.Autorenew, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (visibleTypes.size == 1) "Pick ${visibleTypes.single().lowercase()}" else "Quick-fill day")
                    }
                } else if (canCopyPreviousWeek) {
                    TextButton(onClick = onCopyPreviousWeek, enabled = !busy) {
                        Text("Copy last week")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun PlanViewOptionsSheet(
    config: PlanViewConfig,
    onChange: (PlanViewConfig) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = PlanPanel,
        contentColor = PlanInk
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("Plan view options", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = PlanInk)

            // Quick presets anticipating common workflows
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Quick presets", fontSize = 12.sp, color = PlanMuted, fontWeight = FontWeight.Medium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        val allSelected = config.visibleMealTypes.size == allMealTypes.size
                        FilterChip(
                            selected = allSelected && !config.weekOverview,
                            onClick = {
                                onChange(config.copy(visibleMealTypes = allMealTypes.toSet(), weekOverview = false))
                            },
                            label = { Text("All meals") }
                        )
                    }
                    item {
                        val dinnersOnly = config.visibleMealTypes == setOf("Dinner")
                        FilterChip(
                            selected = dinnersOnly,
                            onClick = {
                                // Anticipate need: Dinners-only pairs naturally with 7-day Week overview!
                                onChange(config.copy(visibleMealTypes = setOf("Dinner"), weekOverview = true))
                            },
                            label = { Text("Dinners only (7-day)") }
                        )
                    }
                    item {
                        val lunchDinner = config.visibleMealTypes == setOf("Lunch", "Dinner")
                        FilterChip(
                            selected = lunchDinner,
                            onClick = {
                                onChange(config.copy(visibleMealTypes = setOf("Lunch", "Dinner")))
                            },
                            label = { Text("Lunch & Dinner") }
                        )
                    }
                    item {
                        val noSnacks = config.visibleMealTypes == setOf("Breakfast", "Lunch", "Dinner")
                        FilterChip(
                            selected = noSnacks,
                            onClick = {
                                onChange(config.copy(visibleMealTypes = setOf("Breakfast", "Lunch", "Dinner")))
                            },
                            label = { Text("Hide snacks") }
                        )
                    }
                }
            }

            // Individual meal type toggles (Breakfast, Lunch, Dinner, Snack)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Visible meals", fontSize = 12.sp, color = PlanMuted, fontWeight = FontWeight.Medium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    allMealTypes.forEach { type ->
                        val isVisible = type in config.visibleMealTypes
                        FilterChip(
                            selected = isVisible,
                            onClick = {
                                val next = if (isVisible) {
                                    if (config.visibleMealTypes.size > 1) config.visibleMealTypes - type else config.visibleMealTypes
                                } else {
                                    config.visibleMealTypes + type
                                }
                                onChange(config.copy(visibleMealTypes = next))
                            },
                            leadingIcon = if (isVisible) {
                                { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            } else null,
                            label = { Text(type) }
                        )
                    }
                }
            }

            // Layout toggle: Day view vs 7-day Week overview
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Layout", fontSize = 12.sp, color = PlanMuted, fontWeight = FontWeight.Medium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilterChip(
                        selected = !config.weekOverview,
                        onClick = { onChange(config.copy(weekOverview = false)) },
                        leadingIcon = { Icon(Icons.Default.CalendarViewDay, null, modifier = Modifier.size(16.dp)) },
                        label = { Text("Day view") }
                    )
                    FilterChip(
                        selected = config.weekOverview,
                        onClick = { onChange(config.copy(weekOverview = true)) },
                        leadingIcon = { Icon(Icons.Default.CalendarViewWeek, null, modifier = Modifier.size(16.dp)) },
                        label = { Text("Week overview") }
                    )
                }
            }

            HorizontalDivider(color = PlanOutlineSubtle)

            // Density toggles to make the screen as minimalist as desired
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onChange(config.copy(showCardMacros = !config.showCardMacros)) },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Calories & protein on cards", fontSize = 14.sp, color = PlanInk)
                    Text("Turn off for clean title-only meal cards", fontSize = 12.sp, color = PlanMuted)
                }
                Switch(
                    checked = config.showCardMacros,
                    onCheckedChange = { onChange(config.copy(showCardMacros = it)) }
                )
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onChange(config.copy(showDailyTargets = !config.showDailyTargets)) },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Daily nutrition summary", fontSize = 14.sp, color = PlanInk)
                    Text("Show daily calorie & protein totals above meals", fontSize = 12.sp, color = PlanMuted)
                }
                Switch(
                    checked = config.showDailyTargets,
                    onCheckedChange = { onChange(config.copy(showDailyTargets = it)) }
                )
            }
        }
    }
}

@Composable
private fun SwapMealDialog(
    slotDate: String,
    slotType: String,
    currentMeal: Meal?,
    recipes: List<Recipe>,
    busy: Boolean,
    defaultServings: Int,
    onDismiss: () -> Unit,
    onQuickRotate: () -> Unit,
    onGenerateAi: () -> Unit,
    onSelectRecipe: (Recipe) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var filterMode by remember { mutableStateOf("Slot") } // "Slot", "Favorites", "All"

    val eligible = remember(recipes) {
        recipes.filter { !it.hasExcludedFoods() && it.ingredients.isNotEmpty() && it.steps.isNotEmpty() }
    }
    val filtered = remember(eligible, query, filterMode, slotType) {
        val q = query.trim().lowercase()
        val base = when (filterMode) {
            "Slot" -> eligible.filter { recipeMatchesMealSlot(it, slotType) }.ifEmpty { eligible }
            "Favorites" -> eligible.filter { it.isFavorite || it.rating >= 4 }.ifEmpty { eligible }
            else -> eligible
        }
        if (q.isBlank()) base
        else base.filter { r ->
            r.title.lowercase().contains(q) ||
                r.category.lowercase().contains(q) ||
                r.ingredients.any { it.lowercase().contains(q) }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PlanPanel,
        title = {
            Text(
                if (currentMeal != null) "Swap ${slotType.lowercase()}" else "Choose ${slotType.lowercase()}",
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    if (eligible.size >= 2) {
                        FilledTonalButton(
                            onClick = onQuickRotate,
                            enabled = !busy,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Default.Autorenew, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Surprise me", fontSize = 12.sp, maxLines = 1)
                        }
                    }
                    OutlinedButton(
                        onClick = onGenerateAi,
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.AutoAwesome, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("New with AI", fontSize = 12.sp, maxLines = 1)
                    }
                }

                if (eligible.isNotEmpty()) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Search ${eligible.size} saved recipes…", fontSize = 13.sp) },
                        leadingIcon = { Icon(Icons.Default.Search, null, modifier = Modifier.size(18.dp)) },
                        trailingIcon = if (query.isNotBlank()) {
                            {
                                IconButton(onClick = { query = "" }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Default.Close, "Clear search", modifier = Modifier.size(16.dp))
                                }
                            }
                        } else null,
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Slot" to slotType, "Favorites" to "Favorites", "All" to "All").forEach { (mode, label) ->
                            FilterChip(
                                selected = filterMode == mode,
                                onClick = { filterMode = mode },
                                label = { Text(label, fontSize = 12.sp) }
                            )
                        }
                    }

                    if (filtered.isEmpty()) {
                        Text(
                            "No matching recipes found.",
                            color = PlanMuted,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(vertical = 12.dp)
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                                .heightIn(max = 260.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            items(filtered, key = { it.id }) { recipe ->
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { onSelectRecipe(recipe) }
                                        .padding(horizontal = 8.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        recipe.title,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = PlanInk,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val meta = buildList {
                                        if (recipe.category.isNotBlank()) add(recipe.category)
                                        if (recipe.calories > 0) add("${recipe.calories} kcal · ${recipe.protein}g P")
                                    }.joinToString(" · ")
                                    if (meta.isNotBlank()) {
                                        Text(meta, fontSize = 11.sp, color = PlanMuted, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Text(
                        "No saved recipes with ingredients and steps yet.",
                        color = PlanMuted,
                        fontSize = 13.sp
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

private fun planWeekLabel(dates: List<String>): String {
    if (dates.isEmpty()) return ""
    val start = runCatching { LocalDate.parse(dates.first()) }.getOrNull() ?: return ""
    val end = runCatching { LocalDate.parse(dates.last()) }.getOrNull() ?: return ""
    return if (start.month == end.month) {
        "${start.format(DateTimeFormatter.ofPattern("MMM d"))} – ${end.dayOfMonth}"
    } else {
        "${start.format(DateTimeFormatter.ofPattern("MMM d"))} – ${end.format(DateTimeFormatter.ofPattern("MMM d"))}"
    }
}
