package com.example.savor

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.speech.RecognizerIntent
import android.util.Base64
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val Olive = Color(0xFFA8C88E)
private val Cream = Color(0xFF11150F)
private val Terracotta = Color(0xFFE39A77)
private val Ink = Color(0xFFE8EBE2)
private val Panel = Color(0xFF1D231A)
private val PanelRaised = Color(0xFF2A3326)
private val Muted = Color(0xFFB4BCAE)
private val OnOlive = Color(0xFF202C1A)
private const val OPEN_FOOD_LOG = "com.example.savor.action.OPEN_FOOD_LOG"

class MainActivity : ComponentActivity() {
    private lateinit var settings: LocalSettings
    private var sharedMealText by mutableStateOf("")
    private var openFoodLog by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(17, 21, 15)
        window.navigationBarColor = android.graphics.Color.rgb(17, 21, 15)
        window.decorView.systemUiVisibility = 0
        val database = RecipeDatabase(this)
        settings = LocalSettings(this)
        sharedMealText = sharedTextFrom(intent)
        openFoodLog = intent.action == OPEN_FOOD_LOG
        setContent {
            SavorApp(database, settings, sharedMealText, onSharedTextUsed = { sharedMealText = "" },
                openFoodLog = openFoodLog, onFoodLogOpened = { openFoodLog = false })
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        sharedMealText = sharedTextFrom(intent)
        openFoodLog = intent.action == OPEN_FOOD_LOG
    }

