package com.example.savor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import java.time.LocalDate

private val AgentOlive = Color(0xFFA8C88E)
private val AgentTerracotta = Color(0xFFE39A77)
private val AgentInk = Color(0xFFE8EBE2)
private val AgentPanel = Color(0xFF1D231A)
private val AgentPanelRaised = Color(0xFF2A3326)
private val AgentMuted = Color(0xFFB4BCAE)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AgentScreen(
    modifier: Modifier,
    messages: List<ChatMessage>,
    draft: String,
    attachments: List<AgentAttachment>,
    busy: Boolean,
    activityLabel: String,
    status: String,
    pendingDeletion: PendingAgentDeletion?,
    recipes: List<Recipe>,
    bookNotes: List<BookNote>,
    recipeBooks: List<RecipeBook>,
    plan: List<Meal>,
    visibleWeekStart: LocalDate,
    nutritionDate: LocalDate,
    shopping: ShoppingListSnapshot,
    familyMembers: List<FamilyMember>,
    activeCookingContext: CookingChatContext?,
    onOpenActiveCooking: (() -> Unit)?,
    onDraftChange: (String) -> Unit,
    onAttachmentsChange: (List<AgentAttachment>) -> Unit,
    onPickPhotos: () -> Unit,
    onVoiceInput: () -> Unit,
    onConfirmDeletion: () -> Unit,
    onDismissDeletion: () -> Unit,
    onSend: () -> Unit
) {
    var showAttachDialog by remember { mutableStateOf(false) }
    var showDeleteDetails by remember(pendingDeletion) { mutableStateOf(false) }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size, busy) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    fun toggleAttachment(item: AgentAttachment) {
        val exists = attachments.any { it.key == item.key }
        onAttachmentsChange(if (exists) attachments.filterNot { it.key == item.key } else attachments + item)
    }

    Column(modifier.fillMaxSize()) {
        // Quick cooking session banner if a meal is open in Cook / Guide
        if (activeCookingContext != null) {
            val cookingAtt = AgentAttachment.ActiveCooking(activeCookingContext.label)
            val alreadyAttached = attachments.any { it.key == cookingAtt.key }
            Surface(color = AgentPanelRaised, modifier = Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Restaurant, contentDescription = null, tint = AgentOlive, modifier = Modifier.size(16.dp))
                    Text(
                        "Active: ${activeCookingContext.label}",
                        color = AgentInk,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (!alreadyAttached) {
                        TextButton(
                            onClick = { toggleAttachment(cookingAtt) },
                            enabled = !busy,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) { Text("Attach", fontSize = 12.sp) }
                    }
                    if (onOpenActiveCooking != null) {
                        TextButton(
                            onClick = onOpenActiveCooking,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) { Text("View", fontSize = 12.sp) }
                    }
                }
            }
        }

        if (messages.isEmpty()) {
            Column(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Savor Agent", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = AgentInk)
                Text(
                    "Manage your entire app from one place — search or bulk-edit your ${recipes.size} recipes, organize books & notes, build meal plans, update your shopping list, log food, or adjust calorie targets. Switch tabs anytime without losing your chat.",
                    color = AgentMuted,
                    fontSize = 13.sp
                )
                FilledTonalButton(onClick = { showAttachDialog = true }, enabled = !busy) {
                    Icon(Icons.Default.AddLink, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Attach books, recipes, plans, or photos")
                }
                Text("Try asking:", color = AgentMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "Plan this week from my cookbook",
                        "Organize uncategorized recipes",
                        "Check our daily calorie targets",
                        "Rebuild shopping list for this week",
                        "Log what I ate today"
                    ).forEach { suggestion ->
                        SuggestionChip(
                            onClick = { onDraftChange(suggestion) },
                            label = { Text(suggestion, fontSize = 12.sp) }
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(messages, key = { index, message -> "$index-${message.role}" }) { _, message ->
                    val isUser = message.role == "user"
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                    ) {
                        Surface(
                            color = if (isUser) AgentPanelRaised else AgentPanel,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.widthIn(max = 340.dp)
                        ) {
                            Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    if (isUser) "YOU" else "AGENT",
                                    color = if (isUser) AgentOlive else AgentTerracotta,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp,
                                    letterSpacing = 1.sp
                                )
                                val badges = remember(message) {
                                    if (message.attachments.isNotEmpty()) message.attachments
                                    else if (message.photoAttached) listOf("Photo(s)")
                                    else emptyList()
                                }
                                if (badges.isNotEmpty()) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        badges.forEach { badge ->
                                            Surface(
                                                color = AgentPanel,
                                                shape = RoundedCornerShape(8.dp)
                                            ) {
                                                Text(
                                                    badge,
                                                    color = AgentOlive,
                                                    fontSize = 11.sp,
                                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                                val formatted = remember(message) {
                                    if (isUser) AnnotatedString(message.text) else agentReplyWithLinks(message.text)
                                }
                                SelectionContainer {
                                    Text(formatted, color = AgentInk, fontSize = 14.sp)
                                }
                            }
                        }
                    }
                }
                if (busy) {
                    item(key = "agent-busy") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(vertical = 4.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = AgentOlive)
                            Text(
                                activityLabel.ifBlank { "Thinking…" },
                                color = AgentMuted,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }

        // Inline bulk deletion confirmation card
        if (pendingDeletion != null && !pendingDeletion.isEmpty) {
            Surface(
                color = AgentPanelRaised,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = AgentTerracotta, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Delete ${pendingDeletion.summaryLabel()}?",
                            fontWeight = FontWeight.SemiBold,
                            color = AgentInk,
                            fontSize = 14.sp,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { showDeleteDetails = !showDeleteDetails }) {
                            Text(if (showDeleteDetails) "Hide" else "Details", fontSize = 12.sp)
                        }
                    }
                    if (pendingDeletion.books.isNotEmpty()) {
                        Text(
                            "Deleting a book container keeps its recipes and notes unassigned.",
                            color = AgentMuted,
                            fontSize = 12.sp
                        )
                    }
                    if (showDeleteDetails) {
                        val lines = buildList {
                            pendingDeletion.books.forEach { add("Book: ${it.title}") }
                            pendingDeletion.recipes.forEach { add("Recipe: ${it.title}") }
                            pendingDeletion.notes.forEach { add("Note: ${it.title}") }
                        }
                        Column(Modifier.heightIn(max = 140.dp)) {
                            lines.take(12).forEach { line ->
                                Text("• $line", color = AgentMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (lines.size > 12) {
                                Text("…and ${lines.size - 12} more", color = AgentMuted, fontSize = 12.sp)
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = onDismissDeletion) { Text("Cancel") }
                        Spacer(Modifier.width(6.dp))
                        TextButton(onClick = onConfirmDeletion) {
                            Text("Delete (${pendingDeletion.totalCount})", color = AgentTerracotta, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        if (status.isNotBlank() && !busy && status != "Done") {
            Text(
                status,
                color = if (status.contains("error", true) || status.contains("key", true)) AgentTerracotta else AgentMuted,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp)
            )
        }

        // Composer + Attachment Chips
        Surface(color = AgentPanel) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                if (attachments.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                    ) {
                        items(attachments, key = { it.key }) { item ->
                            InputChip(
                                selected = true,
                                onClick = { if (!busy) onAttachmentsChange(attachments.filterNot { it.key == item.key }) },
                                label = { Text(item.chipLabel, fontSize = 12.sp) },
                                trailingIcon = {
                                    Icon(Icons.Default.Close, contentDescription = "Remove ${item.chipLabel}", modifier = Modifier.size(15.dp))
                                }
                            )
                        }
                        if (attachments.size >= 2) {
                            item(key = "clear-all-attachments") {
                                TextButton(
                                    onClick = { onAttachmentsChange(emptyList()) },
                                    enabled = !busy,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) { Text("Clear all", fontSize = 12.sp) }
                            }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    IconButton(onClick = { showAttachDialog = true }, enabled = !busy) {
                        Icon(Icons.Default.AddCircleOutline, contentDescription = "Attach context", tint = AgentOlive)
                    }
                    IconButton(onClick = onVoiceInput, enabled = !busy) {
                        Icon(Icons.Default.Mic, contentDescription = "Voice input", tint = AgentMuted)
                    }
                    OutlinedTextField(
                        value = draft,
                        onValueChange = onDraftChange,
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("Ask Agent or attach items…", fontSize = 14.sp) },
                        maxLines = 4,
                        shape = RoundedCornerShape(18.dp)
                    )
                    IconButton(
                        onClick = onSend,
                        enabled = !busy && (draft.isNotBlank() || attachments.isNotEmpty())
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = AgentOlive)
                    }
                }
            }
        }
    }

    if (showAttachDialog) {
        AttachContextDialog(
            currentAttachments = attachments,
            recipes = recipes,
            bookNotes = bookNotes,
            recipeBooks = recipeBooks,
            plan = plan,
            visibleWeekStart = visibleWeekStart,
            nutritionDate = nutritionDate,
            shopping = shopping,
            familyMembers = familyMembers,
            activeCookingContext = activeCookingContext,
            onAttachmentsChange = onAttachmentsChange,
            onPickPhotos = {
                showAttachDialog = false
                onPickPhotos()
            },
            onDismiss = { showAttachDialog = false }
        )
    }
}

@Composable
private fun AttachContextDialog(
    currentAttachments: List<AgentAttachment>,
    recipes: List<Recipe>,
    bookNotes: List<BookNote>,
    recipeBooks: List<RecipeBook>,
    plan: List<Meal>,
    visibleWeekStart: LocalDate,
    nutritionDate: LocalDate,
    shopping: ShoppingListSnapshot,
    familyMembers: List<FamilyMember>,
    activeCookingContext: CookingChatContext?,
    onAttachmentsChange: (List<AgentAttachment>) -> Unit,
    onPickPhotos: () -> Unit,
    onDismiss: () -> Unit
) {
    var tab by remember { mutableStateOf("Books") }
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<String?>(null) }

    val selectedKeys = remember(currentAttachments) { currentAttachments.map { it.key }.toSet() }

    fun toggle(item: AgentAttachment) {
        if (item.key in selectedKeys) {
            onAttachmentsChange(currentAttachments.filterNot { it.key == item.key })
        } else {
            onAttachmentsChange(currentAttachments + item)
        }
    }

    fun addMany(items: List<AgentAttachment>) {
        val byKey = currentAttachments.associateBy { it.key }.toMutableMap()
        items.forEach { byKey[it.key] = it }
        onAttachmentsChange(byKey.values.toList())
    }

    val categories = remember(recipes) {
        recipes.mapNotNull { it.category.trim().takeIf(String::isNotEmpty) }.distinct().sorted()
    }

    val filteredRecipes = remember(recipes, searchQuery, selectedCategory) {
        val q = searchQuery.trim()
        recipes.filter { r ->
            val matchCat = selectedCategory == null ||
                (selectedCategory == "Uncategorized" && r.category.isBlank()) ||
                r.category.equals(selectedCategory, ignoreCase = true)
            val matchQ = q.isEmpty() ||
                r.title.contains(q, ignoreCase = true) ||
                r.category.contains(q, ignoreCase = true) ||
                r.tags.any { it.contains(q, ignoreCase = true) } ||
                r.ingredients.any { it.contains(q, ignoreCase = true) }
            matchCat && matchQ
        }
    }

    val filteredNotes = remember(bookNotes, searchQuery) {
        filterBookNotes(bookNotes, searchQuery)
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = AgentPanel,
            modifier = Modifier.fillMaxWidth().heightIn(max = 620.dp)
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Attach context (${currentAttachments.size})",
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        color = AgentInk,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onDismiss) { Text("Done") }
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "Books" to "Books (${recipeBooks.size})",
                        "Recipes" to "Recipes (${recipes.size})",
                        "Notes" to "Notes (${bookNotes.size})",
                        "More" to "Plan, Shop & Photos"
                    ).forEach { (key, label) ->
                        item(key = key) {
                            FilterChip(
                                selected = tab == key,
                                onClick = { tab = key },
                                label = { Text(label, fontSize = 12.sp) }
                            )
                        }
                    }
                }

                when (tab) {
                    "Books" -> {
                        Text(
                            "Attaching a book gives the Agent its structure, chapter counts, and ID without overloading context.",
                            color = AgentMuted,
                            fontSize = 12.sp
                        )
                        LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(recipeBooks, key = { "att-book-${it.id}" }) { book ->
                                val rCount = recipes.count { it.bookId == book.id }
                                val nCount = bookNotes.count { it.bookId == book.id }
                                val att = AgentAttachment.Book(book.id, book.title)
                                AttachmentCheckRow(
                                    title = book.title,
                                    subtitle = "$rCount recipes · $nCount notes" + (if (book.subtitle.isNotBlank()) " · ${book.subtitle}" else ""),
                                    checked = att.key in selectedKeys,
                                    onToggle = { toggle(att) }
                                )
                            }
                            val unassignedR = recipes.count { it.bookId == null }
                            val unassignedN = bookNotes.count { it.bookId == null }
                            if (unassignedR > 0 || unassignedN > 0) {
                                item(key = "att-book-unassigned") {
                                    val att = AgentAttachment.Book(null, "Unassigned items")
                                    AttachmentCheckRow(
                                        title = "Unassigned items (no book)",
                                        subtitle = "$unassignedR recipes · $unassignedN notes",
                                        checked = att.key in selectedKeys,
                                        onToggle = { toggle(att) }
                                    )
                                }
                            }
                            if (recipeBooks.isEmpty() && unassignedR == 0 && unassignedN == 0) {
                                item { Text("No recipe books or items yet.", color = AgentMuted, fontSize = 13.sp) }
                            }
                        }
                    }

                    "Recipes" -> {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("Search ${recipes.size} recipes…") },
                            singleLine = true,
                            trailingIcon = {
                                if (searchQuery.isNotBlank()) {
                                    IconButton(onClick = { searchQuery = "" }) {
                                        Icon(Icons.Default.Close, contentDescription = "Clear search")
                                    }
                                }
                            }
                        )
                        if (categories.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                item {
                                    FilterChip(
                                        selected = selectedCategory == null,
                                        onClick = { selectedCategory = null },
                                        label = { Text("All", fontSize = 11.sp) }
                                    )
                                }
                                items(categories) { cat ->
                                    FilterChip(
                                        selected = selectedCategory == cat,
                                        onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                                        label = { Text(cat, fontSize = 11.sp) }
                                    )
                                }
                                if (recipes.any { it.category.isBlank() }) {
                                    item {
                                        FilterChip(
                                            selected = selectedCategory == "Uncategorized",
                                            onClick = { selectedCategory = if (selectedCategory == "Uncategorized") null else "Uncategorized" },
                                            label = { Text("Uncategorized", fontSize = 11.sp) }
                                        )
                                    }
                                }
                            }
                        }
                        if (filteredRecipes.isNotEmpty()) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("${filteredRecipes.size} matching", color = AgentMuted, fontSize = 12.sp)
                                TextButton(
                                    onClick = {
                                        addMany(filteredRecipes.map { AgentAttachment.RecipeItem(it.id, it.title) })
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text("Attach all matching (${filteredRecipes.size})", fontSize = 12.sp)
                                }
                            }
                        }
                        LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            items(filteredRecipes, key = { "att-recipe-${it.id}" }) { recipe ->
                                val att = AgentAttachment.RecipeItem(recipe.id, recipe.title)
                                val sub = listOfNotNull(
                                    recipe.category.ifBlank { "Uncategorized" },
                                    recipe.pageNumber?.let { "p. $it" },
                                    recipe.calories.takeIf { it > 0 }?.let { "≈$it kcal" }
                                ).joinToString(" · ")
                                AttachmentCheckRow(
                                    title = recipe.title,
                                    subtitle = sub,
                                    checked = att.key in selectedKeys,
                                    onToggle = { toggle(att) }
                                )
                            }
                        }
                    }

                    "Notes" -> {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("Search note & tips pages…") },
                            singleLine = true
                        )
                        LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            items(filteredNotes, key = { "att-note-${it.id}" }) { note ->
                                val att = AgentAttachment.NoteItem(note.id, note.title)
                                AttachmentCheckRow(
                                    title = note.title,
                                    subtitle = listOfNotNull(note.section, note.pageNumber?.let { "p. $it" }).joinToString(" · "),
                                    checked = att.key in selectedKeys,
                                    onToggle = { toggle(att) }
                                )
                            }
                            if (filteredNotes.isEmpty()) {
                                item { Text("No matching note pages.", color = AgentMuted, fontSize = 13.sp) }
                            }
                        }
                    }

                    "More" -> {
                        val today = LocalDate.now().toString()
                        val weekEnd = visibleWeekStart.plusDays(6).toString()
                        val weekMeals = remember(plan, visibleWeekStart) {
                            val s = visibleWeekStart.toString()
                            plan.filter { it.date >= s && it.date <= weekEnd }
                        }
                        LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            item {
                                FilledTonalButton(onClick = onPickPhotos, modifier = Modifier.fillMaxWidth()) {
                                    Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Attach photos from gallery")
                                }
                            }
                            if (activeCookingContext != null) {
                                item {
                                    val att = AgentAttachment.ActiveCooking(activeCookingContext.label)
                                    AttachmentCheckRow(
                                        title = "Active cooking: ${activeCookingContext.label}",
                                        subtitle = "Current recipe, servings & step progress",
                                        checked = att.key in selectedKeys,
                                        onToggle = { toggle(att) }
                                    )
                                }
                            }
                            item {
                                val todayAtt = AgentAttachment.PlanRange("Today ($today)", today, today)
                                AttachmentCheckRow(
                                    title = "Today's Meal Plan ($today)",
                                    subtitle = "${plan.count { it.date == today }} planned meals",
                                    checked = todayAtt.key in selectedKeys,
                                    onToggle = { toggle(todayAtt) }
                                )
                            }
                            item {
                                val weekAtt = AgentAttachment.PlanRange("Week of $visibleWeekStart", visibleWeekStart.toString(), weekEnd)
                                AttachmentCheckRow(
                                    title = "Visible Week Plan ($visibleWeekStart – $weekEnd)",
                                    subtitle = "${weekMeals.size} planned meals",
                                    checked = weekAtt.key in selectedKeys,
                                    onToggle = { toggle(weekAtt) }
                                )
                            }
                            item {
                                val shopItems = shopping.structuredItems()
                                val shopAtt = AgentAttachment.ShoppingList
                                AttachmentCheckRow(
                                    title = "Current Shopping List",
                                    subtitle = "${shopItems.size} items (${shopItems.count { !it.checked }} unchecked)",
                                    checked = shopAtt.key in selectedKeys,
                                    onToggle = { toggle(shopAtt) }
                                )
                            }
                            item {
                                val nutAtt = AgentAttachment.NutritionDay(nutritionDate.toString())
                                AttachmentCheckRow(
                                    title = "Food Log ($nutritionDate)",
                                    subtitle = "Logged foods, macros & planned meals for this date",
                                    checked = nutAtt.key in selectedKeys,
                                    onToggle = { toggle(nutAtt) }
                                )
                            }
                            item {
                                val famAtt = AgentAttachment.FamilyGoals
                                AttachmentCheckRow(
                                    title = "Family Members & Calorie Goals",
                                    subtitle = "${familyMembers.size} member(s) configured",
                                    checked = famAtt.key in selectedKeys,
                                    onToggle = { toggle(famAtt) }
                                )
                            }
                            if (weekMeals.isNotEmpty()) {
                                item {
                                    Text(
                                        "Specific planned meals this week:",
                                        color = AgentMuted,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(top = 6.dp)
                                    )
                                }
                                items(weekMeals, key = { "att-meal-${it.id}" }) { meal ->
                                    val att = AgentAttachment.PlannedMealItem(meal.id, "${meal.date} ${meal.type}: ${meal.title}")
                                    AttachmentCheckRow(
                                        title = "${meal.date} · ${meal.type}",
                                        subtitle = "${meal.title} (${meal.calories} kcal)",
                                        checked = att.key in selectedKeys,
                                        onToggle = { toggle(att) }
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

@Composable
private fun AttachmentCheckRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onToggle: () -> Unit
) {
    Surface(
        color = if (checked) AgentPanelRaised else Color.Transparent,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onToggle)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = checked, onCheckedChange = { onToggle() })
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(title, color = AgentInk, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotBlank()) {
                    Text(subtitle, color = AgentMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

internal fun agentReplyWithLinks(text: String) = buildAnnotatedString {
    append(text)
    Regex("^https?://[^\\s<>]+$", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)).findAll(text).forEach { match ->
        addLink(
            LinkAnnotation.Url(match.value, TextLinkStyles(style = SpanStyle(color = AgentOlive, textDecoration = TextDecoration.Underline))),
            match.range.first,
            match.range.last + 1
        )
    }
}
