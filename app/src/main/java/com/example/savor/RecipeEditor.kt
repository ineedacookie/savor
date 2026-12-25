package com.example.savor

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun RecipeFixDialog(recipe: Recipe, onDismiss: () -> Unit, onSave: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Review recipe changes") },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(recipe.title, fontWeight = FontWeight.SemiBold)
                Text("Ingredients · ${recipe.servings} servings", fontWeight = FontWeight.Medium)
                recipe.ingredients.forEach { Text("• $it") }
                Text("Method", fontWeight = FontWeight.Medium)
                recipe.steps.forEachIndexed { index, step -> Text("${index + 1}. $step") }
                Text("Nutrition per serving", fontWeight = FontWeight.Medium)
                val nutrition = recipe.nutritionValues()
                Text(nutrition.entries.joinToString(" · ") { (field, value) ->
                    val amount = recipe.estimatedNutrition.nutritionAmount(field, value)
                    if (field == "calories") "$amount kcal" else "$amount g $field"
                })
            }
        },
        confirmButton = { TextButton(onClick = onSave) { Text("Save changes") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecipeEditor(
    recipe: Recipe?,
    books: List<RecipeBook> = emptyList(),
    defaultBookId: Long? = null,
    otherRecipes: List<Recipe> = emptyList(),
    onMergeWith: ((source: Recipe, deleteSource: Boolean) -> Unit)? = null,
    onSave: (Recipe) -> Unit,
    onDelete: (Recipe) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember(recipe?.id) { mutableStateOf(recipe?.title.orEmpty()) }
    var bookId by remember(recipe?.id, defaultBookId) { mutableStateOf(recipe?.bookId ?: defaultBookId) }
    var category by remember(recipe?.id) { mutableStateOf(recipe?.category.orEmpty()) }
    var cuisine by remember(recipe?.id) { mutableStateOf(recipe?.cuisine ?: "") }
    var servings by remember(recipe?.id) { mutableStateOf((recipe?.servings ?: 2).toString()) }
    var prepTime by remember(recipe?.id) { mutableStateOf(recipe?.prepTimeMinutes?.takeIf { it > 0 }?.toString().orEmpty()) }
    var cookTime by remember(recipe?.id) { mutableStateOf(recipe?.cookTimeMinutes?.takeIf { it > 0 }?.toString().orEmpty()) }
    var pageNumber by remember(recipe?.id) { mutableStateOf(recipe?.pageNumber?.toString().orEmpty()) }
    var tagsText by remember(recipe?.id) { mutableStateOf(recipe?.tags?.joinToString(", ").orEmpty()) }
    var ingredients by remember(recipe?.id) { mutableStateOf(recipe?.ingredients?.joinToString("\n").orEmpty()) }
    var steps by remember(recipe?.id) { mutableStateOf(recipe?.steps?.joinToString("\n").orEmpty()) }
    var tips by remember(recipe?.id) { mutableStateOf(recipe?.tips.orEmpty()) }
    var note by remember(recipe?.id) { mutableStateOf(recipe?.note.orEmpty()) }
    var isFavorite by remember(recipe?.id) { mutableStateOf(recipe?.isFavorite ?: false) }
    var showNutrition by remember(recipe?.id) { mutableStateOf(false) }
    val originalNutrition = recipe?.nutritionValues().orEmpty()
    val estimated = recipe?.estimatedNutrition.orEmpty()
    fun initialAmount(field: String) = originalNutrition[field]?.toString().orEmpty()
    fun label(field: String, text: String, amount: String) =
        if (field in estimated && amount.toIntOrNull() == originalNutrition[field]) "$text · ≈ estimated" else text
    var calories by remember(recipe?.id) { mutableStateOf(initialAmount("calories")) }
    var protein by remember(recipe?.id) { mutableStateOf(initialAmount("protein")) }
    var carbs by remember(recipe?.id) { mutableStateOf(initialAmount("carbs")) }
    var fat by remember(recipe?.id) { mutableStateOf(initialAmount("fat")) }
    var fiber by remember(recipe?.id) { mutableStateOf(initialAmount("fiber")) }
    var confirmDelete by remember(recipe?.id) { mutableStateOf(false) }
    var showMergePicker by remember(recipe?.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(if (recipe == null) "Add recipe" else "Edit recipe", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(title, { title = it }, label = { Text("Name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        if (books.isNotEmpty()) {
            Text("Recipe Book", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FilterChip(selected = bookId == null, onClick = { bookId = null }, label = { Text("None") })
                books.forEach { book ->
                    FilterChip(selected = bookId == book.id, onClick = { bookId = book.id }, label = { Text(book.title) })
                }
            }
        }
        OutlinedTextField(category, { category = it }, label = { Text("Chapter / Category") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            defaultBookCategories.forEach { suggestion ->
                FilterChip(
                    selected = category.equals(suggestion, ignoreCase = true),
                    onClick = { category = if (category.equals(suggestion, ignoreCase = true)) "" else suggestion },
                    label = { Text(suggestion) }
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(cuisine, { cuisine = it }, label = { Text("Cuisine") }, modifier = Modifier.weight(1f), singleLine = true)
            OutlinedTextField(servings, { servings = it.filter(Char::isDigit) }, label = { Text("Servings") }, modifier = Modifier.weight(0.7f), singleLine = true)
            OutlinedTextField(pageNumber, { pageNumber = it.filter(Char::isDigit) }, label = { Text("Page #") }, modifier = Modifier.weight(0.7f), singleLine = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(prepTime, { prepTime = it.filter(Char::isDigit) }, label = { Text("Prep (min)") }, modifier = Modifier.weight(1f), singleLine = true)
            OutlinedTextField(cookTime, { cookTime = it.filter(Char::isDigit) }, label = { Text("Cook (min)") }, modifier = Modifier.weight(1f), singleLine = true)
        }
        OutlinedTextField(tagsText, { tagsText = it }, label = { Text("Tags (comma-separated)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(ingredients, { ingredients = it }, label = { Text("Ingredients (one per line)") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
        OutlinedTextField(steps, { steps = it }, label = { Text("Method (one step per line)") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
        OutlinedTextField(tips, { tips = it }, label = { Text("Tips & Tricks") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
        OutlinedTextField(note, { note = it }, label = { Text("Notes") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
        FilterChip(selected = isFavorite, onClick = { isFavorite = !isFavorite }, label = { Text(if (isFavorite) "Favorite ★" else "Mark as favorite") })
        if (recipe != null && otherRecipes.isNotEmpty() && onMergeWith != null) {
            TextButton(onClick = { showMergePicker = true }) {
                Text("Merge another page / recipe into this one")
            }
        }
        TextButton(onClick = { showNutrition = !showNutrition }) { Text(if (showNutrition) "Hide nutrition" else "Add / edit nutrition (optional)") }
        if (showNutrition) {
            OutlinedTextField(calories, { calories = it.filter(Char::isDigit) }, label = { Text(label("calories", "Calories (kcal)", calories)) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(protein, { protein = it.filter(Char::isDigit) }, label = { Text(label("protein", "Protein (g)", protein)) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(carbs, { carbs = it.filter(Char::isDigit) }, label = { Text(label("carbs", "Carbohydrates (g)", carbs)) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(fat, { fat = it.filter(Char::isDigit) }, label = { Text(label("fat", "Fat (g)", fat)) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(fiber, { fiber = it.filter(Char::isDigit) }, label = { Text(label("fiber", "Fiber (g)", fiber)) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onDismiss) { Text("Cancel") }
            Button(onClick = {
                val cleanIngredients = ingredients.lines().map(String::trim).filter(String::isNotEmpty)
                val cleanSteps = steps.lines().map(String::trim).filter(String::isNotEmpty)
                val cleanTags = tagsText.split(",").map(String::trim).filter(String::isNotEmpty).distinct()
                val entered = mapOf("calories" to calories, "protein" to protein, "carbs" to carbs, "fat" to fat, "fiber" to fiber)
                    .mapNotNull { (field, text) -> text.toIntOrNull()?.let { field to it } }.toMap()
                val keptEstimates = estimated.filterTo(mutableSetOf()) { field -> entered[field] == originalNutrition[field] }
                onSave(Recipe(
                    id = recipe?.id ?: 0,
                    title = title.trim(),
                    cuisine = cuisine.trim().ifBlank { "Other" },
                    servings = servings.toIntOrNull()?.coerceAtLeast(1) ?: 1,
                    ingredients = cleanIngredients,
                    steps = cleanSteps,
                    rating = recipe?.rating ?: 0,
                    note = note.trim(),
                    category = category.trim(),
                    tags = cleanTags,
                    prepTimeMinutes = prepTime.toIntOrNull() ?: 0,
                    cookTimeMinutes = cookTime.toIntOrNull() ?: 0,
                    tips = tips.trim(),
                    pageNumber = pageNumber.toIntOrNull(),
                    isFavorite = isFavorite,
                    createdAt = recipe?.createdAt ?: System.currentTimeMillis(),
                    bookId = bookId
                ).withNutrition(entered - keptEstimates)
                    .withNutrition(entered.filterKeys { it in keptEstimates }, estimated = true))
            }, enabled = title.isNotBlank()) { Text("Save") }
            if (recipe != null) TextButton(onClick = { confirmDelete = true }) { Text("Delete") }
        }
    }
    if (confirmDelete && recipe != null) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete recipe?") },
        text = { Text("${recipe.title} will be removed from your collection.") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete(recipe) }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
    )
    if (showMergePicker && recipe != null && onMergeWith != null) {
        var search by remember { mutableStateOf("") }
        var deleteSource by remember { mutableStateOf(true) }
        val candidates = remember(otherRecipes, search) {
            if (search.isBlank()) otherRecipes else otherRecipes.filter { it.title.contains(search, true) }
        }
        AlertDialog(
            onDismissRequest = { showMergePicker = false },
            title = { Text("Merge into \"${recipe.title}\"") },
            text = {
                Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(search, { search = it }, label = { Text("Search recipes") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Checkbox(deleteSource, { deleteSource = it })
                        Text("Remove merged recipe after combining")
                    }
                    candidates.forEach { candidate ->
                        TextButton(onClick = {
                            showMergePicker = false
                            onMergeWith(candidate, deleteSource)
                        }, modifier = Modifier.fillMaxWidth()) {
                            val page = candidate.pageNumber?.let { " (p. $it)" }.orEmpty()
                            Text("${candidate.title}$page — ${candidate.ingredients.size} ing, ${candidate.steps.size} steps")
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showMergePicker = false }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BookNoteEditor(
    note: BookNote?,
    books: List<RecipeBook> = emptyList(),
    defaultBookId: Long? = null,
    otherNotes: List<BookNote> = emptyList(),
    onMergeWith: ((source: BookNote, deleteSource: Boolean) -> Unit)? = null,
    onSave: (BookNote) -> Unit,
    onDelete: (BookNote) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember(note?.id) { mutableStateOf(note?.title.orEmpty()) }
    var bookId by remember(note?.id, defaultBookId) { mutableStateOf(note?.bookId ?: defaultBookId) }
    var section by remember(note?.id) { mutableStateOf(note?.section ?: "Tips & Tricks") }
    var content by remember(note?.id) { mutableStateOf(note?.content.orEmpty()) }
    var pageNumber by remember(note?.id) { mutableStateOf(note?.pageNumber?.toString().orEmpty()) }
    var tagsText by remember(note?.id) { mutableStateOf(note?.tags?.joinToString(", ").orEmpty()) }
    var isPinned by remember(note?.id) { mutableStateOf(note?.isPinned ?: false) }
    var confirmDelete by remember(note?.id) { mutableStateOf(false) }
    var showMergePicker by remember(note?.id) { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(if (note == null) "Add text page / note" else "Edit text page / note", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(title, { title = it }, label = { Text("Page title") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        if (books.isNotEmpty()) {
            Text("Recipe Book", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FilterChip(selected = bookId == null, onClick = { bookId = null }, label = { Text("None") })
                books.forEach { book ->
                    FilterChip(selected = bookId == book.id, onClick = { bookId = book.id }, label = { Text(book.title) })
                }
            }
        }
        OutlinedTextField(section, { section = it }, label = { Text("Section") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            (defaultNoteSections + defaultBookCategories).distinct().forEach { suggestion ->
                FilterChip(
                    selected = section.equals(suggestion, ignoreCase = true),
                    onClick = { section = suggestion },
                    label = { Text(suggestion) }
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(pageNumber, { pageNumber = it.filter(Char::isDigit) }, label = { Text("Page #") }, modifier = Modifier.weight(0.5f), singleLine = true)
            OutlinedTextField(tagsText, { tagsText = it }, label = { Text("Tags (comma-separated)") }, modifier = Modifier.weight(1f), singleLine = true)
        }
        OutlinedTextField(content, { content = it }, label = { Text("Content (tips, tricks, notes, conversions…)") }, modifier = Modifier.fillMaxWidth(), minLines = 6)
        FilterChip(selected = isPinned, onClick = { isPinned = !isPinned }, label = { Text(if (isPinned) "Pinned to top" else "Pin to top") })
        if (note != null && otherNotes.isNotEmpty() && onMergeWith != null) {
            TextButton(onClick = { showMergePicker = true }) {
                Text("Merge another note page into this one")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onDismiss) { Text("Cancel") }
            Button(onClick = {
                val cleanTags = tagsText.split(",").map(String::trim).filter(String::isNotEmpty).distinct()
                onSave(BookNote(
                    id = note?.id ?: 0,
                    title = title.trim(),
                    section = section.trim().ifBlank { "Tips & Tricks" },
                    content = content.trim(),
                    pageNumber = pageNumber.toIntOrNull(),
                    tags = cleanTags,
                    isPinned = isPinned,
                    updatedAt = System.currentTimeMillis(),
                    bookId = bookId
                ))
            }, enabled = title.isNotBlank() && content.isNotBlank()) { Text("Save") }
            if (note != null) TextButton(onClick = { confirmDelete = true }) { Text("Delete") }
        }
    }
    if (confirmDelete && note != null) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete page?") },
        text = { Text("${note.title} will be removed from your recipe book.") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete(note) }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
    )
    if (showMergePicker && note != null && onMergeWith != null) {
        var search by remember { mutableStateOf("") }
        var deleteSource by remember { mutableStateOf(true) }
        val candidates = remember(otherNotes, search) {
            if (search.isBlank()) otherNotes else otherNotes.filter { it.title.contains(search, true) }
        }
        AlertDialog(
            onDismissRequest = { showMergePicker = false },
            title = { Text("Merge into \"${note.title}\"") },
            text = {
                Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(search, { search = it }, label = { Text("Search note pages") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Checkbox(deleteSource, { deleteSource = it })
                        Text("Remove merged note after combining")
                    }
                    candidates.forEach { candidate ->
                        TextButton(onClick = {
                            showMergePicker = false
                            onMergeWith(candidate, deleteSource)
                        }, modifier = Modifier.fillMaxWidth()) {
                            val page = candidate.pageNumber?.let { " (p. $it)" }.orEmpty()
                            Text("${candidate.title}$page — ${candidate.section}")
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showMergePicker = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun RecipeBookEditor(
    book: RecipeBook?,
    onSave: (RecipeBook) -> Unit,
    onDelete: (RecipeBook) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember(book?.id) { mutableStateOf(book?.title.orEmpty()) }
    var subtitle by remember(book?.id) { mutableStateOf(book?.subtitle.orEmpty()) }
    var description by remember(book?.id) { mutableStateOf(book?.description.orEmpty()) }
    var confirmDelete by remember(book?.id) { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(if (book == null) "New recipe book" else "Edit recipe book", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(title, { title = it }, label = { Text("Book title") }, placeholder = { Text("e.g. Grandma's Cookbook") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(subtitle, { subtitle = it }, label = { Text("Subtitle (optional)") }, placeholder = { Text("e.g. Family Favorites & Baking Tips") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(description, { description = it }, label = { Text("Description (optional)") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onDismiss) { Text("Cancel") }
            Button(onClick = {
                onSave(RecipeBook(
                    id = book?.id ?: 0,
                    title = title.trim(),
                    subtitle = subtitle.trim(),
                    description = description.trim(),
                    createdAt = book?.createdAt ?: System.currentTimeMillis()
                ))
            }, enabled = title.isNotBlank()) { Text("Save") }
            if (book != null) TextButton(onClick = { confirmDelete = true }) { Text("Delete") }
        }
    }
    if (confirmDelete && book != null) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete recipe book?") },
        text = { Text("\"${book.title}\" will be deleted. Its recipes and note pages will stay in your collection.") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete(book) }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
    )
}

@Composable
fun AttachToBookDialog(
    book: RecipeBook,
    allRecipes: List<Recipe>,
    allNotes: List<BookNote>,
    onSave: (selectedRecipeIds: Set<Long>, selectedNoteIds: Set<Long>) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedRecipes by remember(book.id) { mutableStateOf(allRecipes.filter { it.bookId == book.id }.map { it.id }.toSet()) }
    var selectedNotes by remember(book.id) { mutableStateOf(allNotes.filter { it.bookId == book.id }.map { it.id }.toSet()) }
    var search by remember { mutableStateOf("") }
    val filteredRecipes = remember(allRecipes, search) {
        if (search.isBlank()) allRecipes else allRecipes.filter { it.title.contains(search, true) }
    }
    val filteredNotes = remember(allNotes, search) {
        if (search.isBlank()) allNotes else allNotes.filter { it.title.contains(search, true) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Attach to \"${book.title}\"") },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(search, { search = it }, label = { Text("Search recipes & notes") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (filteredRecipes.isEmpty() && filteredNotes.isEmpty()) {
                    Text("No recipes or note pages saved yet.")
                }
                if (filteredRecipes.isNotEmpty()) {
                    Text("Recipes (${selectedRecipes.size} selected)", fontWeight = FontWeight.SemiBold)
                    filteredRecipes.forEach { recipe ->
                        val checked = recipe.id in selectedRecipes
                        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Checkbox(checked = checked, onCheckedChange = {
                                selectedRecipes = if (checked) selectedRecipes - recipe.id else selectedRecipes + recipe.id
                            })
                            Text(recipe.title, modifier = Modifier.weight(1f))
                        }
                    }
                }
                if (filteredNotes.isNotEmpty()) {
                    Text("Notes & Tips Pages (${selectedNotes.size} selected)", fontWeight = FontWeight.SemiBold)
                    filteredNotes.forEach { note ->
                        val checked = note.id in selectedNotes
                        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Checkbox(checked = checked, onCheckedChange = {
                                selectedNotes = if (checked) selectedNotes - note.id else selectedNotes + note.id
                            })
                            Text(note.title, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(selectedRecipes, selectedNotes) }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