    private fun sharedTextFrom(intent: Intent): String =
        if (settings.useSharedTextForPlanning && intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim()?.take(4000).orEmpty()
        } else ""
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SavorApp(
    database: RecipeDatabase,
    settings: LocalSettings,
    sharedMealText: String,
    onSharedTextUsed: () -> Unit,
    openFoodLog: Boolean,
    onFoodLogOpened: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val client = remember { GeminiClient(database, settings) }
    val foodLog = remember { FoodLog(context.applicationContext) }
    var nutritionDate by remember { mutableStateOf(LocalDate.now()) }
    var screen by remember { mutableStateOf("Plan") }
    var settingsReturnScreen by remember { mutableStateOf("Plan") }
    var chatReturnScreen by remember { mutableStateOf("Recipes") }
    var visibleWeekStart by remember { mutableStateOf(LocalDate.now().with(java.time.DayOfWeek.MONDAY)) }
    var recipeBooks by remember { mutableStateOf(database.allBooks()) }
    var selectedBookId by remember { mutableStateOf<Long?>(null) }
    var scanTargetBookId by remember { mutableStateOf<Long?>(null) }
    var recipes by remember { mutableStateOf(database.all()) }
    var bookNotes by remember { mutableStateOf(database.allNotes()) }
    var plan by remember { mutableStateOf(loadPlan(settings)) }
    var shopping by remember {
        mutableStateOf(runCatching { settings.shoppingListJson?.let(ShoppingListSnapshot::fromJson) }.getOrNull() ?: ShoppingListSnapshot())
    }
    val shoppingParts = shopping.parts
    var selectedDates by remember {
        val currentWeek = LocalDate.now().with(java.time.DayOfWeek.MONDAY)
        val currentWeekDates = (0..6).map { currentWeek.plusDays(it.toLong()).toString() }.toSet()
        val plannedDates = plan.map { it.date }.toSet()
        val defaultDates = plannedDates.intersect(currentWeekDates).ifEmpty { plannedDates }
        mutableStateOf(if (shopping.dates.isEmpty()) defaultDates else plannedDates.intersect(shopping.dates))
    }
    var selectedMeal by remember { mutableStateOf<Meal?>(null) }
    var recipeToPlan by remember { mutableStateOf<Pair<Recipe, Int>?>(null) }
    var recipeFixPreview by remember { mutableStateOf<Pair<Recipe, Recipe>?>(null) }
    var familyMembers by remember { mutableStateOf(settings.familyMembers) }
    var cookReturnScreen by remember { mutableStateOf("Plan") }
    var guideReturnScreen by remember { mutableStateOf("Cook") }
    var guideStepIndex by remember { mutableIntStateOf(0) }
    val guideCache = remember { mutableMapOf<List<Any>, List<CookingStep>>() }
    var confirmCopyWeek by remember { mutableStateOf(false) }
    var mealToReplace by remember { mutableStateOf<Meal?>(null) }
    var chooseRecipe by remember { mutableStateOf(false) }
    var activeShopPart by remember { mutableIntStateOf(0) }
    var prompt by remember { mutableStateOf(settings.stylePrompt) }
    var servings by remember { mutableIntStateOf(settings.servings) }
    var useSharedTextForPlanning by remember { mutableStateOf(settings.useSharedTextForPlanning) }
    var hasGeminiKey by remember { mutableStateOf(settings.hasGeminiKey) }
    var geminiModel by remember { mutableStateOf(settings.geminiModel) }
    var refineText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var expandedMealIds by remember { mutableStateOf(setOf<String>()) }
    var focusedDate by remember { mutableStateOf(LocalDate.now().toString()) }
    var chatDraft by remember { mutableStateOf("") }
    var inspectedRecipeDraft by remember { mutableStateOf<String?>(null) }
    var cookingChat by remember { mutableStateOf<CookingChatContext?>(null) }
    var chatFoodDate by remember { mutableStateOf<LocalDate?>(null) }
    val chatHistory = remember { ChatHistory(context) }
    var savedChatMessages by remember { mutableStateOf(chatHistory.load()) }
    var chatMessages by remember { mutableStateOf(emptyList<ChatMessage>()) }
    var useChatContext by remember { mutableStateOf(settings.useRecentChatContext) }
    var showChatMenu by remember { mutableStateOf(false) }
    var recipeToDelete by remember { mutableStateOf<Recipe?>(null) }
    var noteToDelete by remember { mutableStateOf<BookNote?>(null) }
    var attachedPhotos by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var showScanSetup by remember { mutableStateOf(false) }
    var scanDefaultCategory by remember { mutableStateOf("") }
    var scanAutoMergePages by remember { mutableStateOf(true) }
    var scanCombineSelectedAsOne by remember { mutableStateOf(false) }
    var scanSortByFilename by remember { mutableStateOf(true) }
    var scanProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var scanStats by remember { mutableStateOf("") }
    var scanSummary by remember { mutableStateOf<String?>(null) }
    var scanJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var showBookExportDialog by remember { mutableStateOf(false) }
    var pendingBookDocx by remember { mutableStateOf<ByteArray?>(null) }
    val cookingView = LocalView.current
    val isCooking = screen == "Cook" || screen == "Guide" || (screen == "Chat" && chatReturnScreen in listOf("Cook", "Guide"))
    DisposableEffect(cookingView, isCooking) {
        val previous = cookingView.keepScreenOn
        if (isCooking) cookingView.keepScreenOn = true
        onDispose { if (isCooking) cookingView.keepScreenOn = previous }
    }
    fun returnScreen() = when (screen) {
        "Settings" -> settingsReturnScreen
        "Chat" -> chatReturnScreen
        "Guide" -> guideReturnScreen
        else -> cookReturnScreen
    }
    BackHandler(screen in listOf("Settings", "Chat", "Guide", "Cook")) { screen = returnScreen() }
    val recipeCamera = remember(context) { RecipeCamera(context) }
    var photoRecipeId by rememberSaveable { mutableStateOf<Long?>(null) }
    var cameraFileName by rememberSaveable { mutableStateOf<String?>(null) }
    var cameraCookingState by rememberSaveable { mutableStateOf<String?>(null) }
    var mealToSaveForPhoto by remember { mutableStateOf<Meal?>(null) }
    var revealPhotoRecipeId by remember { mutableStateOf<Long?>(null) }
    var photoVersion by remember { mutableIntStateOf(0) }
    var savingPhoto by remember { mutableStateOf(false) }
    val cameraContract = remember { TakeRecipePhoto() }
    val cameraLauncher = rememberLauncherForActivityResult(cameraContract) { taken ->
        val recipeId = photoRecipeId
        val capture = cameraFileName?.let(recipeCamera::captureFile)
        val cookingState = cameraCookingState?.let(::JSONObject)
        photoRecipeId = null
        cameraFileName = null
        cameraCookingState = null
        if (cookingState != null && selectedMeal == null) {
            val meal = Meal.fromJson(cookingState.getJSONObject("meal"))
            selectedMeal = meal
            guideStepIndex = cookingState.getInt("step").coerceIn(0, meal.steps.lastIndex.coerceAtLeast(0))
            guideReturnScreen = cookingState.getString("guideReturn")
            cookReturnScreen = cookingState.getString("cookReturn")
            screen = cookingState.getString("screen")
        }
        if (!taken || recipeId == null || capture == null) {
            capture?.delete()
        } else {
            if (cookingState == null) {
                screen = "Recipes"
                revealPhotoRecipeId = recipeId
            }
            savingPhoto = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { database.savePhoto(recipeId, cameraPhotoJpeg(capture)) }
                    photoVersion++
                    if (cookingState != null) Toast.makeText(context, "Photo attached to recipe.", Toast.LENGTH_SHORT).show()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    Toast.makeText(context, "Couldn’t attach the recipe photo.", Toast.LENGTH_SHORT).show()
                } finally {
                    capture.delete()
                    savingPhoto = false
                }
            }
        }
    }
    fun takeRecipePhoto(recipeId: Long) {
        if (cameraFileName != null || savingPhoto) return
        try {
            val capture = recipeCamera.newCapture()
            photoRecipeId = recipeId
            cameraFileName = capture.name
            cameraCookingState = selectedMeal?.takeIf { screen == "Cook" || screen == "Guide" }?.let { meal ->
                JSONObject().put("meal", meal.toJson()).put("step", guideStepIndex).put("screen", screen)
                    .put("guideReturn", guideReturnScreen).put("cookReturn", cookReturnScreen).toString()
            }
            cameraLauncher.launch(recipeCamera.captureUri(capture))
        } catch (error: Exception) {
            cameraFileName?.let { recipeCamera.captureFile(it).delete() }
            photoRecipeId = null
            cameraFileName = null
            cameraCookingState = null
            val message = if (error is ActivityNotFoundException) "No camera app is available." else "Couldn’t open the camera."
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) attachedPhotos = (attachedPhotos + uris).distinct()
    }
    val batchScanPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { rawUris ->
        if (rawUris.isEmpty()) return@rememberLauncherForActivityResult
        if (!hasGeminiKey) {
            status = "Add your Google AI Studio API key to continue."
            settingsReturnScreen = screen
            screen = "Settings"
            return@rememberLauncherForActivityResult
        }
        scanJob?.cancel()
        val defaultCat = scanDefaultCategory.trim()
        val autoMerge = scanAutoMergePages
        val combineAsOne = scanCombineSelectedAsOne
        val sortByName = scanSortByFilename
        scanJob = scope.launch {
            val uris = if (sortByName && rawUris.size > 1) {
                withContext(Dispatchers.IO) {
                    rawUris.sortedWith { a, b -> naturalNameCompare(uriDisplayName(context, a), uriDisplayName(context, b)) }
                }
            } else rawUris
            var addedRecipes = 0
            var mergedPages = 0
            var addedNotes = 0
            var skipped = 0
            var errors = 0
            val details = mutableListOf<String>()
            scanProgress = 0 to uris.size
            scanStats = "Starting…"
            try {
                if (combineAsOne) {
                    val chunks = uris.chunked(5)
                    var processed = 0
                    chunks.forEachIndexed { chunkIdx, chunk ->
                        processed += chunk.size
                        scanProgress = processed to uris.size
                        scanStats = "Combining ${chunk.size} photo(s)… Recipes: $addedRecipes · Notes: $addedNotes"
                        try {
                            val encoded = chunk.map { encodeImage(context, it) }
                            val result = client.scanBookPages(encoded, defaultCat, scanTargetBookId)
                            if (result.recipes.isNotEmpty()) {
                                val (saved, existing) = withContext(Dispatchers.IO) { database.saveImported(result.recipes) }
                                addedRecipes += saved.size
                                if (existing.isNotEmpty()) skipped += existing.size
                            }
                            if (result.notes.isNotEmpty()) {
                                withContext(Dispatchers.IO) { result.notes.forEach { database.saveNote(it) } }
                                addedNotes += result.notes.size
                            }
                            if (result.recipes.isEmpty() && result.notes.isEmpty()) {
                                skipped++
                                result.skippedReason?.let { details += "Spread ${chunkIdx + 1}: $it" }
                            }
                            recipes = database.all()
                            bookNotes = database.allNotes()
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            errors++
                            details += "Spread ${chunkIdx + 1}: ${error.message ?: "Failed"}"
                        }
                    }
                } else {
                    var lastSavedRecipe: Recipe? = null
                    var lastSavedNote: BookNote? = null
                    uris.forEachIndexed { index, uri ->
                        scanProgress = (index + 1) to uris.size
                        scanStats = "Recipes: $addedRecipes · Merged: $mergedPages · Notes: $addedNotes · Skipped: ${skipped + errors}"
                        try {
                            val (b64, mime) = encodeImage(context, uri)
                            val result = client.scanBookPage(
                                imageBase64 = b64,
                                imageMimeType = mime,
                                defaultCategory = defaultCat,
                                defaultBookId = scanTargetBookId,
                                previousRecipe = if (autoMerge) lastSavedRecipe else null,
                                previousNote = if (autoMerge) lastSavedNote else null
                            )
                            var handledPage = false
                            if (autoMerge && result.recipeContinuation != null && lastSavedRecipe != null) {
                                val cont = result.recipeContinuation
                                val contRecipe = Recipe(
                                    title = lastSavedRecipe!!.title,
                                    ingredients = cont.ingredients,
                                    steps = cont.steps,
                                    tips = cont.tips,
                                    note = cont.note,
                                    tags = cont.tags,
                                    prepTimeMinutes = cont.prepTimeMinutes,
                                    cookTimeMinutes = cont.cookTimeMinutes
                                ).withNutrition(cont.reportedNutrition)
                                    .withNutrition(cont.estimatedNutrition, estimated = true)
                                val merged = lastSavedRecipe!!.mergeWith(contRecipe)
                                withContext(Dispatchers.IO) { database.save(merged) }
                                lastSavedRecipe = merged
                                mergedPages++
                                handledPage = true
                            }
                            if (autoMerge && result.noteContinuation != null && lastSavedNote != null) {
                                val cont = result.noteContinuation
                                val mergedNote = lastSavedNote!!.mergeWith(
                                    BookNote(title = lastSavedNote!!.title, content = cont.content, tags = cont.tags)
                                )
                                withContext(Dispatchers.IO) { database.saveNote(mergedNote) }
                                lastSavedNote = mergedNote
                                mergedPages++
                                handledPage = true
                            }
                            if (result.recipes.isNotEmpty()) {
                                val newRecipes = mutableListOf<Recipe>()
                                for (r in result.recipes) {
                                    val normalizedTitle = r.title.replace(Regex("\\s*\\((?:cont\\.?|continued|part\\s*\\d+)\\)\\s*$", RegexOption.IGNORE_CASE), "").trim()
                                    if (autoMerge && lastSavedRecipe != null && normalizedTitle.equals(lastSavedRecipe!!.title, ignoreCase = true)) {
                                        val merged = lastSavedRecipe!!.mergeWith(r)
                                        withContext(Dispatchers.IO) { database.save(merged) }
                                        lastSavedRecipe = merged
                                        mergedPages++
                                        handledPage = true
                                    } else {
                                        newRecipes += r
                                    }
                                }
                                if (newRecipes.isNotEmpty()) {
                                    val (saved, existing) = withContext(Dispatchers.IO) { database.saveImported(newRecipes) }
                                    addedRecipes += saved.size
                                    if (saved.isNotEmpty()) lastSavedRecipe = saved.last()
                                    if (existing.isNotEmpty()) skipped += existing.size
                                    handledPage = true
                                }
                            }
                            if (result.notes.isNotEmpty()) {
                                val savedNotes = withContext(Dispatchers.IO) {
                                    result.notes.map { n ->
                                        val id = database.saveNote(n)
                                        n.copy(id = id)
                                    }
                                }
                                addedNotes += savedNotes.size
                                if (savedNotes.isNotEmpty()) lastSavedNote = savedNotes.last()
                                handledPage = true
                            }
                            if (!handledPage && result.recipes.isEmpty() && result.notes.isEmpty()) {
                                skipped++
                                result.skippedReason?.let { details += "Page ${index + 1}: $it" }
                            }
                            recipes = database.all()
                            bookNotes = database.allNotes()
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            errors++
                            details += "Page ${index + 1}: ${error.message ?: "Failed"}"
                        }
                    }
                }
                scanSummary = buildString {
                    append("Scanned ${uris.size} page(s).\n")
                    append("• Recipes added: $addedRecipes\n")
                    if (mergedPages > 0) append("• Continuation pages merged: $mergedPages\n")
                    append("• Note / tips pages added: $addedNotes\n")
                    if (skipped > 0) append("• Skipped / already saved: $skipped\n")
                    if (errors > 0) append("• Errors: $errors\n")
                    if (details.isNotEmpty()) {
                        append("\nDetails:\n")
                        append(details.take(8).joinToString("\n"))
                    }
                }
            } finally {
                scanProgress = null
                scanStats = ""
                scanJob = null
            }
        }
    }
    var exportStatus by remember { mutableStateOf("") }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            val currentPlan = plan
            val currentShopping = shopping
            scope.launch {
                exportStatus = try {
                    withContext(Dispatchers.IO) {
                        val data = savorExport(database.all(), currentPlan, currentShopping, database.allNotes(), database.allBooks())
                        val output = requireNotNull(context.contentResolver.openOutputStream(uri))
                        output.bufferedWriter(Charsets.UTF_8).use { it.write(data) }
                    }
                    "Export saved."
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    "Couldn’t save the export."
                }
            }
        }
    }
    val bookDocxExportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(DOCX_MIME_TYPE)) { uri ->
        val bytes = pendingBookDocx
        pendingBookDocx = null
        if (uri != null && bytes != null) {
            scope.launch {
                val msg = try {
                    withContext(Dispatchers.IO) {
                        val output = requireNotNull(context.contentResolver.openOutputStream(uri))
                        output.use { it.write(bytes) }
                    }
                    "Document saved! Open with Google Docs."
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    "Couldn’t save the recipe book."
                }
                status = msg
                exportStatus = msg
            }
        }
    }

    LaunchedEffect(sharedMealText) {
        if (sharedMealText.isNotBlank()) screen = "Plan"
    }
    LaunchedEffect(openFoodLog) {
        if (openFoodLog) {
            nutritionDate = LocalDate.now()
            screen = "Nutrition"
            onFoodLogOpened()
        }
    }

    fun savePlan(next: List<Meal>) {
        plan = next
        settings.weekJson = JSONArray(next.map { it.toJson() }).toString()
    }
    fun saveMealToRecipes(meal: Meal, title: String = meal.title): Long? {
        if (database.all().any { it.title.equals(title, ignoreCase = true) }) {
            status = "A recipe named $title is already saved."
            return null
        }
        if (meal.ingredients.isEmpty() || meal.steps.isEmpty()) {
            status = "This meal needs ingredients and steps before it can be saved."
            return null
        }
        val id = database.save(Recipe(title = title, servings = meal.servings,
            ingredients = meal.ingredients, steps = meal.steps, calories = meal.calories,
            protein = meal.protein, carbs = meal.carbs, fat = meal.fat, fiber = meal.fiber, note = meal.notes,
            estimatedNutrition = meal.estimatedNutrition, reportedZeroNutrition = meal.reportedZeroNutrition))
        if (id <= 0) {
            status = "Couldn’t save the recipe."
            return null
        }
        savePlan(plan.map { if (it.id == meal.id) it.copy(recipeId = id) else it })
        if (selectedMeal?.id == meal.id) selectedMeal = selectedMeal?.copy(recipeId = id)
        recipes = database.all()
        status = "Saved ${meal.title}."
        return id
    }
    fun saveShopping(next: ShoppingListSnapshot) {
        shopping = next
        settings.shoppingListJson = next.toJson()
        activeShopPart = activeShopPart.coerceAtMost(next.parts.lastIndex.coerceAtLeast(0))
    }
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val currentPlan = plan
            val currentShopping = shopping
            scope.launch {
                exportStatus = try {
                    val result = withContext(Dispatchers.IO) {
                        val rawJson = requireNotNull(context.contentResolver.openInputStream(uri))
                            .bufferedReader(Charsets.UTF_8).use { it.readText() }
                        savorImport(rawJson, database, currentPlan, currentShopping)
                    }
                    recipes = withContext(Dispatchers.IO) { database.all() }
                    bookNotes = withContext(Dispatchers.IO) { database.allNotes() }
                    recipeBooks = withContext(Dispatchers.IO) { database.allBooks() }
                    if (result.addedMeals > 0) savePlan(result.mergedPlan)
                    result.updatedShopping?.let(::saveShopping)
                    result.summaryMessage()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: org.json.JSONException) {
                    "Couldn’t read that backup file."
                } catch (_: Exception) {
                    "Couldn’t import the backup."
                }
            }
        }
    }
    fun startGuide(meal: Meal, from: String) {
        selectedMeal = meal
        guideStepIndex = meal.steps.indices.firstOrNull { it !in meal.checkedSteps } ?: 0
        guideReturnScreen = from
        screen = "Guide"
    }
    fun openMeal(meal: Meal, from: String) {
        selectedMeal = meal
        cookReturnScreen = from
        screen = "Cook"
    }
    fun addMissingIngredient(meal: Meal, ingredient: String) {
        val link = meal.takeIf { it.date.isNotBlank() }?.shoppingLink()
        saveShopping(shopping.addMissingIngredient(ingredient, link))
        Toast.makeText(context, "Added to shopping list.", Toast.LENGTH_SHORT).show()
    }
    val weekDates = remember(visibleWeekStart) { visibleWeekStart.weekDates() }
    val previousWeekDates = remember(visibleWeekStart) { visibleWeekStart.minusWeeks(1).weekDates() }
    val previousWeekMeals = remember(plan, previousWeekDates) { plan.filter { it.date in previousWeekDates } }
    fun copyPreviousWeek() {
        val copied = previousWeekMeals.map { meal ->
            val date = LocalDate.parse(meal.date).plusWeeks(1).toString()
            meal.copy(id = "$date-${meal.type}", date = date, checkedIngredients = emptySet(), checkedSteps = emptySet())
        }
        if (copied.isEmpty()) return
        savePlan(plan.filterNot { it.date in weekDates } + copied)
        expandedMealIds = expandedMealIds.filterNot { id -> copied.any { it.id == id } }.toSet()
        selectedDates = copied.map { it.date }.toSet()
        focusedDate = focusedDate.takeIf { it in selectedDates } ?: copied.minOf(Meal::date)
        status = "Previous week copied."
    }
    fun resetChat() {
        chatMessages = emptyList()
        chatDraft = ""
        inspectedRecipeDraft = null
        attachedPhotos = emptyList()
        recipeToDelete = null
        noteToDelete = null
        status = ""
    }
    fun openChat(from: String, cooking: CookingChatContext? = null) {
        if (busy) return
        resetChat()
        cookingChat = cooking
        chatReturnScreen = from
        chatFoodDate = nutritionDate.takeIf { from == "Nutrition" }
        screen = "Chat"
    }
    val foodDictation = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK && !busy) {
            val transcript = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull(String::isNotBlank)?.trim()?.take(4000)
            if (transcript != null) {
                openChat("Nutrition")
                chatDraft = transcript
            } else {
                Toast.makeText(context, "No speech was recognized. Try again.", Toast.LENGTH_SHORT).show()
            }
        }
    }
    fun addChatMessages(vararg messages: ChatMessage) {
        chatMessages = (chatMessages + messages).takeLast(ChatHistory.MAX_MESSAGES)
        if (chatReturnScreen == "Recipes" || chatReturnScreen == "Nutrition") {
            savedChatMessages = chatMessages
            chatHistory.save(chatMessages)
        }
    }
    fun applyCookingRevision(cooking: CookingChatContext, revised: Meal): String {
        val original = cooking.meal
        if (selectedMeal != original || (cooking.stepIndex != null && guideStepIndex != cooking.stepIndex)) {
            return "Cooking progress changed. Open Gemini from your current step to revise the recipe."
        }
        val target = if (original.date.isNotBlank()) {
            if (plan.none { it == original }) return "This planned meal changed. Reopen it to revise the recipe."
            savePlan(plan.map { if (it.id == revised.id) revised else it })
            "your planned meal"
        } else {
            val saved = original.recipeId?.let(database::get)
            if (saved == null || saved.title != original.title || saved.ingredients != original.ingredients || saved.steps != original.steps ||
                saved.servings != original.servings) {
                return "This saved recipe changed. Reopen it to revise the recipe."
            }
            if (database.all().any { it.id != saved.id && it.title.equals(revised.title, ignoreCase = true) }) {
                return "A different saved recipe already uses that title. Ask for a different title."
            }
            database.save(saved.copy(title = revised.title, ingredients = revised.ingredients, steps = revised.steps,
                calories = revised.calories, protein = revised.protein, carbs = revised.carbs,
                fat = revised.fat, fiber = revised.fiber, estimatedNutrition = revised.estimatedNutrition,
                reportedZeroNutrition = revised.reportedZeroNutrition))
            "your saved recipe"
        }
        selectedMeal = revised
        val nextIndex = revised.checkedSteps.size
        guideStepIndex = nextIndex
        cookingChat = if (cooking.stepIndex == null) CookingChatContext(revised)
            else CookingChatContext(revised, nextIndex, revised.steps[nextIndex])
        return "Updated $target.\n\n${revised.summary}\n\nNext step: ${revised.steps[nextIndex]}"
    }
    fun updateCookingMeal(changed: Meal) {
        val original = selectedMeal ?: return
        if (changed.date.isNotBlank()) savePlan(plan.map { if (it.id == changed.id) changed else it })
        if (changed.notes != original.notes) {
            changed.recipeId?.let(database::get)?.takeIf { it.matchesCookingMeal(changed) }?.let {
                val source = it.note.lineSequence().firstOrNull { line -> line.startsWith(importedRecipeNotePrefix) }
                val note = listOfNotNull(source, changed.notes.takeIf(String::isNotBlank)).joinToString("\n\n")
                database.save(it.copy(note = note))
                recipes = database.all()
            }
        }
        selectedMeal = changed
        cookingChat = cookingChat?.takeIf { it.meal == original }?.copy(meal = changed)
    }
    fun runAi(action: suspend () -> Unit) {
        if (busy) return
        if (!hasGeminiKey) {
            status = "Add your Google AI Studio API key to continue."
            settingsReturnScreen = screen
            screen = "Settings"
            return
        }
        busy = true
        status = "Thinking with Gemini…"
        scope.launch {
            try { action(); status = "Done" }
            catch (error: CancellationException) { throw error }
            catch (error: Exception) { status = error.message ?: "Something went wrong." }
            finally { busy = false }
        }
    }
    fun sendChat(importLinks: Boolean) {
        if (!hasGeminiKey) {
            status = "Add your Google AI Studio API key to continue."
            settingsReturnScreen = "Chat"
            screen = "Settings"
            return
        }
        val draft = chatDraft.trim()
        val text = draft.ifBlank { if (importLinks) inspectedRecipeDraft.orEmpty() else "" }
        val uris = attachedPhotos
        if (text.isBlank() && uris.isEmpty()) return
        val urls = recipeLinks(text)
        if (urls.isNotEmpty() && uris.isNotEmpty()) {
            status = "Send recipe links and photos in separate messages."
            return
        }
        val question = text.ifBlank { "Please read the recipe or note in these photo(s) and list its details." }
        val previous = if (useChatContext) chatMessages else emptyList()
        val cooking = cookingChat?.takeIf {
            it.meal == selectedMeal && (it.stepIndex == null || it.stepIndex == guideStepIndex)
        }
        runAi {
            val answer = when {
                importLinks && urls.isNotEmpty() -> client.importRecipeLinks(urls, recipeLinkPattern.replace(question, "").trim())
                urls.isNotEmpty() -> client.inspectRecipeLinks(urls, recipeLinkPattern.replace(question, "").trim())
                else -> {
                    val encoded = uris.map { encodeImage(context, it) }
                    client.chat(question, previous,
                        images = encoded,
                        cookingContext = cooking,
                        onCookingRevision = cooking?.let { active -> { revised -> applyCookingRevision(active, revised) } },
                        onDeleteRequested = { recipeToDelete = it },
                        onDeleteNoteRequested = { noteToDelete = it },
                        allowOnlineSearch = true,
                        foodLog = foodLog,
                        plannedMeals = plan,
                        foodLogDate = chatFoodDate)
                }
            }
            val entry = if (importLinks) "Add recipes\n$question" else question
            addChatMessages(ChatMessage("user", entry, photoAttached = uris.isNotEmpty()), ChatMessage("model", answer))
            inspectedRecipeDraft = text.takeIf { urls.isNotEmpty() && !importLinks }
            if (chatDraft.trim() == draft) chatDraft = ""
            if (attachedPhotos == uris) attachedPhotos = emptyList()
            recipes = database.all()
            bookNotes = database.allNotes()
            recipeBooks = database.allBooks()
        }
    }
    fun generateShoppingList() {
        val sourceMeals = plan.filter { it.date in selectedDates }
        val selectedMeals = sourceMeals.map { meal ->
            meal.copy(
                ingredients = meal.ingredients.map { it.scaleIngredient(meal.servings, meal.servingCount) },
                servings = meal.servingCount,
                servingOverride = null
            )
        }
        if (selectedMeals.isEmpty()) {
            status = "Choose at least one planned day."
            return
        }
        runAi {
            val entries = client.shoppingList(selectedMeals)
            saveShopping(shopping.rebuild(entries, sourceMeals.map { it.date }.toSet(), shoppingPlanKey(sourceMeals)))
            activeShopPart = 0
        }
    }
    MaterialTheme(colorScheme = darkColorScheme(
        primary = Olive, onPrimary = OnOlive, primaryContainer = PanelRaised, onPrimaryContainer = Ink,
        secondary = Terracotta, onSecondary = OnOlive, secondaryContainer = PanelRaised,
        onSecondaryContainer = Ink, background = Cream, surface = Panel,
        onBackground = Ink, onSurface = Ink, surfaceVariant = PanelRaised, onSurfaceVariant = Muted,
        surfaceContainerLow = Color(0xFF171C15), surfaceContainer = Panel, surfaceContainerHigh = PanelRaised,
        outline = Color(0xFF697264), outlineVariant = Color(0xFF434A3F)
    )) {
        Scaffold(
            containerColor = Cream,
            topBar = {
                if (screen != "Plan") TopAppBar(
                    title = { Text(when (screen) { "Cook" -> "Recipe"; "Guide" -> "Cook"; "Chat" -> "Gemini"; else -> screen }) },
                    navigationIcon = {
                        if (screen == "Settings" || screen == "Chat" || screen == "Cook" || screen == "Guide") {
                            IconButton(onClick = {
                                screen = returnScreen()
                            }) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
                        }
                    },
                    actions = {
                        if (screen == "Cook" || screen == "Guide") selectedMeal?.let { meal ->
                            IconButton(
                                enabled = !busy && !savingPhoto && cameraFileName == null,
                                onClick = {
                                    val recipeId = meal.recipeId?.takeIf { id -> recipes.any { it.id == id && it.matchesCookingMeal(meal) } }
                                    if (recipeId != null) takeRecipePhoto(recipeId) else mealToSaveForPhoto = meal
                                }
                            ) {
                                Icon(Icons.Default.PhotoCamera, contentDescription = "Take recipe photo")
                            }
                        }
                        if (screen == "Nutrition") IconButton(onClick = {
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                .putExtra(RecognizerIntent.EXTRA_PROMPT, "Say what you'd like to log")
                                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                            try {
                                foodDictation.launch(intent)
                            } catch (_: ActivityNotFoundException) {
                                openChat("Nutrition")
                                status = "Voice input is unavailable. Type what you'd like to log."
                            }
                        }, enabled = !busy) {
                            Icon(Icons.Default.Mic, contentDescription = "Dictate a food entry")
                        }
                        if (screen == "Nutrition") IconButton(onClick = { openChat("Nutrition") }, enabled = !busy) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = "Log food with Gemini")
                        }
                        if (screen == "Shop" && shoppingParts.isNotEmpty()) IconButton(onClick = ::generateShoppingList, enabled = !busy && selectedDates.isNotEmpty()) {
                            Icon(Icons.Default.Refresh, contentDescription = "Rebuild shopping list")
                        }
                        if (screen == "Chat") Box {
                            IconButton(onClick = { showChatMenu = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "Chat options")
                            }
                            DropdownMenu(expanded = showChatMenu, onDismissRequest = { showChatMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("New chat") },
                                    enabled = !busy && (chatMessages.isNotEmpty() || chatDraft.isNotBlank() || attachedPhotos.isNotEmpty()),
                                    onClick = { showChatMenu = false; resetChat() }
                                )
                                if (chatReturnScreen in listOf("Recipes", "Nutrition") && chatMessages.isEmpty() && savedChatMessages.isNotEmpty()) {
                                    DropdownMenuItem(
                                        text = { Text("Resume previous chat") },
                                        enabled = !busy && chatDraft.isBlank() && attachedPhotos.isEmpty(),
                                        onClick = { showChatMenu = false; chatMessages = savedChatMessages }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(if (useChatContext) "Turn recent context off" else "Turn recent context on") },
                                    onClick = {
                                        useChatContext = !useChatContext
                                        settings.useRecentChatContext = useChatContext
                                        showChatMenu = false
                                    }
                                )
                            }
                        }
                        if (screen != "Settings") IconButton(onClick = { settingsReturnScreen = screen; screen = "Settings" }) {
                            Icon(Icons.Default.Settings, contentDescription = "Settings")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Cream)
                )
            },
            bottomBar = {
                if (WindowInsets.ime.getBottom(density) == 0 && screen != "Settings" && screen != "Guide") {
                    Column {
                        if (screen == "Shop" && shoppingParts.isNotEmpty()) ShopExportBar(
                            activeShopPart, shoppingParts,
                            onPartChange = { activeShopPart = it.coerceIn(0, shoppingParts.lastIndex) },
                            onCopy = { index ->
                                val part = shoppingParts.getOrNull(index).orEmpty()
                                if (part.isNotBlank()) clipboard.setText(AnnotatedString(part))
                                status = "Copied part ${index + 1} of ${shoppingParts.size}"
                                if (index == 0) runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.walmart.com/"))) }
                            }
                        )
                        NavigationBar(containerColor = Panel, tonalElevation = 0.dp) {
                            listOf("Plan" to Icons.Default.CalendarMonth, "Recipes" to Icons.Default.MenuBook,
                                "Shop" to Icons.Default.ShoppingBasket, "Nutrition" to Icons.Default.Insights).forEach { (label, icon) ->
                                val selectedDestination = when (screen) {
                                    "Cook" -> cookReturnScreen
                                    "Chat" -> if (chatReturnScreen == "Guide") {
                                        if (guideReturnScreen == "Cook") cookReturnScreen else "Recipes"
                                    } else if (chatReturnScreen == "Cook") cookReturnScreen else chatReturnScreen
                                    else -> screen
                                }
                                NavigationBarItem(selected = selectedDestination == label, onClick = { screen = label }, icon = { Icon(icon, label) }, label = { Text(label) })
                            }
                        }
                    }
                }
            }
        ) { padding ->
            when (screen) {
                "Nutrition" -> NutritionScreen(Modifier.padding(padding), foodLog, nutritionDate) { nutritionDate = it }
                "Plan" -> WeekScreen(
                    Modifier.padding(padding), plan, visibleWeekStart, focusedDate, expandedMealIds, busy, status, hasGeminiKey, sharedMealText.isNotBlank() && useSharedTextForPlanning,
                    familyMembers = familyMembers,
                    onOpenSettings = { settingsReturnScreen = "Plan"; screen = "Settings" },
                    canCopyPreviousWeek = previousWeekMeals.isNotEmpty(),
                    onCopyPreviousWeek = {
                        if (plan.any { it.date in weekDates }) confirmCopyWeek = true else copyPreviousWeek()
                    },
                    onWeekChange = { weekStart ->
                        visibleWeekStart = weekStart
                        focusedDate = if (weekStart == LocalDate.now().with(java.time.DayOfWeek.MONDAY)) LocalDate.now().toString() else weekStart.toString()
                        selectedDates = plan.map { it.date }.filter { it in weekStart.weekDates() }.toSet()
                    },
                    onFocusDate = { focusedDate = it },
                    onToggleExpanded = { id -> expandedMealIds = if (id in expandedMealIds) expandedMealIds - id else expandedMealIds + id },
                    onCook = { openMeal(it, "Plan") },
                    onReplace = { mealToReplace = it },
                    onSaveRecipe = { saveMealToRecipes(it) },
                    onGenerate = {
                        val targetWeek = visibleWeekStart
                        val targetDates = targetWeek.weekDates()
                        runAi {
                            val sharedContext = sharedMealText.takeIf { useSharedTextForPlanning }
                            val household = familyMembers
                            val next = client.makePlan(targetWeek, sharedContext, recentPlan = plan,
                                familyNutrition = household.planningTargets(LocalDate.now().year),
                                servings = household.size.takeIf { it > 0 } ?: servings)
                            savePlan(plan.filterNot { it.date in targetDates } + next)
                            focusedDate = targetWeek.toString()
                            selectedDates = next.map(Meal::date).toSet()
                            if (sharedContext != null) onSharedTextUsed()
                        }
                    }
                )
                "Recipes" -> RecipesScreen(
                    Modifier.padding(padding), recipes, bookNotes, recipeBooks, selectedBookId, busy, status,
                    photoVersion, revealPhotoRecipeId, onTakePhoto = ::takeRecipePhoto,
                    onSelectBook = { selectedBookId = it },
                    onSaveBook = { book ->
                        val savedId = database.saveBook(book)
                        recipeBooks = database.allBooks()
                        if (book.id <= 0 && savedId > 0) selectedBookId = savedId
                    },
                    onDeleteBook = { book ->
                        database.deleteBook(book.id)
                        if (selectedBookId == book.id) selectedBookId = null
                        recipeBooks = database.allBooks()
                        recipes = database.all()
                        bookNotes = database.allNotes()
                    },
                    onAttachToBook = { bookId, recipeIds, noteIds ->
                        database.setBookMembership(bookId, recipeIds, noteIds)
                        recipes = database.all()
                        bookNotes = database.allNotes()
                    },
                    onOpenGemini = { openChat("Recipes") },
                    onScanBook = {
                        scanTargetBookId = selectedBookId
                        showScanSetup = true
                    },
                    onExportBook = { showBookExportDialog = true },
                    onEstimateNutrition = { missing ->
                        runAi {
                            val count = client.estimateMissingNutrition(missing)
                            recipes = database.all()
                            status = if (count > 0) "Estimated nutrition for $count recipe(s)." else "All recipes already have nutrition."
                        }
                    },
                    onFixRecipe = { recipe -> runAi { recipeFixPreview = recipe to client.fixRecipe(recipe) } },
                    onAddToPlan = { recipe, count -> recipeToPlan = recipe to count },
                    onStartCooking = { recipe, count ->
                        startGuide(recipe.asMeal("recipe-${recipe.id}", servingCount = count), "Recipes")
                    },
                    onRate = { recipe, rating ->
                        database.get(recipe.id)?.let { database.save(it.copy(rating = rating)) }
                        recipes = database.all()
                    },
                    onToggleFavorite = { recipe ->
                        database.get(recipe.id)?.let { database.save(it.copy(isFavorite = !it.isFavorite)) }
                        recipes = database.all()
                    },
                    onSave = { database.save(it); recipes = database.all() },
                    onDelete = { database.delete(it.id); recipes = database.all() },
                    onSaveNote = { database.saveNote(it); bookNotes = database.allNotes() },
                    onDeleteNote = { database.deleteNote(it.id); bookNotes = database.allNotes() }
                )
                "Shop" -> ShoppingScreen(
                    Modifier.padding(padding), plan, selectedDates, shopping, busy, status,
                    outOfDate = remember(shopping, plan, selectedDates) {
                        shopping.isOutOfDate(plan.filter { it.date in selectedDates })
                    },
                    onSelectDates = { selectedDates = it },
                    onGenerate = ::generateShoppingList,
                    onOpenPlan = { screen = "Plan" },
                    onOpenMeal = { openMeal(it, "Shop") },
                    onToggleItem = { id ->
                        val checked = shopping.checkedItemIds
                        saveShopping(shopping.copy(checkedItemIds = if (id in checked) checked - id else checked + id))
                    },
                    onEditItem = { id, text -> saveShopping(shopping.editItem(id, text)) }
                )
                "Chat" -> ChatScreen(
                    Modifier.padding(padding).imePadding(), chatMessages, chatDraft, attachedPhotos, busy, status,
                    isNutrition = chatReturnScreen == "Nutrition",
                    cookingLabel = cookingChat?.label,
                    onClearCookingContext = { cookingChat = null },
                    onDraftChange = { chatDraft = it },
                    onPickPhoto = { photoPicker.launch("image/*") },
                    onRemovePhotos = { attachedPhotos = emptyList() },
                    canImport = attachedPhotos.isEmpty() && (recipeLinks(chatDraft).isNotEmpty() ||
                        (chatDraft.isBlank() && inspectedRecipeDraft != null)),
                    onSaveCookingNote = cookingChat?.let { { answer ->
                        selectedMeal?.let { meal ->
                            updateCookingMeal(meal.copy(notes = listOf(meal.notes, answer)
                                .filter(String::isNotBlank).distinct().joinToString("\n\n")))
                            status = "Saved to cooking notes."
                        }
                    } },
                    onImport = { sendChat(importLinks = true) },
                    onSend = { sendChat(importLinks = false) }
                )
                "Settings" -> SettingsScreen(
                    Modifier.padding(padding), hasGeminiKey, prompt, refineText, servings, useSharedTextForPlanning, busy, status,
                    model = geminiModel,
                    onModelChange = { geminiModel = it; settings.geminiModel = it },
                    onGeminiKeyChange = { key ->
                        settings.geminiKey = key
                        hasGeminiKey = key.isNotBlank()
                    },
                    onPromptChange = { prompt = it; settings.stylePrompt = it },
                    onRefineTextChange = { refineText = it },
                    onServingsChange = { servings = it.coerceIn(1, 12); settings.servings = servings },
                    onUseSharedTextChange = { enabled ->
                        useSharedTextForPlanning = enabled
                        settings.useSharedTextForPlanning = enabled
                        if (!enabled) onSharedTextUsed()
                    },
                    onRefine = { runAi { prompt = client.refinePrompt(prompt, refineText); settings.stylePrompt = prompt; refineText = "" } },
                    familyMembers = familyMembers,
                    onFamilyChange = { updated ->
                        settings.familyMembers = updated
                        familyMembers = updated
                    },
                    exportStatus = exportStatus,
                    onExport = {
                        exportStatus = ""
                        exportPicker.launch("savor-${LocalDate.now()}.json")
                    },
                    onImport = {
                        exportStatus = ""
                        importPicker.launch(arrayOf("application/json", "text/plain", "*/*"))
                    },
                    onExportBook = { showBookExportDialog = true }
                )
                "Cook" -> selectedMeal?.let { meal ->
                    CookScreen(Modifier.padding(padding), meal, busy, status,
                        onStartCooking = { startGuide(meal, "Cook") },
                        onAddIngredient = { addMissingIngredient(meal, it) },
                        onMealChange = ::updateCookingMeal,
                        onAsk = { openChat("Cook", CookingChatContext(meal)) }
                    )
                }
                "Guide" -> selectedMeal?.takeIf { it.steps.isNotEmpty() }?.let { meal ->
                    key(meal.id, meal.steps, meal.ingredients, meal.servingCount) {
                        CookingGuide(Modifier.padding(padding), meal, hasGeminiKey, canAsk = !busy,
                            index = guideStepIndex,
                            onIndexChange = { guideStepIndex = it },
                            onAddIngredient = { addMissingIngredient(meal, it) },
                            onAsk = { instruction, amounts ->
                                openChat("Guide", CookingChatContext(meal, guideStepIndex, instruction, amounts))
                            },
                            loadGuide = { recipe ->
                                val cacheKey = listOf(geminiModel, recipe.title, recipe.ingredients, recipe.steps, recipe.servings, recipe.servingCount)
                                guideCache[cacheKey] ?: client.cookingGuide(recipe).also { guideCache[cacheKey] = it }
                            },
                            onStepDone = { index ->
                                val done = meal.copy(checkedSteps = meal.checkedSteps + index)
                                if (guideReturnScreen == "Cook") savePlan(plan.map { if (it.id == meal.id) done else it })
                                selectedMeal = done
                            },
                            onFinish = { screen = guideReturnScreen }
                        )
                    }
                }
            }
        }
        if (screen == "Cook" || screen == "Guide") mealToSaveForPhoto?.let { meal ->
            val duplicateTitle = recipes.any { it.title.equals(meal.title, ignoreCase = true) }
            var title by remember(meal) {
                mutableStateOf(if (duplicateTitle) "${meal.title} (cooked version)" else meal.title)
            }
            val name = title.trim()
            val nameTaken = recipes.any { it.title.equals(name, ignoreCase = true) }
            AlertDialog(
                onDismissRequest = { mealToSaveForPhoto = null },
                title = { Text("Save recipe and take photo?") },
                text = {
                    if (duplicateTitle) OutlinedTextField(title, { title = it }, label = { Text("Recipe name") },
                        singleLine = true, isError = nameTaken, supportingText = if (nameTaken) {
                            { Text("That name is already saved.") }
                        } else null)
                    else Text("Add ${meal.title} to Recipes before opening the camera.")
                },
                confirmButton = {
                    TextButton(onClick = {
                        mealToSaveForPhoto = null
                        val id = saveMealToRecipes(meal, name)
                        if (id != null) takeRecipePhoto(id)
                        else Toast.makeText(context, status, Toast.LENGTH_SHORT).show()
                    }, enabled = name.isNotBlank() && !nameTaken) { Text("Save and open camera") }
                },
                dismissButton = { TextButton(onClick = { mealToSaveForPhoto = null }) { Text("Cancel") } }
            )
        }
        if (screen == "Recipes") recipeFixPreview?.let { (original, fixed) ->
            RecipeFixDialog(fixed, onDismiss = { recipeFixPreview = null }) {
                recipeFixPreview = null
                if (database.get(original.id) != original) {
                    status = "The recipe changed while Gemini was working. Open Fix recipe again."
                } else {
                    database.save(fixed)
                    recipes = database.all()
                    status = "Updated ${fixed.title}."
                }
            }
        }
        recipeToPlan?.let { (recipe, count) ->
            AddToPlanDialog(recipe, plan, LocalDate.parse(focusedDate), onDismiss = { recipeToPlan = null }) { date, type ->
                val meal = recipe.asMeal("$date-$type", date.toString(), type, count)
                savePlan(plan.filterNot { it.id == meal.id } + meal)
                visibleWeekStart = date.with(java.time.DayOfWeek.MONDAY)
                focusedDate = meal.date
                val dates = visibleWeekStart.weekDates()
                selectedDates = plan.map { it.date }.filter { it in dates }.toSet()
                expandedMealIds = expandedMealIds + meal.id
                recipeToPlan = null
                status = "Added ${recipe.title}."
                screen = "Plan"
            }
        }
        if (confirmCopyWeek) {
            AlertDialog(
                onDismissRequest = { confirmCopyWeek = false },
                title = { Text("Replace this week’s plan?") },
                text = { Text("Copy the meals from the previous week into this week.") },
                confirmButton = { TextButton(onClick = {
                    copyPreviousWeek()
                    confirmCopyWeek = false
                }) { Text("Copy week") } },
                dismissButton = { TextButton(onClick = { confirmCopyWeek = false }) { Text("Cancel") } }
            )
        }
        mealToReplace?.let { meal ->
            AlertDialog(
                onDismissRequest = { mealToReplace = null; chooseRecipe = false },
                title = { Text(if (chooseRecipe) "Choose a recipe" else "Replace ${meal.type.lowercase()}") },
                text = {
                    if (chooseRecipe) {
                        val available = recipes.filterNot { it.hasExcludedFoods() }.filter { it.ingredients.isNotEmpty() && it.steps.isNotEmpty() }
                        if (available.isEmpty()) Text("No saved recipes with ingredients and steps.")
                        else Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                            available.forEach { recipe ->
                                TextButton(onClick = {
                                    val replacement = recipe.asMeal(meal.id, meal.date, meal.type, meal.servingCount)
                                    savePlan(plan.map { if (it.id == meal.id) replacement else it })
                                    mealToReplace = null
                                    chooseRecipe = false
                                }, modifier = Modifier.fillMaxWidth()) { Text(recipe.title) }
                            }
                        }
                    } else Column {
                        TextButton(enabled = !busy, onClick = {
                            mealToReplace = null
                            runAi {
                                val replacement = client.replaceMeal(meal)
                                if (plan.any { it == meal }) savePlan(plan.map { if (it.id == meal.id) replacement else it })
                            }
                        }) { Text("Generate another") }
                        TextButton(onClick = { chooseRecipe = true }) { Text("Choose saved recipe") }
                    }
                },
                confirmButton = { TextButton(onClick = { mealToReplace = null; chooseRecipe = false }) { Text("Cancel") } }
            )
        }
        if (screen == "Chat") recipeToDelete?.let { recipe ->
            AlertDialog(
                onDismissRequest = { recipeToDelete = null },
                title = { Text("Delete recipe?") },
                text = { Text(recipe.title) },
                confirmButton = {
                    TextButton(onClick = {
                        val deleted = database.delete(recipe.id)
                        recipes = database.all()
                        recipeToDelete = null
                        addChatMessages(ChatMessage("model", if (deleted) "Deleted ${recipe.title}." else "That recipe is no longer saved."))
                    }) { Text("Delete", color = Terracotta) }
                },
                dismissButton = { TextButton(onClick = { recipeToDelete = null }) { Text("Cancel") } }
            )
        }
        if (screen == "Chat") noteToDelete?.let { note ->
            AlertDialog(
                onDismissRequest = { noteToDelete = null },
                title = { Text("Delete note page?") },
                text = { Text(note.title) },
                confirmButton = {
                    TextButton(onClick = {
                        val deleted = database.deleteNote(note.id)
                        bookNotes = database.allNotes()
                        noteToDelete = null
                        addChatMessages(ChatMessage("model", if (deleted) "Deleted note page ${note.title}." else "That note page is no longer saved."))
                    }) { Text("Delete", color = Terracotta) }
                },
                dismissButton = { TextButton(onClick = { noteToDelete = null }) { Text("Cancel") } }
            )
        }
        if (showScanSetup) {
            AlertDialog(
                onDismissRequest = { showScanSetup = false },
                title = { Text("Scan recipe book pages") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Select one or many photos from your recipe book. Gemini will extract recipes, tips & tricks, text-only note pages, and approximate nutrition.", color = Muted, fontSize = 13.sp)
                        if (recipeBooks.isNotEmpty()) {
                            Text("Attach scanned pages to book:", color = Muted, fontSize = 12.sp)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                item {
                                    FilterChip(selected = scanTargetBookId == null, onClick = { scanTargetBookId = null }, label = { Text("None") })
                                }
                                items(recipeBooks) { book ->
                                    FilterChip(selected = scanTargetBookId == book.id, onClick = { scanTargetBookId = book.id }, label = { Text(book.title) })
                                }
                            }
                        }
                        OutlinedTextField(
                            value = scanDefaultCategory,
                            onValueChange = { scanDefaultCategory = it },
                            label = { Text("Default chapter / category (optional)") },
                            placeholder = { Text("e.g. Desserts, Mains, Tips…") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { scanSortByFilename = !scanSortByFilename }) {
                            Checkbox(scanSortByFilename, { scanSortByFilename = it })
                            Text("Sort photos by filename (page order)", fontSize = 13.sp)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { scanAutoMergePages = !scanAutoMergePages }) {
                            Checkbox(scanAutoMergePages, { scanAutoMergePages = it })
                            Text("Auto-merge recipes spanning neighboring pages", fontSize = 13.sp)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { scanCombineSelectedAsOne = !scanCombineSelectedAsOne }) {
                            Checkbox(scanCombineSelectedAsOne, { scanCombineSelectedAsOne = it })
                            Text("Combine all selected photos into 1 entry (2–5 page recipe)", fontSize = 13.sp)
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        showScanSetup = false
                        batchScanPicker.launch("image/*")
                    }) { Text("Choose photos") }
                },
                dismissButton = { TextButton(onClick = { showScanSetup = false }) { Text("Cancel") } }
            )
        }
        scanProgress?.let { (current, total) ->
            AlertDialog(
                onDismissRequest = {},
                title = { Text("Scanning page $current of $total") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        LinearProgressIndicator(progress = { current.toFloat() / total.coerceAtLeast(1) }, modifier = Modifier.fillMaxWidth())
                        Text(scanStats, color = Muted, fontSize = 13.sp)
                    }
                },
                confirmButton = {
                    TextButton(onClick = { scanJob?.cancel() }) { Text("Stop", color = Terracotta) }
                }
            )
        }
        scanSummary?.let { summary ->
            AlertDialog(
                onDismissRequest = { scanSummary = null },
                title = { Text("Book scan complete") },
                text = { Text(summary) },
                confirmButton = { TextButton(onClick = { scanSummary = null }) { Text("Done") } }
            )
        }
        if (showBookExportDialog) {
            val activeBook = recipeBooks.firstOrNull { it.id == selectedBookId }
            val exportRecipes = if (activeBook == null) recipes else recipes.filter { it.bookId == activeBook.id }
            val exportNotes = if (activeBook == null) bookNotes else bookNotes.filter { it.bookId == activeBook.id }
            var bookTitle by remember(activeBook?.id) { mutableStateOf(activeBook?.title ?: "My Recipe Book") }
            var subtitle by remember(activeBook?.id) { mutableStateOf(activeBook?.subtitle?.ifBlank { "Collected Recipes, Tips & Notes" } ?: "Collected Recipes, Tips & Notes") }
            var includeToc by remember { mutableStateOf(true) }
            var includeNutrition by remember { mutableStateOf(true) }
            var includeTips by remember { mutableStateOf(true) }
            var includeIndex by remember { mutableStateOf(true) }
            AlertDialog(
                onDismissRequest = { showBookExportDialog = false },
                title = { Text("Export Google Doc (.docx)") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Exporting ${exportRecipes.size} recipe(s) and ${exportNotes.size} note page(s) as a formatted Word/Google Docs document (.docx).",
                            color = Muted, fontSize = 12.sp
                        )
                        OutlinedTextField(bookTitle, { bookTitle = it }, label = { Text("Book title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(subtitle, { subtitle = it }, label = { Text("Subtitle") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { includeToc = !includeToc }) {
                            Checkbox(includeToc, { includeToc = it }); Text("Table of Contents (chapters & start pages)")
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { includeNutrition = !includeNutrition }) {
                            Checkbox(includeNutrition, { includeNutrition = it }); Text("Approximate nutrition breakdown")
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { includeTips = !includeTips }) {
                            Checkbox(includeTips, { includeTips = it }); Text("Tips & text-only note pages (at end)")
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { includeIndex = !includeIndex }) {
                            Checkbox(includeIndex, { includeIndex = it }); Text("Recipe index (by chapter, A–Z at end)")
                        }
                    }
                },
                confirmButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = {
                            val opts = BookExportOptions(bookTitle.ifBlank { "My Recipe Book" }, subtitle, includeToc, includeNutrition, includeTips, includeIndex)
                            showBookExportDialog = false
                            val safe = bookTitle.trim().replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "recipe-book" }
                            scope.launch {
                                val bytes = withContext(Dispatchers.Default) { exportBookDocx(exportRecipes, exportNotes, opts) }
                                pendingBookDocx = bytes
                                bookDocxExportPicker.launch("$safe.docx")
                            }
                        }) { Text("Save .docx") }
                        Button(onClick = {
                            val opts = BookExportOptions(bookTitle.ifBlank { "My Recipe Book" }, subtitle, includeToc, includeNutrition, includeTips, includeIndex)
                            showBookExportDialog = false
                            val safe = bookTitle.trim().replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "recipe-book" }
                            scope.launch {
                                val bytes = withContext(Dispatchers.Default) { exportBookDocx(exportRecipes, exportNotes, opts) }
                                shareBookDocxToGoogleDocs(context, bytes, "$safe.docx")
                            }
                        }) { Text("Open in Docs") }
                    }
                },
                dismissButton = { TextButton(onClick = { showBookExportDialog = false }) { Text("Cancel") } }
            )
        }
    }
}

private fun loadPlan(settings: LocalSettings): List<Meal> =
    runCatching {
        val stored = JSONArray(settings.weekJson ?: "[]")
        (0 until stored.length()).mapNotNull { stored.optJSONObject(it)?.let(Meal::fromJson) }
            .filter { meal ->
                meal.id == "${meal.date}-${meal.type}" &&
                    !meal.summary.startsWith("Sample meal idea", ignoreCase = true) &&
                    !meal.hasExcludedFoods()
            }
    }.getOrDefault(emptyList())

@Composable
private fun WeekScreen(
    modifier: Modifier, plan: List<Meal>, weekStart: LocalDate, focusedDate: String, expanded: Set<String>, busy: Boolean, status: String, hasApiKey: Boolean, hasSharedContext: Boolean,
    familyMembers: List<FamilyMember>,
    onOpenSettings: () -> Unit, canCopyPreviousWeek: Boolean, onCopyPreviousWeek: () -> Unit,
    onWeekChange: (LocalDate) -> Unit, onFocusDate: (String) -> Unit, onToggleExpanded: (String) -> Unit,
    onCook: (Meal) -> Unit, onReplace: (Meal) -> Unit, onSaveRecipe: (Meal) -> Unit, onGenerate: () -> Unit
) {
    val dates = (0..6).map { weekStart.plusDays(it.toLong()).toString() }
    val today = LocalDate.now().toString()
    val currentWeekStart = LocalDate.now().with(java.time.DayOfWeek.MONDAY)
    val activeDate = focusedDate.takeIf { it in dates } ?: today.takeIf { it in dates } ?: dates.first()
    val dayMeals = plan.filter { it.date == activeDate }.sortedBy { mealOrder(it.type) }
    val weekHasMeals = plan.any { it.date in dates }
    var showPlanOptions by remember(weekStart) { mutableStateOf(false) }
    val dayListState = rememberLazyListState()
    LaunchedEffect(activeDate, dates) {
        val index = dates.indexOf(activeDate)
        if (index >= 0) dayListState.scrollToItem(index)
    }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = { onWeekChange(weekStart.minusWeeks(1)) }, enabled = !busy) {
                    Icon(Icons.Default.ChevronLeft, contentDescription = "Previous week", tint = Muted)
                }
                Text(weekLabel(dates), modifier = Modifier.weight(1f), maxLines = 1, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                if (weekStart != currentWeekStart) IconButton(onClick = { onWeekChange(currentWeekStart) }, enabled = !busy) {
                    Icon(Icons.Default.Today, contentDescription = "Go to this week", tint = Muted)
                }
                IconButton(onClick = { onWeekChange(weekStart.plusWeeks(1)) }, enabled = !busy) {
                    Icon(Icons.Default.ChevronRight, contentDescription = "Next week", tint = Muted)
                }
                FilledTonalButton(onClick = { if (hasApiKey) onGenerate() else onOpenSettings() }, enabled = !busy,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)) {
                    Icon(if (busy) Icons.Default.HourglassTop else Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(if (busy) "Planning" else if (hasSharedContext) "From share" else "Generate", fontSize = 12.sp)
                }
                if (canCopyPreviousWeek && weekHasMeals) {
                    Box {
                        IconButton(onClick = { showPlanOptions = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Plan options", tint = Muted)
                        }
                        DropdownMenu(expanded = showPlanOptions, onDismissRequest = { showPlanOptions = false }) {
                            DropdownMenuItem(text = { Text("Copy previous week") }, enabled = !busy, onClick = {
                                showPlanOptions = false
                                onCopyPreviousWeek()
                            })
                            DropdownMenuItem(text = { Text("Settings") }, onClick = {
                                showPlanOptions = false
                                onOpenSettings()
                            })
                        }
                    }
                } else IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Default.Settings, contentDescription = "Settings", tint = Muted)
                }
            }
            if (status.isNotBlank() && status != "Done") Text(status, color = if (status.startsWith("Gemini API") || status.contains("API key", true)) Terracotta else Muted, fontSize = 12.sp)
        }
        item(key = "calendar-strip") {
            LazyRow(state = dayListState, horizontalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(vertical = 1.dp)) {
                items(dates) { date ->
                    val day = LocalDate.parse(date)
                    val isToday = date == today
                    val isActive = date == activeDate
                    Surface(
                        color = if (isActive) PanelRaised else Panel,
                        shape = RoundedCornerShape(14.dp),
                        border = if (isActive || isToday) androidx.compose.foundation.BorderStroke(1.dp, Olive.copy(alpha = if (isActive) 0.7f else 0.35f)) else null,
                        modifier = Modifier.width(44.dp).clickable { onFocusDate(date) }
                    ) {
                        Column(Modifier.padding(vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(day.format(DateTimeFormatter.ofPattern("EEEEE")), color = if (isActive || isToday) Olive else Muted, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            Text(day.dayOfMonth.toString(), color = Ink, fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium, fontSize = 15.sp)
                        }
                    }
                }
            }
        }
        if (dayMeals.isEmpty()) item(key = "empty-day-$activeDate") {
            Surface(color = Panel, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CalendarMonth, contentDescription = null, tint = Olive)
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("Nothing planned for ${LocalDate.parse(activeDate).format(DateTimeFormatter.ofPattern("EEE, MMM d"))}", fontWeight = FontWeight.Medium)
                        if (canCopyPreviousWeek && !weekHasMeals) {
                            TextButton(onClick = onCopyPreviousWeek, enabled = !busy) { Text("Copy previous week") }
                        } else Text("Use Generate above to fill this week.", color = Muted, fontSize = 13.sp)
                    }
                }
            }
        }
        items(dayMeals, key = { it.id }) { meal ->
            MealCard(meal, meal.id in expanded,
                onExpand = { onToggleExpanded(meal.id) },
                onCook = { onCook(meal) }, onReplace = { onReplace(meal) }, onSaveRecipe = { onSaveRecipe(meal) }, busy = busy)
        }
        if (dayMeals.size == 4 && dayMeals.all { it.calories > 0 } && familyMembers.isNotEmpty()) {
            item(key = "family-portions") {
                FamilyPortions(familyMembers, dayMeals.sumOf { it.calories })
            }
        }
        if (hasSharedContext) item(key = "shared-context") {
            Text("Shared text will guide this plan.", color = Muted, fontSize = 12.sp)
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun DateSelector(dates: List<String>, selected: Set<String>, onChange: (Set<String>) -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = selected.containsAll(dates), onCheckedChange = { onChange(if (selected.containsAll(dates)) emptySet() else dates.toSet()) })
            Text("All planned days", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(10.dp)); Text("${selected.size} selected", fontSize = 12.sp, color = Muted)
        }
        dates.map { it to LocalDate.parse(it) }
            .groupBy({ (_, date) -> date.with(java.time.DayOfWeek.MONDAY) }, { (dateText, _) -> dateText })
            .toSortedMap()
            .forEach { (weekStart, weekDates) ->
                Text("Week of ${weekStart.format(DateTimeFormatter.ofPattern("MMM d"))}", color = Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(weekDates) { date ->
                        val day = LocalDate.parse(date)
                        val isSelected = date in selected
                        Surface(color = if (isSelected) PanelRaised else Panel, shape = RoundedCornerShape(14.dp),
                            border = if (isSelected) androidx.compose.foundation.BorderStroke(1.dp, Olive.copy(alpha = 0.65f)) else null,
                            modifier = Modifier.clickable {
                            onChange(if (isSelected) selected - date else selected + date)
                        }) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)) {
                                Text(day.format(DateTimeFormatter.ofPattern("EE")), color = if (isSelected) Olive else Muted, fontSize = 11.sp)
                                Text(day.dayOfMonth.toString(), color = Ink, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
    }
}

@Composable
private fun MealCard(meal: Meal, expanded: Boolean, onExpand: () -> Unit, onCook: () -> Unit,
                     onReplace: () -> Unit, onSaveRecipe: () -> Unit, busy: Boolean) {
    Surface(shape = RoundedCornerShape(16.dp), color = Panel, modifier = Modifier.fillMaxWidth().clickable(onClick = onExpand)) {
        Column {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(meal.type.uppercase(), fontSize = 10.sp, color = Muted, fontWeight = FontWeight.Medium, letterSpacing = 0.8.sp)
                    Text(meal.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Ink, maxLines = 1)
                }
            }
            if (expanded) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(meal.summary, color = Muted, fontSize = 13.sp)
                    val nutrition = meal.estimatedNutrition.nutritionSummary(meal.nutritionValues(),
                        "calories" to "kcal", "protein" to "g protein")
                    if (nutrition.isNotEmpty()) {
                        Text(nutrition, color = Muted, fontSize = 12.sp)
                    }
                    if (meal.ingredients.isNotEmpty()) {
                        Text("${meal.ingredients.size} ingredients · ${meal.steps.size} steps", color = Muted, fontSize = 12.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (meal.ingredients.isNotEmpty()) TextButton(onClick = onCook) { Text("Open") }
                        TextButton(onClick = onReplace, enabled = !busy) { Text("Replace") }
                        if (meal.recipeId == null && meal.ingredients.isNotEmpty() && meal.steps.isNotEmpty()) {
                            TextButton(onClick = onSaveRecipe, enabled = !busy) { Text("Save") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CookScreen(modifier: Modifier, meal: Meal, busy: Boolean, status: String,
                       onStartCooking: () -> Unit, onAddIngredient: (String) -> Unit,
                       onMealChange: (Meal) -> Unit, onAsk: () -> Unit) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(meal.title, fontSize = 27.sp, fontWeight = FontWeight.Bold, color = Ink)
        Text(meal.summary, color = Muted)
        if (meal.steps.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(onClick = onStartCooking) { Text("Cook step by step") }
                CookingTimer(meal.title)
            }
        }
        val servings = meal.servingCount
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Servings", modifier = Modifier.weight(1f), color = Muted)
            IconButton(onClick = { onMealChange(meal.copy(servingOverride = servings - 1)) }, enabled = servings > 1) {
                Icon(Icons.Default.Remove, "Fewer servings")
            }
            Text(servings.toString())
            IconButton(onClick = { onMealChange(meal.copy(servingOverride = servings + 1)) }, enabled = servings < 12) {
                Icon(Icons.Default.Add, "More servings")
            }
        }
        NutritionRow(meal)
        SectionTitle("Ingredients")
        meal.ingredients.forEachIndexed { index, text ->
            val amount = text.scaleIngredient(meal.servings, servings)
            CheckRow(amount, index in meal.checkedIngredients, onAdd = { onAddIngredient(amount) }) { checked ->
                onMealChange(meal.copy(checkedIngredients = if (checked) meal.checkedIngredients + index else meal.checkedIngredients - index))
            }
        }
        SectionTitle("Method")
        meal.steps.forEachIndexed { index, text ->
            Row(verticalAlignment = Alignment.Top) {
                Text("${index + 1}.", color = Terracotta, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 9.dp, end = 5.dp))
                CheckRow(text, index in meal.checkedSteps) { checked ->
                    onMealChange(meal.copy(checkedSteps = if (checked) meal.checkedSteps + index else meal.checkedSteps - index))
                }
            }
        }
        TextButton(onClick = onAsk, enabled = !busy) {
            Icon(Icons.Default.AutoAwesome, contentDescription = null)
            Spacer(Modifier.width(7.dp))
            Text("Ask Gemini")
        }
        SectionTitle("Cooking notes")
        OutlinedTextField(meal.notes, { onMealChange(meal.copy(notes = it)) }, modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp), placeholder = { Text("Timing, substitutions, or what to change next time…") }, shape = RoundedCornerShape(15.dp))
        if (status.isNotBlank()) Text(status, fontSize = 12.sp, color = Muted)
        Text(if (meal.estimatedNutrition.isEmpty()) "Nutrition per serving" else "Nutrition per serving · ≈ estimated", fontSize = 11.sp, color = Muted)
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun CheckRow(text: String, checked: Boolean, onAdd: (() -> Unit)? = null, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onChange)
        Text(text, modifier = Modifier.weight(1f), textDecoration = if (checked) TextDecoration.LineThrough else TextDecoration.None, color = if (checked) Muted else Ink)
        if (onAdd != null) AddIngredientButton(text, onAdd)
    }
}

@Composable
private fun NutritionRow(meal: Meal) {
    val estimated = meal.estimatedNutrition
    val nutrition = meal.nutritionValues()
    Surface(color = PanelRaised, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Macro("Energy", estimated.nutritionAmount("calories", nutrition["calories"]), "kcal")
            Macro("Protein", estimated.nutritionAmount("protein", nutrition["protein"]), "g")
            Macro("Carbs", estimated.nutritionAmount("carbs", nutrition["carbs"]), "g")
            Macro("Fat", estimated.nutritionAmount("fat", nutrition["fat"]), "g")
            Macro("Fiber", estimated.nutritionAmount("fiber", nutrition["fiber"]), "g")
        }
    }
}

@Composable
private fun Macro(label: String, value: String, unit: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, fontSize = 9.sp, color = Muted)
        Text(value, fontWeight = FontWeight.Bold, color = Olive)
        Text(unit, fontSize = 9.sp, color = Muted)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecipesScreen(
    modifier: Modifier,
    recipes: List<Recipe>,
    bookNotes: List<BookNote>,
    recipeBooks: List<RecipeBook>,
    selectedBookId: Long?,
    busy: Boolean,
    status: String,
    photoVersion: Int,
    revealPhotoRecipeId: Long?,
    onTakePhoto: (Long) -> Unit,
    onSelectBook: (Long?) -> Unit,
    onSaveBook: (RecipeBook) -> Unit,
    onDeleteBook: (RecipeBook) -> Unit,
    onAttachToBook: (Long, Set<Long>, Set<Long>) -> Unit,
    onOpenGemini: () -> Unit,
    onScanBook: () -> Unit,
    onExportBook: () -> Unit,
    onEstimateNutrition: (List<Recipe>) -> Unit,
    onRate: (Recipe, Int) -> Unit,
    onToggleFavorite: (Recipe) -> Unit,
    onFixRecipe: (Recipe) -> Unit,
    onAddToPlan: (Recipe, Int) -> Unit,
    onStartCooking: (Recipe, Int) -> Unit,
    onSave: (Recipe) -> Unit,
    onDelete: (Recipe) -> Unit,
    onSaveNote: (BookNote) -> Unit,
    onDeleteNote: (BookNote) -> Unit
) {
    var expandedRecipes by remember { mutableStateOf(setOf<Long>()) }
    var expandedNotes by remember { mutableStateOf(setOf<Long>()) }
    LaunchedEffect(revealPhotoRecipeId) {
        revealPhotoRecipeId?.let { expandedRecipes = expandedRecipes + it }
    }
    var editing by remember { mutableStateOf<Recipe?>(null) }
    var adding by remember { mutableStateOf(false) }
    var editingNote by remember { mutableStateOf<BookNote?>(null) }
    var addingNote by remember { mutableStateOf(false) }
    var editingBook by remember { mutableStateOf<RecipeBook?>(null) }
    var addingBook by remember { mutableStateOf(false) }
    var attachingBook by remember { mutableStateOf<RecipeBook?>(null) }
    var showAddMenu by remember { mutableStateOf(false) }
    var bookTab by remember { mutableStateOf("All") } // "All", "Recipes", "Notes"
    var filters by remember { mutableStateOf(RecipeFilters()) }
    var showSearch by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var servingCounts by remember { mutableStateOf(emptyMap<Long, Int>()) }

    val selectedBook = remember(recipeBooks, selectedBookId) {
        recipeBooks.firstOrNull { it.id == selectedBookId }
    }
    val bookRecipes = remember(recipes, selectedBookId) {
        if (selectedBookId == null) recipes else recipes.filter { it.bookId == selectedBookId }
    }
    val bookFilteredNotes = remember(bookNotes, selectedBookId) {
        if (selectedBookId == null) bookNotes else bookNotes.filter { it.bookId == selectedBookId }
    }

    val availableCategories = remember(bookRecipes) {
        val cats = bookRecipes.mapNotNull { it.category.trim().takeIf(String::isNotEmpty) }.distinct().sorted()
        if (bookRecipes.any { it.category.isBlank() } && cats.isNotEmpty()) cats + "Uncategorized" else cats
    }
    val availableTags = remember(bookRecipes) {
        bookRecipes.flatMap { it.tags }.map(String::trim).filter(String::isNotEmpty).distinct().sorted()
    }
    val visibleRecipes = remember(bookRecipes, query, filters) { filters.applyTo(bookRecipes, query) }
    val visibleNotes = remember(bookFilteredNotes, query, filters) {
        filterBookNotes(bookFilteredNotes, query, section = filters.category?.takeIf { it != "Uncategorized" }, tag = filters.tag)
    }
    val missingNutritionRecipes = remember(bookRecipes) {
        bookRecipes.filter { r -> r.ingredients.isNotEmpty() && (nutritionFields - r.nutritionValues().keys).isNotEmpty() }
    }

    if (adding || editing != null) androidx.compose.ui.window.Dialog(onDismissRequest = { adding = false; editing = null }) {
        Surface(shape = RoundedCornerShape(20.dp), color = Panel, modifier = Modifier.fillMaxWidth().heightIn(max = 650.dp)) {
            val currentEditing = editing
            RecipeEditor(
                recipe = currentEditing,
                books = recipeBooks,
                defaultBookId = selectedBookId,
                otherRecipes = currentEditing?.let { cur -> recipes.filter { it.id != cur.id } }.orEmpty(),
                onMergeWith = currentEditing?.let { cur ->
                    { source, deleteSource ->
                        onSave(cur.mergeWith(source))
                        if (deleteSource) onDelete(source)
                        adding = false
                        editing = null
                    }
                },
                onSave = { onSave(it); adding = false; editing = null },
                onDelete = { onDelete(it); adding = false; editing = null },
                onDismiss = { adding = false; editing = null }
            )
        }
    }
    if (addingNote || editingNote != null) androidx.compose.ui.window.Dialog(onDismissRequest = { addingNote = false; editingNote = null }) {
        Surface(shape = RoundedCornerShape(20.dp), color = Panel, modifier = Modifier.fillMaxWidth().heightIn(max = 650.dp)) {
            val currentNote = editingNote
            BookNoteEditor(
                note = currentNote,
                books = recipeBooks,
                defaultBookId = selectedBookId,
                otherNotes = currentNote?.let { cur -> bookNotes.filter { it.id != cur.id } }.orEmpty(),
                onMergeWith = currentNote?.let { cur ->
                    { source, deleteSource ->
                        onSaveNote(cur.mergeWith(source))
                        if (deleteSource) onDeleteNote(source)
                        addingNote = false
                        editingNote = null
                    }
                },
                onSave = { onSaveNote(it); addingNote = false; editingNote = null },
                onDelete = { onDeleteNote(it); addingNote = false; editingNote = null },
                onDismiss = { addingNote = false; editingNote = null }
            )
        }
    }
    if (addingBook || editingBook != null) androidx.compose.ui.window.Dialog(onDismissRequest = { addingBook = false; editingBook = null }) {
        Surface(shape = RoundedCornerShape(20.dp), color = Panel, modifier = Modifier.fillMaxWidth().heightIn(max = 500.dp)) {
            RecipeBookEditor(editingBook,
                onSave = { onSaveBook(it); addingBook = false; editingBook = null },
                onDelete = { onDeleteBook(it); addingBook = false; editingBook = null },
                onDismiss = { addingBook = false; editingBook = null })
        }
    }
    attachingBook?.let { book ->
        AttachToBookDialog(
            book = book,
            allRecipes = recipes,
            allNotes = bookNotes,
            onSave = { rIds, nIds ->
                onAttachToBook(book.id, rIds, nIds)
                attachingBook = null
            },
            onDismiss = { attachingBook = null }
        )
    }

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${bookRecipes.size} recipes · ${bookFilteredNotes.size} notes", color = Muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                if (recipes.isNotEmpty() || bookNotes.isNotEmpty()) IconButton(onClick = {
                    showSearch = !showSearch
                    if (!showSearch) query = ""
                }) { Icon(if (showSearch) Icons.Default.Close else Icons.Default.Search,
                    contentDescription = if (showSearch) "Close search" else "Search book", tint = Olive) }
                IconButton(enabled = !busy, onClick = onScanBook) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = "Scan book pages", tint = Olive)
                }
                IconButton(enabled = !busy && (bookRecipes.isNotEmpty() || bookFilteredNotes.isNotEmpty()), onClick = onExportBook) {
                    Icon(Icons.Default.Description, contentDescription = "Export Google Doc", tint = Olive)
                }
                Box {
                    IconButton(onClick = { showAddMenu = true }) {
                        Icon(Icons.Default.Add, contentDescription = "Add to book", tint = Olive)
                    }
                    DropdownMenu(expanded = showAddMenu, onDismissRequest = { showAddMenu = false }) {
                        DropdownMenuItem(text = { Text("New recipe book") }, onClick = { showAddMenu = false; addingBook = true })
                        DropdownMenuItem(text = { Text("Add recipe") }, onClick = { showAddMenu = false; adding = true })
                        DropdownMenuItem(text = { Text("Add text page / note") }, onClick = { showAddMenu = false; addingNote = true })
                    }
                }
                IconButton(enabled = !busy, onClick = onOpenGemini) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = "Chat with book", tint = Olive)
                }
            }
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                item {
                    FilterChip(
                        selected = selectedBookId == null,
                        onClick = { onSelectBook(null) },
                        label = { Text("All (${recipes.size})") }
                    )
                }
                items(recipeBooks, key = { "book-chip-${it.id}" }) { book ->
                    val count = recipes.count { it.bookId == book.id } + bookNotes.count { it.bookId == book.id }
                    FilterChip(
                        selected = selectedBookId == book.id,
                        onClick = { onSelectBook(if (selectedBookId == book.id) null else book.id) },
                        label = { Text("${book.title} ($count)") }
                    )
                }
                item {
                    AssistChip(
                        onClick = { addingBook = true },
                        leadingIcon = { Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("New book") }
                    )
                }
            }
        }
        if (selectedBook != null) item {
            Surface(color = PanelRaised, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(selectedBook.title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Ink)
                            if (selectedBook.subtitle.isNotBlank()) {
                                Text(selectedBook.subtitle, fontSize = 12.sp, color = Olive)
                            }
                            if (selectedBook.description.isNotBlank()) {
                                Text(selectedBook.description, fontSize = 12.sp, color = Muted)
                            }
                        }
                        IconButton(onClick = { editingBook = selectedBook }) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit book", tint = Muted)
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilledTonalButton(onClick = { attachingBook = selectedBook }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                            Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Attach recipes", fontSize = 12.sp)
                        }
                        OutlinedButton(onClick = onScanBook, enabled = !busy, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                            Text("Scan pages", fontSize = 12.sp)
                        }
                        OutlinedButton(onClick = onExportBook, enabled = !busy && (bookRecipes.isNotEmpty() || bookFilteredNotes.isNotEmpty()),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                            Text("Export Doc", fontSize = 12.sp)
                        }
                    }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("All" to "All", "Recipes" to "Recipes (${visibleRecipes.size})", "Notes" to "Notes & Tips (${visibleNotes.size})").forEach { (key, label) ->
                    FilterChip(selected = bookTab == key, onClick = { bookTab = key }, label = { Text(label) })
                }
            }
        }
        if (showSearch && (recipes.isNotEmpty() || bookNotes.isNotEmpty())) item {
            OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(),
                label = { Text("Search recipes, ingredients, tips, notes…") }, singleLine = true)
        }
        if (bookRecipes.isNotEmpty()) item {
            RecipeFilterControls(filters, availableCategories, availableTags, onChange = { filters = it })
        }
        if (missingNutritionRecipes.isNotEmpty()) item {
            TextButton(enabled = !busy, onClick = { onEstimateNutrition(missingNutritionRecipes) },
                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp)) {
                Icon(Icons.Default.AutoAwesome, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Estimate approx nutrition for ${missingNutritionRecipes.size} recipe(s)", fontSize = 12.sp)
            }
        }
        if (status.isNotBlank() && status != "Done") item { Text(status, color = Muted, fontSize = 13.sp) }

        if (bookRecipes.isEmpty() && bookFilteredNotes.isEmpty()) item {
            Surface(color = Panel, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (selectedBook != null) "\"${selectedBook.title}\" has no recipes or notes yet" else "Your recipe collection is empty", fontWeight = FontWeight.SemiBold)
                    Text(
                        if (selectedBook != null) "Tap Attach recipes above to add existing recipes, or Scan pages to import cookbook photos into this book."
                        else "Tap New book to create a recipe book, Scan pages to import cookbook photos, or + to add a recipe or note page.",
                        color = Muted, fontSize = 13.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (selectedBook != null) {
                            FilledTonalButton(onClick = { attachingBook = selectedBook }) { Text("Attach recipes") }
                        } else {
                            FilledTonalButton(onClick = { addingBook = true }) { Text("New book") }
                        }
                        TextButton(onClick = onScanBook, enabled = !busy) { Text("Scan pages") }
                    }
                }
            }
        }

        if (bookTab != "Recipes" && visibleNotes.isNotEmpty()) {
            item { Text("Notes & Tips Pages", color = Terracotta, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp)) }
            items(visibleNotes, key = { "note-${it.id}" }) { note ->
                val expanded = note.id in expandedNotes
                Surface(color = Panel, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().clickable {
                    expandedNotes = if (expanded) expandedNotes - note.id else expandedNotes + note.id
                }) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(note.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                                val meta = listOfNotNull(
                                    note.section,
                                    note.pageNumber?.let { "p. $it" },
                                    if (note.isPinned) "Pinned" else null,
                                    note.tags.takeIf { it.isNotEmpty() }?.joinToString(" ") { "#$it" }
                                ).joinToString(" · ")
                                Text(meta, color = Muted, fontSize = 12.sp)
                            }
                            IconButton(onClick = { editingNote = note }) {
                                Icon(Icons.Default.Edit, contentDescription = "Edit note", tint = Muted, modifier = Modifier.size(18.dp))
                            }
                        }
                        Text(note.content, color = Muted, fontSize = 13.sp, maxLines = if (expanded) Int.MAX_VALUE else 3)
                    }
                }
            }
        }

        if (bookTab != "Notes") {
            if (visibleRecipes.isEmpty() && (recipes.isNotEmpty() || bookNotes.isNotEmpty())) item {
                Text("No recipes match these filters.", color = Muted, modifier = Modifier.padding(vertical = 12.dp))
            }
            items(visibleRecipes, key = { "recipe-${it.id}" }) { recipe ->
                val expanded = recipe.id in expandedRecipes
                val estimated = recipe.estimatedNutrition
                val nutrition = recipe.nutritionValues()
                Column(Modifier.fillMaxWidth().clickable {
                    expandedRecipes = if (expanded) expandedRecipes - recipe.id else expandedRecipes + recipe.id
                }.padding(vertical = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(recipe.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            val cal = estimated.nutritionSummary(nutrition, "calories" to "kcal", "protein" to "g protein")
                            val time = recipe.totalTimeMinutes.takeIf { it > 0 }?.let { "${it}m" }
                            val page = recipe.pageNumber?.let { "p. $it" }
                            Text(listOfNotNull(recipe.category.takeIf(String::isNotBlank), page, time, cal.takeIf(String::isNotBlank), recipe.cuisine.takeIf(String::isNotBlank))
                                .joinToString(" · "), color = Muted, fontSize = 12.sp)
                        }
                        IconButton(onClick = { onToggleFavorite(recipe) }) {
                            Icon(if (recipe.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = "Toggle favorite", tint = if (recipe.isFavorite) Terracotta else Muted)
                        }
                        Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (expanded) "Collapse recipe" else "Expand recipe", tint = Muted)
                    }
                    if (expanded) {
                        Spacer(Modifier.height(8.dp))
                        key(photoVersion) { RecipePhoto(recipe.id, recipe.title) }
                        if (recipe.tags.isNotEmpty()) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 4.dp)) {
                                recipe.tags.forEach { tag ->
                                    AssistChip(onClick = { filters = filters.copy(tag = tag) }, label = { Text("#$tag", fontSize = 11.sp) })
                                }
                            }
                        }
                        TextButton(onClick = { onTakePhoto(recipe.id) }, enabled = !busy) {
                            Icon(Icons.Default.PhotoCamera, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Take photo")
                        }
                        val summary = estimated.nutritionSummary(nutrition, "calories" to "kcal", "protein" to "g protein",
                            "carbs" to "g carbs", "fat" to "g fat", "fiber" to "g fiber")
                        if (summary.isNotEmpty()) Text(summary, color = Muted, fontSize = 12.sp)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Servings", color = Muted, fontSize = 12.sp)
                            IconButton(onClick = { servingCounts = servingCounts + (recipe.id to ((servingCounts[recipe.id] ?: recipe.servings) - 1).coerceAtLeast(1)) }) { Text("−") }
                            Text("${servingCounts[recipe.id] ?: recipe.servings}")
                            IconButton(onClick = { servingCounts = servingCounts + (recipe.id to ((servingCounts[recipe.id] ?: recipe.servings) + 1)) }) { Text("+") }
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { editing = recipe }) { Text("Edit") }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Ingredients", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            TextButton(enabled = !busy, onClick = { onFixRecipe(recipe) }) { Text("Fix recipe") }
                        }
                        recipe.ingredients.forEach { Text("• ${it.scaleIngredient(recipe.servings, servingCounts[recipe.id] ?: recipe.servings)}", fontSize = 13.sp, color = Muted) }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Method", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            if (recipe.ingredients.isNotEmpty() && recipe.steps.isNotEmpty()) TextButton(enabled = !busy, onClick = {
                                onAddToPlan(recipe, servingCounts[recipe.id] ?: recipe.servings)
                            }) { Text("Add to plan") }
                            if (recipe.steps.isNotEmpty()) TextButton(onClick = {
                                onStartCooking(recipe, servingCounts[recipe.id] ?: recipe.servings)
                            }) { Text("Cook") }
                        }
                        recipe.steps.forEachIndexed { index, step -> Text("${index + 1}. $step", fontSize = 13.sp, color = Muted, modifier = Modifier.padding(vertical = 2.dp)) }
                        if (recipe.tips.isNotBlank()) {
                            Surface(color = PanelRaised, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                                Column(Modifier.padding(10.dp)) {
                                    Text("Tips & Tricks", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Terracotta)
                                    Text(recipe.tips, fontSize = 13.sp, color = Ink)
                                }
                            }
                        }
                        if (recipe.note.isNotBlank()) {
                            Text("Notes: ${recipe.note}", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 4.dp))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Rating", color = Muted, fontSize = 12.sp)
                            (1..5).forEach { star -> IconButton(onClick = { onRate(recipe, star) }, modifier = Modifier.size(32.dp)) {
                                Icon(if (star <= recipe.rating) Icons.Default.Star else Icons.Default.StarBorder, "Rate $star", tint = Terracotta)
                            } }
                        }
                    }
                }
                HorizontalDivider(color = PanelRaised)
            }
        }
    }
}

@Composable
private fun ChatScreen(
    modifier: Modifier,
    messages: List<ChatMessage>,
    draft: String,
    photos: List<Uri>,
    busy: Boolean,
    status: String,
    isNutrition: Boolean,
    cookingLabel: String?,
    onClearCookingContext: () -> Unit,
    onDraftChange: (String) -> Unit,
    onPickPhoto: () -> Unit,
    onRemovePhotos: () -> Unit,
    canImport: Boolean,
    onSaveCookingNote: ((String) -> Unit)?,
    onImport: () -> Unit,
    onSend: () -> Unit
) {
    val listState = rememberLazyListState()
    LaunchedEffect(messages.size, busy) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }
    Column(modifier.fillMaxSize()) {
        if (messages.isEmpty()) {
            val hint = if (isNutrition) "Try “Log one Snickers bar.”"
                else "Ask about your recipe book, update recipes or note pages, attach photos, or paste a recipe link."
            Text(hint, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            itemsIndexed(messages, key = { index, message -> "$index-${message.role}" }) { index, message ->
                val isUser = message.role == "user"
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start) {
                    Surface(
                        color = if (isUser) PanelRaised else Panel,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.widthIn(max = 330.dp)
                    ) {
                        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(if (isUser) "YOU" else "GEMINI", color = if (isUser) Olive else Terracotta, fontWeight = FontWeight.Bold, fontSize = 10.sp, letterSpacing = 1.sp)
                            if (message.photoAttached) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Icon(Icons.Default.Image, null, tint = Muted, modifier = Modifier.size(17.dp))
                                    Text("Photo(s) attached", color = Muted, fontSize = 11.sp)
                                }
                            }
                            val text = remember(message) {
                                if (isUser) AnnotatedString(message.text) else replyWithSourceLinks(message.text)
                            }
                            SelectionContainer { Text(text, color = Ink, fontSize = 14.sp) }
                            if (!isUser && index == messages.lastIndex && onSaveCookingNote != null) {
                                TextButton(onClick = { onSaveCookingNote(message.text) }, enabled = !busy) {
                                    Text("Save to cooking notes")
                                }
                            }
                        }
                    }
                }
            }
            if (busy) item { Text("Gemini is thinking…", color = Muted, fontSize = 12.sp) }
        }
        if (status.isNotBlank() && !busy && status != "Done") {
            Text(status, color = if (status.contains("error", true) || status.contains("key", true)) Terracotta else Muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp))
        }
        Surface(color = Panel) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                if (cookingLabel != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(cookingLabel, color = Olive, fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(1f))
                        IconButton(onClick = onClearCookingContext, enabled = !busy, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Default.Close, "Remove cooking context", tint = Muted)
                        }
                    }
                }
                if (canImport) {
                    TextButton(onClick = onImport, enabled = !busy) { Text("Add recipes") }
                }
                if (photos.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().padding(bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Image, null, tint = Olive, modifier = Modifier.size(18.dp))
                        Text("${photos.size} photo(s) ready to send", color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f).padding(start = 6.dp))
                        IconButton(onClick = onRemovePhotos, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.Close, "Remove photos", tint = Muted) }
                    }
                }
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = onPickPhoto, enabled = !busy) { Icon(Icons.Default.AttachFile, "Attach photos", tint = Olive) }
                    OutlinedTextField(
                        value = draft,
                        onValueChange = onDraftChange,
                        modifier = Modifier.weight(1f),
                        placeholder = { Text(if (isNutrition) "Log food or ask about nutrition…" else "Chat with your recipe book…") },
                        maxLines = 4,
                        shape = RoundedCornerShape(18.dp)
                    )
                    IconButton(onClick = onSend, enabled = !busy && (draft.isNotBlank() || photos.isNotEmpty())) {
                        Icon(Icons.AutoMirrored.Filled.Send, "Send to Gemini", tint = Olive)
                    }
                }
            }
        }
    }
}

@Composable
private fun ShoppingScreen(modifier: Modifier, plan: List<Meal>, selected: Set<String>, shopping: ShoppingListSnapshot,
                           busy: Boolean, status: String, outOfDate: Boolean,
                           onSelectDates: (Set<String>) -> Unit, onGenerate: () -> Unit, onOpenPlan: () -> Unit,
                           onOpenMeal: (Meal) -> Unit,
                           onToggleItem: (String) -> Unit, onEditItem: (String?, String?) -> Unit) {
    val shoppingText = shopping.text
    val checkedItemIds = shopping.checkedItemIds
    val dates = plan.map { it.date }.distinct().sorted()
    val hasList = shoppingText.isNotBlank()
    val groups = remember(shoppingText) { shoppingGroups(shoppingText) }
    var showDateSelection by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<GroceryItem?>(null) }
    var adding by remember { mutableStateOf(false) }
    var itemText by remember { mutableStateOf("") }
    var linkedItem by remember { mutableStateOf<GroceryItem?>(null) }
    val mealsByLink = remember(plan) { plan.associateBy(Meal::shoppingLink) }
    linkedItem?.let { item ->
        val meals = shopping.mealLinks[item.id].orEmpty().mapNotNull(mealsByLink::get)
            .sortedWith(compareBy({ it.date }, { mealOrder(it.type) }))
        AlertDialog(
            onDismissRequest = { linkedItem = null },
            title = { Text(item.text) },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    meals.forEach { meal ->
                        Column(Modifier.fillMaxWidth().clickable {
                            linkedItem = null
                            onOpenMeal(meal)
                        }.padding(vertical = 10.dp)) {
                            Text(meal.title, color = Olive)
                            Text("${LocalDate.parse(meal.date).format(DateTimeFormatter.ofPattern("EEE, MMM d"))} · ${meal.type}",
                                color = Muted, fontSize = 12.sp)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { linkedItem = null }) { Text("Done") } }
        )
    }
    if (adding || editing != null) {
        AlertDialog(
            onDismissRequest = { adding = false; editing = null },
            title = { Text(if (adding) "Add item" else "Edit item") },
            text = { OutlinedTextField(itemText, { itemText = it }, label = { Text("Item") }, singleLine = true) },
            confirmButton = { TextButton(enabled = itemText.isNotBlank(), onClick = {
                onEditItem(editing?.id, itemText)
                adding = false
                editing = null
            }) { Text("Save") } },
            dismissButton = {
                Row {
                    if (editing != null) TextButton(onClick = {
                        onEditItem(editing?.id, null)
                        editing = null
                    }) { Text("Remove") }
                    TextButton(onClick = { adding = false; editing = null }) { Text("Cancel") }
                }
            }
        )
    }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (outOfDate) item {
            Text("Shopping list may be out of date. Rebuild to match the plan.", color = Terracotta, fontSize = 13.sp)
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { itemText = ""; adding = true }, enabled = !busy) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Text("Add item")
                }
            }
        }
        if (dates.isEmpty() && !hasList) {
            item {
                Surface(color = Panel, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Your plan is empty", fontWeight = FontWeight.SemiBold)
                        Text("Add meals in Plan before building a grocery list.", color = Muted, fontSize = 13.sp)
                        FilledTonalButton(onClick = onOpenPlan) { Text("Open Plan") }
                    }
                }
            }
        } else if (dates.isNotEmpty()) {
            if (hasList) {
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("${selected.size} days selected", color = Muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = { showDateSelection = !showDateSelection }) {
                            Text(if (showDateSelection) "Done" else "Change days")
                        }
                    }
                }
                if (showDateSelection) item { DateSelector(dates, selected, onSelectDates) }
            } else {
                item { Text("Choose days", color = Muted, fontSize = 13.sp) }
                item { DateSelector(dates, selected, onSelectDates) }
            }
            if (!hasList && selected.isEmpty()) item {
                Text("Select at least one planned day to continue.", color = Muted, fontSize = 12.sp)
            }
            if (!hasList) item {
                FilledTonalButton(onClick = onGenerate, enabled = !busy && selected.isNotEmpty(), modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(15.dp), contentPadding = PaddingValues(13.dp)) {
                    Icon(Icons.Default.AutoAwesome, null); Spacer(Modifier.width(8.dp)); Text(if (busy) "Building…" else "Create list")
                }
            }
        }
        if (hasList) {
            if (status.isNotBlank() && status != "Done") item { Text(status, color = Muted, fontSize = 12.sp) }
            if (groups.isEmpty()) item { Text("This list is empty.", color = Muted) }
            groups.forEach { group ->
                item(key = "grocery-category-${group.name}") {
                    Text(group.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Olive)
                }
                itemsIndexed(group.items, key = { _, item -> item.id }) { _, groceryItem ->
                    val hasMeals = shopping.mealLinks[groceryItem.id].orEmpty().any(mealsByLink::containsKey)
                    Row(Modifier.fillMaxWidth().clickable(enabled = !busy) {
                        if (hasMeals) linkedItem = groceryItem else onToggleItem(groceryItem.id)
                    }.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = groceryItem.id in checkedItemIds, enabled = !busy, onCheckedChange = {
                            onToggleItem(groceryItem.id)
                        })
                        Text(groceryItem.text, color = if (groceryItem.id in checkedItemIds) Muted else Ink, modifier = Modifier.weight(1f),
                            textDecoration = if (hasMeals) TextDecoration.Underline else TextDecoration.None)
                        IconButton(onClick = { editing = groceryItem; itemText = groceryItem.text }, enabled = !busy) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit ${groceryItem.text}", tint = Muted)
                        }
                    }
                }
            }
        } else if (status.isNotBlank() && status != "Done") item { Text(status, color = if (status.contains("API key", true) || status.startsWith("Gemini API")) Terracotta else Muted, fontSize = 12.sp) }
    }
}

@Composable
private fun ShopExportBar(activePart: Int, parts: List<String>, onPartChange: (Int) -> Unit, onCopy: (Int) -> Unit) {
    if (parts.isEmpty()) return
    Surface(color = Panel) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onPartChange(activePart - 1) }, enabled = activePart > 0) { Icon(Icons.Default.ChevronLeft, "Previous copy page") }
            Text("${activePart + 1}/${parts.size}", color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            IconButton(onClick = { onPartChange(activePart + 1) }, enabled = activePart < parts.lastIndex) { Icon(Icons.Default.ChevronRight, "Next copy page") }
            FilledTonalButton(onClick = { onCopy(activePart) }, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
                Text(if (activePart == 0) "Copy & open Walmart" else "Copy for Sparky", maxLines = 1)
            }
        }
    }
}

@Composable
private fun SettingsScreen(modifier: Modifier, hasGeminiKey: Boolean, prompt: String, refineText: String, servings: Int, useSharedText: Boolean, busy: Boolean, status: String,
                           model: GeminiModel, onModelChange: (GeminiModel) -> Unit,
                           onGeminiKeyChange: (String) -> Unit, onPromptChange: (String) -> Unit, onRefineTextChange: (String) -> Unit,
                           onServingsChange: (Int) -> Unit, onUseSharedTextChange: (Boolean) -> Unit, onRefine: () -> Unit,
                           familyMembers: List<FamilyMember>, onFamilyChange: (List<FamilyMember>) -> Unit,
                           exportStatus: String, onExport: () -> Unit, onImport: () -> Unit, onExportBook: () -> Unit) {
    var showModels by remember { mutableStateOf(false) }
    var editPrompt by remember { mutableStateOf(false) }
    var showRefine by remember { mutableStateOf(false) }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Gemini", fontWeight = FontWeight.SemiBold)
        ApiKeySetting("Gemini", hasGeminiKey, enabled = !busy, onKeyChange = onGeminiKeyChange)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Model", modifier = Modifier.weight(1f), color = Muted)
            Box {
                TextButton(onClick = { showModels = true }, enabled = !busy) {
                    Text(model.label)
                    Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                }
                DropdownMenu(expanded = showModels, onDismissRequest = { showModels = false }) {
                    GeminiModel.entries.forEach { option ->
                        DropdownMenuItem(text = { Text(option.label) }, onClick = {
                            onModelChange(option)
                            showModels = false
                        }, leadingIcon = {
                            if (option == model) Icon(Icons.Default.Check, contentDescription = "Selected")
                        })
                    }
                }
            }
        }
        HorizontalDivider(color = PanelRaised)
        Text("Planning", fontWeight = FontWeight.SemiBold)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(if (familyMembers.isEmpty()) "Servings" else "Family plan servings", modifier = Modifier.weight(1f), color = Muted)
            if (familyMembers.isEmpty()) {
                IconButton(onClick = { onServingsChange(servings - 1) }, enabled = servings > 1) { Icon(Icons.Default.Remove, "Fewer servings") }
                Text(servings.toString(), fontWeight = FontWeight.SemiBold, modifier = Modifier.widthIn(min = 28.dp))
                IconButton(onClick = { onServingsChange(servings + 1) }, enabled = servings < 12) { Icon(Icons.Default.Add, "More servings") }
            } else {
                Text(familyMembers.size.toString(), fontWeight = FontWeight.SemiBold)
            }
        }
        Text("Excludes fish and mushrooms", color = Muted, fontSize = 13.sp)
        Row(Modifier.fillMaxWidth().clickable { editPrompt = !editPrompt }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Meal preferences", fontWeight = FontWeight.Medium)
            }
            IconButton(onClick = { editPrompt = !editPrompt }) { Icon(if (editPrompt) Icons.Default.ExpandLess else Icons.Default.Edit, "Edit meal preferences", tint = Muted) }
        }
        if (editPrompt) OutlinedTextField(prompt, onPromptChange, modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp), shape = RoundedCornerShape(14.dp))
        TextButton(onClick = { showRefine = !showRefine }, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp)) {
            Icon(Icons.Default.AutoAwesome, null); Spacer(Modifier.width(6.dp)); Text(if (showRefine) "Hide refinement" else "Refine with Gemini")
        }
        if (showRefine) {
            OutlinedTextField(refineText, onRefineTextChange, modifier = Modifier.fillMaxWidth(), label = { Text("What should change?") }, placeholder = { Text("Less prep, more vegetarian lunches…") }, shape = RoundedCornerShape(14.dp))
            TextButton(onClick = onRefine, enabled = !busy && refineText.isNotBlank(), modifier = Modifier.align(Alignment.End)) {
                Text(if (busy) "Refining…" else "Apply")
            }
        }
        HorizontalDivider(color = PanelRaised)
        FamilyGoalsSection(familyMembers, onFamilyChange)
        HorizontalDivider(color = PanelRaised)
        Text("Sharing", fontWeight = FontWeight.SemiBold)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Use shared text in plan generation", modifier = Modifier.weight(1f), color = Muted)
            Switch(checked = useSharedText, onCheckedChange = onUseSharedTextChange)
        }
        TextButton(onClick = onExportBook) { Text("Export formatted recipe book (Google Doc)") }
        TextButton(onClick = onExport) { Text("Export JSON backup (recipes, notes, plans, shopping)") }
        TextButton(onClick = onImport) { Text("Import JSON backup (adds new items)") }
        if (exportStatus.isNotBlank()) Text(exportStatus, color = Muted, fontSize = 12.sp)
        if (status.isNotBlank() && status != "Done") Text(status, color = Muted, fontSize = 12.sp)
    }
}

@Composable
private fun ApiKeySetting(service: String, configured: Boolean, enabled: Boolean, onKeyChange: (String) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(if (configured) "API key set" else "No API key set", modifier = Modifier.weight(1f), color = Muted)
        TextButton(onClick = { editing = true }, enabled = enabled) {
            Text(if (configured) "Replace key" else "Add key")
        }
        if (configured) {
            TextButton(onClick = { removing = true }, enabled = enabled) { Text("Remove") }
        }
    }
    if (editing) {
        var draft by remember { mutableStateOf("") }
        var saveFailed by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text(if (configured) "Replace $service API key" else "Add $service API key") },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it; saveFailed = false },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("New API key") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = PasswordVisualTransformation(),
                    isError = saveFailed,
                    supportingText = if (saveFailed) {
                        { Text("Couldn't save the key. Try again.") }
                    } else null
                )
            },
            confirmButton = {
                TextButton(enabled = draft.isNotBlank(), onClick = {
                    try {
                        onKeyChange(draft.trim())
                        editing = false
                    } catch (_: Exception) {
                        saveFailed = true
                    }
                }) { Text("Save key") }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancel") } }
        )
    }
    if (removing) AlertDialog(
        onDismissRequest = { removing = false },
        title = { Text("Remove $service API key?") },
        confirmButton = {
            TextButton(onClick = {
                onKeyChange("")
                removing = false
            }) { Text("Remove key") }
        },
        dismissButton = { TextButton(onClick = { removing = false }) { Text("Cancel") } }
    )
}

@Composable
private fun SectionTitle(title: String) {
    Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Ink)
}

private val recipeLinkPattern = Regex("""https?://[^\s<>"',]+""", RegexOption.IGNORE_CASE)

private fun recipeLinks(text: String): List<String> = recipeLinkPattern.findAll(text)
    .map { it.value.trimEnd('.', ';', ')', ']', '}') }.distinct().toList()

private fun Recipe.matchesCookingMeal(meal: Meal): Boolean =
    ingredients == meal.ingredients && steps == meal.steps && servings == meal.servings

private fun replyWithSourceLinks(text: String) = buildAnnotatedString {
    append(text)
    Regex("^https?://[^\\s<>]+$", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)).findAll(text).forEach { match ->
        addLink(LinkAnnotation.Url(match.value, TextLinkStyles(style = SpanStyle(color = Olive, textDecoration = TextDecoration.Underline))),
            match.range.first, match.range.last + 1)
    }
}

private suspend fun encodeImage(context: Context, uri: Uri): Pair<String, String> = withContext(Dispatchers.IO) {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri).use { input ->
        requireNotNull(input) { "Couldn't open that photo." }
        BitmapFactory.decodeStream(input, null, bounds)
    }
    require(bounds.outWidth > 0 && bounds.outHeight > 0) { "That attachment isn't a readable image." }
    var sampleSize = 1
    while (bounds.outWidth / sampleSize > 1600 || bounds.outHeight / sampleSize > 1600) sampleSize *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    val bitmap = context.contentResolver.openInputStream(uri).use { input ->
        requireNotNull(input) { "Couldn't open that photo." }
        BitmapFactory.decodeStream(input, null, options)
    } ?: error("Couldn't decode that photo.")
    val maxDimension = maxOf(bitmap.width, bitmap.height)
    val scaled = if (maxDimension > 1600) {
        val scale = 1600f / maxDimension
        Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true)
    } else bitmap
    if (scaled !== bitmap) bitmap.recycle()
    val bytes = ByteArrayOutputStream().use { output ->
        scaled.compress(Bitmap.CompressFormat.JPEG, 84, output)
        output.toByteArray()
    }
    scaled.recycle()
    require(bytes.size <= 6 * 1024 * 1024) { "That photo is too large to send. Choose a smaller image." }
    Base64.encodeToString(bytes, Base64.NO_WRAP) to "image/jpeg"
}

private fun uriDisplayName(context: Context, uri: Uri): String {
    runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return cursor.getString(idx).orEmpty()
            }
        }
    }
    return uri.lastPathSegment.orEmpty()
}

private val naturalTokenRegex = Regex("(\\d+|\\D+)")

private fun naturalNameCompare(a: String, b: String): Int {
    val tokensA = naturalTokenRegex.findAll(a).map { it.value }.toList()
    val tokensB = naturalTokenRegex.findAll(b).map { it.value }.toList()
    val count = minOf(tokensA.size, tokensB.size)
    for (i in 0 until count) {
        val ta = tokensA[i]
        val tb = tokensB[i]
        val na = ta.toLongOrNull()
        val nb = tb.toLongOrNull()
        val cmp = if (na != null && nb != null) na.compareTo(nb) else ta.compareTo(tb, ignoreCase = true)
        if (cmp != 0) return cmp
    }
    return tokensA.size.compareTo(tokensB.size)
}

private fun mealOrder(type: String) = when (type) { "Breakfast" -> 0; "Lunch" -> 1; "Dinner" -> 2; else -> 3 }
private fun LocalDate.weekDates() = List(7) { plusDays(it.toLong()).toString() }.toSet()
private fun weekLabel(dates: List<String>): String {
    if (dates.isEmpty()) return ""
    val start = runCatching { LocalDate.parse(dates.first()) }.getOrNull() ?: return ""
    val end = runCatching { LocalDate.parse(dates.last()) }.getOrNull() ?: return ""
    return if (start.month == end.month) "${start.format(DateTimeFormatter.ofPattern("MMM d"))} – ${end.dayOfMonth}"
    else "${start.format(DateTimeFormatter.ofPattern("MMM d"))} – ${end.format(DateTimeFormatter.ofPattern("MMM d"))}"
}
