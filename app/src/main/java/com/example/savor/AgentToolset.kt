package com.example.savor

import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.UUID

internal class AgentToolset(
    private val client: GeminiClient,
    private val bridge: AgentAppBridge,
    private val model: GeminiModel,
    private val latestUserMessage: String,
    private val previousModelAnswer: String
) {
    private val validMealTypes = listOf("Breakfast", "Lunch", "Dinner", "Snack")

    fun declarationsFor(activeDomains: Set<AgentToolDomain>): JSONArray {
        val array = JSONArray().put(loadToolsetDeclaration())
        activeDomains.sortedBy { it.ordinal }.forEach { domain ->
            domainDeclarations(domain).forEach(array::put)
        }
        return array
    }

    suspend fun execute(
        name: String,
        args: JSONObject,
        activeDomains: MutableSet<AgentToolDomain>,
        changes: MutableList<String>,
        webResults: MutableList<String>
    ): JSONObject {
        if (name == "load_toolset") {
            val requested = args.optJSONArray("domains").toStrings()
                .mapNotNull(AgentToolDomain::fromId)
                .toSet()
            if (requested.isEmpty()) {
                return JSONObject()
                    .put("error", "Specify one or more valid domains: ${AgentToolDomain.entries.joinToString { it.id }}")
            }
            activeDomains += requested
            bridge.reportProgress("Loaded ${requested.joinToString { it.id.replace('_', ' ') }} tools…")
            val toolNames = requested.flatMap { d -> domainDeclarations(d).map { it.getString("name") } }
            return JSONObject()
                .put("loaded_domains", JSONArray(requested.map { it.id }))
                .put("enabled_tools", JSONArray(toolNames))
                .put("note", "These tools are now active. Call them in your next step.")
        }

        bridge.reportProgress(progressLabelFor(name))
        return when (name) {
            // --- RECIPES ---
            "search_recipes" -> searchRecipes(args)
            "get_recipes" -> getRecipes(args)
            "bulk_add_recipes" -> bulkAddRecipes(args, changes)
            "bulk_update_recipes" -> bulkUpdateRecipes(args, changes)
            "merge_recipes" -> mergeRecipes(args, changes)
            "bulk_delete_recipes" -> bulkDeleteRecipes(args, changes)

            // --- BOOKS & NOTES ---
            "list_library_overview" -> listLibraryOverview()
            "bulk_manage_books" -> bulkManageBooks(args, changes)
            "search_book_notes" -> searchBookNotes(args)
            "bulk_add_book_notes" -> bulkAddBookNotes(args, changes)
            "bulk_update_book_notes" -> bulkUpdateBookNotes(args, changes)
            "merge_or_delete_book_notes" -> mergeOrDeleteBookNotes(args, changes)

            // --- MEAL PLAN ---
            "get_meal_plan" -> getMealPlan(args)
            "generate_week_plan" -> generateWeekPlan(args, changes)
            "bulk_update_meal_plan" -> bulkUpdateMealPlan(args, changes)

            // --- SHOPPING ---
            "get_shopping_list" -> getShoppingList()
            "rebuild_shopping_list" -> rebuildShoppingList(args, changes)
            "bulk_update_shopping_list" -> bulkUpdateShoppingList(args, changes)

            // --- NUTRITION & FAMILY ---
            "get_nutrition_overview" -> getNutritionOverview(args)
            "bulk_manage_food_log" -> bulkManageFoodLog(args, changes)
            "bulk_manage_family_members" -> bulkManageFamilyMembers(args, changes)

            // --- SETTINGS & COOKING ---
            "get_app_settings" -> getAppSettings()
            "update_app_settings" -> updateAppSettings(args, changes)
            "manage_active_cooking" -> manageActiveCooking(args, changes)

            // --- WEB RECIPES ---
            "find_online_recipes" -> {
                val summary = client.findOnlineRecipesTool(args, latestUserMessage, previousModelAnswer, model)
                webResults.add(summary)
                JSONObject().put("message", "The app will display the web recipe search result.")
            }
            "inspect_or_import_urls" -> inspectOrImportUrls(args, changes)

            else -> JSONObject().put("error", "Tool '$name' is not loaded or does not exist. Call load_toolset first.")
        }
    }

    private fun progressLabelFor(toolName: String): String = when (toolName) {
        "search_recipes", "get_recipes" -> "Reading recipes…"
        "bulk_add_recipes" -> "Saving recipes…"
        "bulk_update_recipes" -> "Updating recipes…"
        "merge_recipes" -> "Merging recipes…"
        "bulk_delete_recipes" -> "Preparing recipe deletion…"
        "list_library_overview" -> "Checking recipe library…"
        "bulk_manage_books" -> "Updating recipe books…"
        "search_book_notes" -> "Reading book notes…"
        "bulk_add_book_notes", "bulk_update_book_notes", "merge_or_delete_book_notes" -> "Updating book notes…"
        "get_meal_plan" -> "Checking meal plan…"
        "generate_week_plan" -> "Generating 7-day meal plan…"
        "bulk_update_meal_plan" -> "Updating meal plan…"
        "get_shopping_list" -> "Reading shopping list…"
        "rebuild_shopping_list" -> "Rebuilding shopping list…"
        "bulk_update_shopping_list" -> "Updating shopping list…"
        "get_nutrition_overview" -> "Checking nutrition & targets…"
        "bulk_manage_food_log" -> "Updating food log…"
        "bulk_manage_family_members" -> "Updating family calorie goals…"
        "get_app_settings", "update_app_settings" -> "Updating preferences…"
        "manage_active_cooking" -> "Updating active cooking view…"
        "find_online_recipes", "inspect_or_import_urls" -> "Checking web recipes…"
        else -> "Working…"
    }

    // =========================================================================
    // 1. RECIPES IMPLEMENTATIONS
    // =========================================================================

    private fun filterLibraryRecipes(all: List<Recipe>, args: JSONObject, prefix: String = ""): List<Recipe> {
        val query = args.optString("${prefix}query").trim()
        val category = args.optString("${prefix}category").trim()
        val cuisine = args.optString("${prefix}cuisine").trim()
        val tag = args.optString("${prefix}tag").trim()
        val favOnly = args.optBoolean("${prefix}favorites_only", false)
        val minRating = args.optInt("${prefix}min_rating", 0)
        val missingNutOnly = args.optBoolean("${prefix}missing_nutrition_only", false)
        val hasBookFilter = args.has("${prefix}book_id") && !args.isNull("${prefix}book_id")
        val bookFilter = if (hasBookFilter) args.optLong("${prefix}book_id", -1L) else -1L
        val minPage = if (args.has("${prefix}min_page") && !args.isNull("${prefix}min_page")) args.optInt("${prefix}min_page") else null
        val maxPage = if (args.has("${prefix}max_page") && !args.isNull("${prefix}max_page")) args.optInt("${prefix}max_page") else null

        return all.filter { r ->
            val matchQ = query.isBlank() ||
                r.title.contains(query, true) ||
                r.category.contains(query, true) ||
                r.cuisine.contains(query, true) ||
                r.tips.contains(query, true) ||
                r.note.contains(query, true) ||
                r.tags.any { it.contains(query, true) } ||
                r.ingredients.any { it.contains(query, true) }
            val matchC = category.isBlank() ||
                (category.equals("Uncategorized", true) && r.category.isBlank()) ||
                r.category.equals(category, true)
            val matchCu = cuisine.isBlank() || r.cuisine.equals(cuisine, true)
            val matchT = tag.isBlank() || r.tags.any { it.equals(tag, true) }
            val matchF = !favOnly || r.isFavorite
            val matchR = r.rating >= minRating
            val matchN = !missingNutOnly || (nutritionFields - r.nutritionValues().keys).isNotEmpty()
            val matchB = when {
                !hasBookFilter || bookFilter < 0L -> true
                bookFilter == 0L -> r.bookId == null
                else -> r.bookId == bookFilter
            }
            val matchMinP = minPage == null || (r.pageNumber != null && r.pageNumber >= minPage)
            val matchMaxP = maxPage == null || (r.pageNumber != null && r.pageNumber <= maxPage)
            matchQ && matchC && matchCu && matchT && matchF && matchR && matchN && matchB && matchMinP && matchMaxP
        }
    }

    private fun searchRecipes(args: JSONObject): JSONObject {
        val filtered = filterLibraryRecipes(bridge.database.all(), args)
        val sorted = when (args.optString("sort_by", "title").lowercase()) {
            "page" -> filtered.sortedWith(compareBy<Recipe, Int?>(nullsLast()) { it.pageNumber }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.title })
            "rating" -> filtered.sortedWith(compareByDescending<Recipe> { it.rating }.thenByDescending { it.isFavorite }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.title })
            "recent" -> filtered.sortedByDescending { it.createdAt }
            "calories" -> filtered.sortedBy { it.calories.takeIf { c -> c > 0 } ?: Int.MAX_VALUE }
            "protein" -> filtered.sortedByDescending { it.protein }
            "time" -> filtered.sortedBy { it.totalTimeMinutes.takeIf { t -> t > 0 } ?: Int.MAX_VALUE }
            else -> filtered
        }
        val includeDetails = args.optBoolean("include_details", false)
        val maxLimit = if (includeDetails) 15 else 100
        val limit = args.optInt("limit", if (includeDetails) 10 else 35).coerceIn(1, maxLimit)
        val offset = args.optInt("offset", 0).coerceAtLeast(0)
        val page = sorted.drop(offset).take(limit)
        return JSONObject()
            .put("total_matching", sorted.size)
            .put("offset", offset)
            .put("returned", page.size)
            .put("has_more", offset + page.size < sorted.size)
            .put("recipes", JSONArray(page.map { r -> recipeToJson(r, includeDetails) }))
    }

    private fun getRecipes(args: JSONObject): JSONObject {
        val ids = args.optJSONArray("recipe_ids").toLongs().distinct().take(15)
        if (ids.isEmpty()) return JSONObject().put("error", "Provide one or more recipe_ids.")
        val byId = bridge.database.all().associateBy { it.id }
        val found = ids.mapNotNull { byId[it] }
        val missing = ids.filterNot { it in byId }
        return JSONObject()
            .put("recipes", JSONArray(found.map { recipeToJson(it, full = true) }))
            .put("not_found_ids", JSONArray(missing))
    }

    private fun recipeToJson(recipe: Recipe, full: Boolean): JSONObject = JSONObject().apply {
        put("id", recipe.id)
        put("title", recipe.title)
        put("book_id", recipe.bookId ?: JSONObject.NULL)
        put("category", recipe.category)
        put("cuisine", recipe.cuisine)
        put("rating", recipe.rating)
        put("is_favorite", recipe.isFavorite)
        put("servings", recipe.servings)
        put("prep_time_minutes", recipe.prepTimeMinutes)
        put("cook_time_minutes", recipe.cookTimeMinutes)
        put("page_number", recipe.pageNumber ?: JSONObject.NULL)
        put("tags", JSONArray(recipe.tags))
        put("nutrition", JSONObject(recipe.nutritionValues()))
        if (full) {
            put("estimated_nutrition", JSONArray(recipe.estimatedNutrition.toList()))
            put("ingredients", JSONArray(recipe.ingredients))
            put("steps", JSONArray(recipe.steps))
            put("tips", recipe.tips)
            put("note", recipe.note)
        }
    }

    private suspend fun bulkAddRecipes(args: JSONObject, changes: MutableList<String>): JSONObject {
        val items = args.optJSONArray("recipes").objects()
        if (items.isEmpty()) return JSONObject().put("error", "Provide a non-empty recipes array.")
        val existingTitles = bridge.database.all().map { it.title.lowercase() }.toMutableSet()
        val prepared = mutableListOf<Pair<Recipe, Set<String>>>()
        val skippedDuplicates = mutableListOf<String>()
        val errors = mutableListOf<String>()

        items.forEachIndexed { idx, item ->
            val title = item.optString("title").trim()
            val ingredients = item.optJSONArray("ingredients").toStrings()
            val steps = item.optJSONArray("steps").toStrings()
            when {
                title.isBlank() || ingredients.isEmpty() || steps.isEmpty() ->
                    errors += "Item ${idx + 1} (${title.ifBlank { "untitled" }}): title, ingredients, and steps are required."
                title.lowercase() in existingTitles ->
                    skippedDuplicates += title
                else -> {
                    existingTitles += title.lowercase()
                    val reported = item.optJSONObject("reported_nutrition").nutritionValues()
                    val pageNum = if (item.has("page_number") && !item.isNull("page_number")) item.optInt("page_number", -1).takeIf { it > 0 } else null
                    val bId = if (item.has("book_id") && !item.isNull("book_id")) item.optLong("book_id", -1).takeIf { it > 0 } else null
                    val recipe = Recipe(
                        title = title,
                        category = item.optString("category", "").trim(),
                        cuisine = item.optString("cuisine", "Mediterranean").trim().ifBlank { "Other" },
                        servings = item.optInt("servings", 2).coerceAtLeast(1),
                        prepTimeMinutes = item.optInt("prep_time_minutes", 0).coerceAtLeast(0),
                        cookTimeMinutes = item.optInt("cook_time_minutes", 0).coerceAtLeast(0),
                        pageNumber = pageNum,
                        isFavorite = item.optBoolean("is_favorite", false),
                        rating = item.optInt("rating", 0).coerceIn(0, 5),
                        tags = item.optJSONArray("tags").toStrings().map(String::trim).filter(String::isNotBlank).distinct(),
                        ingredients = ingredients,
                        steps = steps,
                        tips = item.optString("tips", "").trim(),
                        note = item.optString("note", "").trim(),
                        bookId = bId
                    ).withNutrition(reported)
                    prepared += recipe to (nutritionFields - reported.keys)
                }
            }
        }

        val completed = mutableListOf<Recipe>()
        prepared.chunked(10).forEach { batch ->
            val requests = batch.map { (r, missing) -> RecipeNutritionRequest(r, missing) }
            val results = runCatching { client.completeRecipeNutrition(requests, model) }.getOrNull()
            batch.forEachIndexed { i, (fallback, _) ->
                completed += results?.getOrNull(i) ?: fallback
            }
        }

        val savedIds = completed.mapNotNull { r ->
            val id = bridge.database.save(r)
            id.takeIf { it > 0 }
        }
        if (savedIds.isNotEmpty()) {
            bridge.onLibraryChanged()
            changes += "Added ${savedIds.size} recipe(s)."
        }
        return JSONObject()
            .put("added_count", savedIds.size)
            .put("added_recipe_ids", JSONArray(savedIds))
            .put("skipped_duplicates", JSONArray(skippedDuplicates))
            .put("errors", JSONArray(errors))
    }

    private suspend fun bulkUpdateRecipes(args: JSONObject, changes: MutableList<String>): JSONObject {
        val all = bridge.database.all()
        val byId = all.associateBy { it.id }.toMutableMap()
        val modifiedIds = linkedSetOf<Long>()
        val nutritionQueue = mutableMapOf<Long, Set<String>>()
        val errors = mutableListOf<String>()

        // Mode A: shared batch patch across target_recipe_ids or filter_* criteria
        val explicitTargets = args.optJSONArray("target_recipe_ids").toLongs().toSet()
        val hasFilter = listOf("filter_query", "filter_category", "filter_cuisine", "filter_tag", "filter_book_id", "filter_favorites_only", "filter_missing_nutrition_only")
            .any { args.has(it) && !args.isNull(it) }
        val batchTargets: List<Recipe> = when {
            explicitTargets.isNotEmpty() -> explicitTargets.mapNotNull { byId[it] }
            hasFilter -> filterLibraryRecipes(byId.values.toList(), args, prefix = "filter_")
            else -> emptyList()
        }

        if (batchTargets.isNotEmpty()) {
            val clearBook = args.optBoolean("clear_book", false)
            val setBookId = if (args.has("set_book_id") && !args.isNull("set_book_id")) args.optLong("set_book_id", -1L).takeIf { it > 0 } else null
            val setCategory = if (args.has("set_category") && !args.isNull("set_category")) args.optString("set_category").trim() else null
            val setCuisine = if (args.has("set_cuisine") && !args.isNull("set_cuisine")) args.optString("set_cuisine").trim() else null
            val setFavorite = if (args.has("set_favorite") && !args.isNull("set_favorite")) args.optBoolean("set_favorite") else null
            val setRating = if (args.has("set_rating") && !args.isNull("set_rating")) args.optInt("set_rating").coerceIn(0, 5) else null
            val addTags = args.optJSONArray("add_tags").toStrings().map(String::trim).filter(String::isNotBlank)
            val removeTags = args.optJSONArray("remove_tags").toStrings().map { it.trim().lowercase() }.toSet()
            val estimateMissing = args.optBoolean("estimate_missing_nutrition", false)

            for (r in batchTargets) {
                var next = r
                if (clearBook) next = next.copy(bookId = null)
                else if (setBookId != null) next = next.copy(bookId = setBookId)
                if (setCategory != null) next = next.copy(category = setCategory)
                if (setCuisine != null && setCuisine.isNotBlank()) next = next.copy(cuisine = setCuisine)
                if (setFavorite != null) next = next.copy(isFavorite = setFavorite)
                if (setRating != null) next = next.copy(rating = setRating)
                if (addTags.isNotEmpty() || removeTags.isNotEmpty()) {
                    val updatedTags = (next.tags.filterNot { it.lowercase() in removeTags } + addTags).distinctBy { it.lowercase() }
                    next = next.copy(tags = updatedTags)
                }
                if (next != r) {
                    byId[next.id] = next
                    modifiedIds += next.id
                }
                if (estimateMissing) {
                    val missing = nutritionFields - next.nutritionValues().keys
                    if (missing.isNotEmpty() && next.ingredients.isNotEmpty()) {
                        nutritionQueue[next.id] = missing
                    }
                }
            }
        }

        // Mode B: individual per-recipe updates array
        val updates = args.optJSONArray("updates").objects()
        for (patch in updates) {
            val id = patch.optLong("recipe_id")
            val existing = byId[id]
            if (existing == null) {
                errors += "Recipe ID $id not found."
                continue
            }
            val pageNum = when {
                !patch.has("page_number") -> existing.pageNumber
                patch.isNull("page_number") -> null
                else -> patch.optInt("page_number", -1).takeIf { it > 0 }
            }
            val bId = when {
                patch.optBoolean("clear_book", false) -> null
                !patch.has("book_id") -> existing.bookId
                patch.isNull("book_id") -> null
                else -> patch.optLong("book_id", -1).takeIf { it > 0 }
            }
            val newTitle = if (patch.has("title")) patch.optString("title", existing.title).trim() else existing.title
            if (newTitle.isBlank()) {
                errors += "Recipe ID $id: title cannot be blank."
                continue
            }
            if (byId.values.any { it.id != id && it.title.equals(newTitle, ignoreCase = true) }) {
                errors += "Recipe ID $id: another saved recipe already uses title '$newTitle'."
                continue
            }
            val nextIngredients = patch.optJSONArray("ingredients")?.toStrings() ?: existing.ingredients
            val nextSteps = patch.optJSONArray("steps")?.toStrings() ?: existing.steps
            if (nextIngredients.isEmpty() || nextSteps.isEmpty()) {
                errors += "Recipe ID $id: ingredients and steps cannot be empty."
                continue
            }
            val reported = patch.optJSONObject("reported_nutrition").nutritionValues()
            val updated = existing.copy(
                title = newTitle,
                category = if (patch.has("category")) patch.optString("category", existing.category).trim() else existing.category,
                cuisine = if (patch.has("cuisine")) patch.optString("cuisine", existing.cuisine).trim().ifBlank { existing.cuisine } else existing.cuisine,
                servings = if (patch.has("servings")) patch.optInt("servings", existing.servings).coerceAtLeast(1) else existing.servings,
                prepTimeMinutes = if (patch.has("prep_time_minutes")) patch.optInt("prep_time_minutes", existing.prepTimeMinutes).coerceAtLeast(0) else existing.prepTimeMinutes,
                cookTimeMinutes = if (patch.has("cook_time_minutes")) patch.optInt("cook_time_minutes", existing.cookTimeMinutes).coerceAtLeast(0) else existing.cookTimeMinutes,
                pageNumber = pageNum,
                isFavorite = if (patch.has("is_favorite")) patch.optBoolean("is_favorite", existing.isFavorite) else existing.isFavorite,
                rating = if (patch.has("rating")) patch.optInt("rating", existing.rating).coerceIn(0, 5) else existing.rating,
                tags = patch.optJSONArray("tags")?.toStrings()?.map(String::trim)?.filter(String::isNotBlank)?.distinct() ?: existing.tags,
                ingredients = nextIngredients,
                steps = nextSteps,
                tips = if (patch.has("tips")) patch.optString("tips", existing.tips).trim() else existing.tips,
                note = if (patch.has("note")) patch.optString("note", existing.note).trim() else existing.note,
                bookId = bId
            ).withNutrition(reported)

            byId[id] = updated
            modifiedIds += id

            val requestedEst = patch.optJSONArray("estimate_nutrition").toStrings().intersect(nutritionFields)
            val fieldsToEst = if (updated.ingredients.sorted() != existing.ingredients.sorted() || updated.servings != existing.servings) {
                nutritionFields - reported.keys
            } else requestedEst - reported.keys
            if (fieldsToEst.isNotEmpty()) {
                nutritionQueue[id] = (nutritionQueue[id].orEmpty() + fieldsToEst)
            }
        }

        // Optional clarity fix on up to 5 target recipes
        if (args.optBoolean("fix_clarity", false)) {
            val fixTargets = (if (explicitTargets.isNotEmpty()) explicitTargets.mapNotNull { byId[it] } else batchTargets).take(5)
            for (r in fixTargets) {
                runCatching { client.fixRecipe(r) }
                    .onSuccess { fixed ->
                        byId[r.id] = fixed
                        modifiedIds += r.id
                        nutritionQueue.remove(r.id)
                    }
                    .onFailure { errors += "Couldn't fix '${r.title}': ${it.message}" }
            }
        }

        // Run batched nutrition estimates (capped at 40 per tool call to keep latency responsive)
        val nutritionEntries = nutritionQueue.entries.take(40)
        if (nutritionEntries.isNotEmpty()) {
            bridge.reportProgress("Estimating nutrition for ${nutritionEntries.size} recipe(s)…")
            nutritionEntries.chunked(10).forEach { chunk ->
                val reqs = chunk.mapNotNull { (id, missing) -> byId[id]?.let { id to RecipeNutritionRequest(it, missing) } }
                val estimated = runCatching { client.completeRecipeNutrition(reqs.map { it.second }, model) }.getOrNull()
                reqs.forEachIndexed { idx, (id, _) ->
                    val completed = estimated?.getOrNull(idx)
                    if (completed != null) {
                        byId[id] = completed
                        modifiedIds += id
                    }
                }
            }
        }

        modifiedIds.forEach { id -> byId[id]?.let(bridge.database::save) }
        if (modifiedIds.isNotEmpty()) {
            bridge.onLibraryChanged()
            changes += "Updated ${modifiedIds.size} recipe(s)."
        }
        return JSONObject()
            .put("updated_count", modifiedIds.size)
            .put("updated_recipe_ids", JSONArray(modifiedIds.toList()))
            .put("remaining_nutrition_queue", (nutritionQueue.size - nutritionEntries.size).coerceAtLeast(0))
            .put("errors", JSONArray(errors))
    }

    private suspend fun mergeRecipes(args: JSONObject, changes: MutableList<String>): JSONObject {
        val pairs = buildList {
            if (args.has("target_recipe_id") && args.has("source_recipe_id")) {
                add(args.optLong("target_recipe_id") to args.optLong("source_recipe_id"))
            }
            args.optJSONArray("merges").objects().forEach { obj ->
                add(obj.optLong("target_recipe_id") to obj.optLong("source_recipe_id"))
            }
        }.filter { (t, s) -> t > 0 && s > 0 && t != s }
        if (pairs.isEmpty()) return JSONObject().put("error", "Provide target_recipe_id and source_recipe_id (or merges array).")

        val queueDelete = args.optBoolean("queue_delete_sources", true)
        val sourcesToDelete = mutableListOf<Recipe>()
        val mergedIds = mutableListOf<Long>()
        val errors = mutableListOf<String>()

        for ((targetId, sourceId) in pairs) {
            val target = bridge.database.get(targetId)
            val source = bridge.database.get(sourceId)
            if (target == null || source == null) {
                errors += "Could not find both recipe IDs $targetId and $sourceId."
                continue
            }
            val merged = target.mergeWith(source)
            val withNut = if (source.ingredients.isNotEmpty()) {
                runCatching { client.completeRecipeNutrition(listOf(RecipeNutritionRequest(merged, nutritionFields)), model).single() }
                    .getOrNull() ?: merged
            } else merged
            bridge.database.save(withNut)
            mergedIds += targetId
            if (queueDelete) sourcesToDelete += source
        }

        if (mergedIds.isNotEmpty()) {
            bridge.onLibraryChanged()
            changes += "Merged ${mergedIds.size} recipe pair(s)."
        }
        if (sourcesToDelete.isNotEmpty()) {
            bridge.queueDeletion(PendingAgentDeletion(recipes = sourcesToDelete))
            changes += "Confirm in the app to delete ${sourcesToDelete.size} merged source recipe(s)."
        }
        return JSONObject()
            .put("merged_target_ids", JSONArray(mergedIds))
            .put("queued_for_deletion_count", sourcesToDelete.size)
            .put("errors", JSONArray(errors))
    }

    private suspend fun bulkDeleteRecipes(args: JSONObject, changes: MutableList<String>): JSONObject {
        val ids = args.optJSONArray("recipe_ids").toLongs().toSet()
        if (ids.isEmpty()) return JSONObject().put("error", "Provide recipe_ids to request deletion.")
        val byId = bridge.database.all().associateBy { it.id }
        val targets = ids.mapNotNull { byId[it] }
        if (targets.isEmpty()) return JSONObject().put("error", "None of those recipe_ids were found.")
        bridge.queueDeletion(PendingAgentDeletion(recipes = targets))
        val msg = "Queued ${targets.size} recipe(s) for deletion confirmation in the app."
        changes += msg
        return JSONObject()
            .put("queued_count", targets.size)
            .put("queued_titles", JSONArray(targets.take(25).map { it.title }))
            .put("message", msg)
    }

    // =========================================================================
    // 2. BOOKS & NOTES IMPLEMENTATIONS
    // =========================================================================

    private fun listLibraryOverview(): JSONObject {
        val books = bridge.database.allBooks()
        val recipes = bridge.database.all()
        val notes = bridge.database.allNotes()
        val chapters = recipes.groupBy { it.category.ifBlank { "Uncategorized" } }.mapValues { it.value.size }
        val noteSections = notes.groupBy { it.section.ifBlank { "Tips & Tricks" } }.mapValues { it.value.size }
        val missingNutrition = recipes.count { it.ingredients.isNotEmpty() && (nutritionFields - it.nutritionValues().keys).isNotEmpty() }

        val bookSummaries = books.map { b ->
            val bRecipes = recipes.filter { it.bookId == b.id }
            val bNotes = notes.filter { it.bookId == b.id }
            val bChapters = bRecipes.groupBy { it.category.ifBlank { "Uncategorized" } }.mapValues { it.value.size }
            JSONObject()
                .put("id", b.id)
                .put("title", b.title)
                .put("subtitle", b.subtitle)
                .put("description", b.description)
                .put("recipe_count", bRecipes.size)
                .put("note_count", bNotes.size)
                .put("chapters", JSONObject(bChapters))
        }

        return JSONObject()
            .put("total_books", books.size)
            .put("total_recipes", recipes.size)
            .put("total_notes", notes.size)
            .put("unassigned_recipes", recipes.count { it.bookId == null })
            .put("unassigned_notes", notes.count { it.bookId == null })
            .put("recipes_missing_nutrition", missingNutrition)
            .put("recipe_books", JSONArray(bookSummaries))
            .put("all_chapters", JSONObject(chapters))
            .put("note_sections", JSONObject(noteSections))
    }

    private suspend fun bulkManageBooks(args: JSONObject, changes: MutableList<String>): JSONObject {
        val createdIds = mutableListOf<Long>()
        val updatedIds = mutableListOf<Long>()
        var assignedCount = 0
        val errors = mutableListOf<String>()

        args.optJSONArray("create").objects().forEach { item ->
            val title = item.optString("title").trim()
            if (title.isBlank()) {
                errors += "Book title is required."
            } else {
                val id = bridge.database.saveBook(
                    RecipeBook(
                        title = title,
                        subtitle = item.optString("subtitle", "").trim(),
                        description = item.optString("description", "").trim()
                    )
                )
                if (id > 0) createdIds += id else errors += "Failed to create book '$title'."
            }
        }

        args.optJSONArray("update").objects().forEach { item ->
            val id = item.optLong("book_id")
            val existing = bridge.database.getBook(id)
            if (existing == null) {
                errors += "Book ID $id not found."
            } else {
                val updated = existing.copy(
                    title = if (item.has("title")) item.optString("title", existing.title).trim().ifBlank { existing.title } else existing.title,
                    subtitle = if (item.has("subtitle")) item.optString("subtitle", existing.subtitle).trim() else existing.subtitle,
                    description = if (item.has("description")) item.optString("description", existing.description).trim() else existing.description
                )
                bridge.database.saveBook(updated)
                updatedIds += id
            }
        }

        args.optJSONArray("assign").objects().forEach { item ->
            val hasBook = item.has("book_id") && !item.isNull("book_id")
            val bookId = if (hasBook) item.optLong("book_id", 0L).takeIf { it > 0 } else null
            if (bookId != null && bridge.database.getBook(bookId) == null) {
                errors += "Target book ID $bookId not found."
            } else {
                val rIds = item.optJSONArray("recipe_ids").toLongs().toSet()
                val nIds = item.optJSONArray("note_ids").toLongs().toSet()
                rIds.forEach { rid ->
                    bridge.database.get(rid)?.let { r ->
                        bridge.database.save(r.copy(bookId = bookId))
                        assignedCount++
                    }
                }
                nIds.forEach { nid ->
                    bridge.database.getNote(nid)?.let { n ->
                        bridge.database.saveNote(n.copy(bookId = bookId))
                        assignedCount++
                    }
                }
            }
        }

        val deleteBookIds = args.optJSONArray("delete_book_ids").toLongs().toSet()
        val booksToDelete = deleteBookIds.mapNotNull(bridge.database::getBook)
        if (booksToDelete.isNotEmpty()) {
            bridge.queueDeletion(PendingAgentDeletion(books = booksToDelete))
            changes += "Confirm in the app to delete ${booksToDelete.size} recipe book container(s) (their recipes & notes will be kept unassigned)."
        }

        if (createdIds.isNotEmpty() || updatedIds.isNotEmpty() || assignedCount > 0) {
            bridge.onLibraryChanged()
            if (createdIds.isNotEmpty()) changes += "Created ${createdIds.size} recipe book(s)."
            if (updatedIds.isNotEmpty()) changes += "Updated ${updatedIds.size} recipe book(s)."
            if (assignedCount > 0) changes += "Updated book assignment for $assignedCount item(s)."
        }

        return JSONObject()
            .put("created_book_ids", JSONArray(createdIds))
            .put("updated_book_ids", JSONArray(updatedIds))
            .put("assigned_items_count", assignedCount)
            .put("queued_book_deletions", booksToDelete.size)
            .put("errors", JSONArray(errors))
    }

    private fun searchBookNotes(args: JSONObject): JSONObject {
        val query = args.optString("query").trim()
        val section = args.optString("section").trim().takeIf(String::isNotBlank)
        val tag = args.optString("tag").trim().takeIf(String::isNotBlank)
        val pinnedOnly = args.optBoolean("pinned_only", false)
        val hasBookFilter = args.has("book_id") && !args.isNull("book_id")
        val bookFilter = if (hasBookFilter) args.optLong("book_id", -1L) else -1L

        val found = filterBookNotes(bridge.database.allNotes(), query, section, tag).filter { n ->
            val matchP = !pinnedOnly || n.isPinned
            val matchB = when {
                !hasBookFilter || bookFilter < 0L -> true
                bookFilter == 0L -> n.bookId == null
                else -> n.bookId == bookFilter
            }
            matchP && matchB
        }
        val includeContent = args.optBoolean("include_content", true)
        val limit = args.optInt("limit", 25).coerceIn(1, 80)
        val offset = args.optInt("offset", 0).coerceAtLeast(0)
        val page = found.drop(offset).take(limit)
        return JSONObject()
            .put("total_matching", found.size)
            .put("offset", offset)
            .put("has_more", offset + page.size < found.size)
            .put("notes", JSONArray(page.map { n ->
                JSONObject()
                    .put("id", n.id)
                    .put("title", n.title)
                    .put("book_id", n.bookId ?: JSONObject.NULL)
                    .put("section", n.section)
                    .put("page_number", n.pageNumber ?: JSONObject.NULL)
                    .put("tags", JSONArray(n.tags))
                    .put("is_pinned", n.isPinned)
                    .apply {
                        if (includeContent) put("content", n.content)
                        else put("preview", n.content.take(180))
                    }
            }))
    }

    private suspend fun bulkAddBookNotes(args: JSONObject, changes: MutableList<String>): JSONObject {
        val items = args.optJSONArray("notes").objects()
        if (items.isEmpty()) return JSONObject().put("error", "Provide a non-empty notes array.")
        val savedIds = mutableListOf<Long>()
        val errors = mutableListOf<String>()

        items.forEachIndexed { idx, item ->
            val title = item.optString("title").trim()
            val content = item.optString("content").trim()
            if (title.isBlank() || content.isBlank()) {
                errors += "Note ${idx + 1}: title and content are required."
            } else {
                val pageNum = if (item.has("page_number") && !item.isNull("page_number")) item.optInt("page_number", -1).takeIf { it > 0 } else null
                val bId = if (item.has("book_id") && !item.isNull("book_id")) item.optLong("book_id", -1).takeIf { it > 0 } else null
                val id = bridge.database.saveNote(
                    BookNote(
                        title = title,
                        section = item.optString("section", "Tips & Tricks").trim().ifBlank { "Tips & Tricks" },
                        content = content,
                        pageNumber = pageNum,
                        tags = item.optJSONArray("tags").toStrings().map(String::trim).filter(String::isNotBlank).distinct(),
                        isPinned = item.optBoolean("is_pinned", false),
                        bookId = bId
                    )
                )
                if (id > 0) savedIds += id else errors += "Couldn't save note '$title'."
            }
        }
        if (savedIds.isNotEmpty()) {
            bridge.onLibraryChanged()
            changes += "Added ${savedIds.size} note page(s)."
        }
        return JSONObject()
            .put("added_count", savedIds.size)
            .put("added_note_ids", JSONArray(savedIds))
            .put("errors", JSONArray(errors))
    }

    private suspend fun bulkUpdateBookNotes(args: JSONObject, changes: MutableList<String>): JSONObject {
        val byId = bridge.database.allNotes().associateBy { it.id }.toMutableMap()
        val modifiedIds = linkedSetOf<Long>()
        val errors = mutableListOf<String>()

        val targetIds = args.optJSONArray("target_note_ids").toLongs().toSet()
        if (targetIds.isNotEmpty()) {
            val clearBook = args.optBoolean("clear_book", false)
            val setBookId = if (args.has("set_book_id") && !args.isNull("set_book_id")) args.optLong("set_book_id", -1).takeIf { it > 0 } else null
            val setSection = if (args.has("set_section") && !args.isNull("set_section")) args.optString("set_section").trim().ifBlank { null } else null
            val setPinned = if (args.has("set_pinned") && !args.isNull("set_pinned")) args.optBoolean("set_pinned") else null
            val addTags = args.optJSONArray("add_tags").toStrings().map(String::trim).filter(String::isNotBlank)
            val removeTags = args.optJSONArray("remove_tags").toStrings().map { it.trim().lowercase() }.toSet()

            targetIds.mapNotNull { byId[it] }.forEach { n ->
                var next = n
                if (clearBook) next = next.copy(bookId = null)
                else if (setBookId != null) next = next.copy(bookId = setBookId)
                if (setSection != null) next = next.copy(section = setSection)
                if (setPinned != null) next = next.copy(isPinned = setPinned)
                if (addTags.isNotEmpty() || removeTags.isNotEmpty()) {
                    next = next.copy(tags = (next.tags.filterNot { it.lowercase() in removeTags } + addTags).distinctBy { it.lowercase() })
                }
                if (next != n) {
                    byId[next.id] = next
                    modifiedIds += next.id
                }
            }
        }

        args.optJSONArray("updates").objects().forEach { patch ->
            val id = patch.optLong("note_id")
            val existing = byId[id]
            if (existing == null) {
                errors += "Note ID $id not found."
            } else {
                val pageNum = when {
                    !patch.has("page_number") -> existing.pageNumber
                    patch.isNull("page_number") -> null
                    else -> patch.optInt("page_number", -1).takeIf { it > 0 }
                }
                val bId = when {
                    patch.optBoolean("clear_book", false) -> null
                    !patch.has("book_id") -> existing.bookId
                    patch.isNull("book_id") -> null
                    else -> patch.optLong("book_id", -1).takeIf { it > 0 }
                }
                val updated = existing.copy(
                    title = if (patch.has("title")) patch.optString("title", existing.title).trim().ifBlank { existing.title } else existing.title,
                    section = if (patch.has("section")) patch.optString("section", existing.section).trim().ifBlank { "Tips & Tricks" } else existing.section,
                    content = if (patch.has("content")) patch.optString("content", existing.content).trim().ifBlank { existing.content } else existing.content,
                    pageNumber = pageNum,
                    tags = patch.optJSONArray("tags")?.toStrings()?.map(String::trim)?.filter(String::isNotBlank)?.distinct() ?: existing.tags,
                    isPinned = if (patch.has("is_pinned")) patch.optBoolean("is_pinned", existing.isPinned) else existing.isPinned,
                    bookId = bId
                )
                byId[id] = updated
                modifiedIds += id
            }
        }

        modifiedIds.forEach { id -> byId[id]?.let(bridge.database::saveNote) }
        if (modifiedIds.isNotEmpty()) {
            bridge.onLibraryChanged()
            changes += "Updated ${modifiedIds.size} note page(s)."
        }
        return JSONObject()
            .put("updated_count", modifiedIds.size)
            .put("updated_note_ids", JSONArray(modifiedIds.toList()))
            .put("errors", JSONArray(errors))
    }

    private suspend fun mergeOrDeleteBookNotes(args: JSONObject, changes: MutableList<String>): JSONObject {
        val merges = args.optJSONArray("merges").objects()
            .map { it.optLong("target_note_id") to it.optLong("source_note_id") }
            .filter { (t, s) -> t > 0 && s > 0 && t != s }
        val queueDeleteSources = args.optBoolean("queue_delete_sources", true)
        val mergedIds = mutableListOf<Long>()
        val notesToDelete = mutableListOf<BookNote>()
        val errors = mutableListOf<String>()

        for ((targetId, sourceId) in merges) {
            val target = bridge.database.getNote(targetId)
            val source = bridge.database.getNote(sourceId)
            if (target == null || source == null) {
                errors += "Could not find both note IDs $targetId and $sourceId."
            } else {
                bridge.database.saveNote(target.mergeWith(source))
                mergedIds += targetId
                if (queueDeleteSources) notesToDelete += source
            }
        }

        val explicitDeleteIds = args.optJSONArray("delete_note_ids").toLongs().toSet()
        if (explicitDeleteIds.isNotEmpty()) {
            val byId = bridge.database.allNotes().associateBy { it.id }
            notesToDelete += explicitDeleteIds.mapNotNull { byId[it] }
        }

        if (mergedIds.isNotEmpty()) {
            bridge.onLibraryChanged()
            changes += "Merged ${mergedIds.size} note pair(s)."
        }
        val distinctDeletes = notesToDelete.distinctBy { it.id }
        if (distinctDeletes.isNotEmpty()) {
            bridge.queueDeletion(PendingAgentDeletion(notes = distinctDeletes))
            changes += "Confirm in the app to delete ${distinctDeletes.size} note page(s)."
        }
        return JSONObject()
            .put("merged_target_ids", JSONArray(mergedIds))
            .put("queued_for_deletion_count", distinctDeletes.size)
            .put("errors", JSONArray(errors))
    }

    // =========================================================================
    // 3. MEAL PLAN IMPLEMENTATIONS
    // =========================================================================

    private fun buildPlanDaysSummary(meals: List<Meal>, household: List<FamilyMember>, includeMealPortions: Boolean): JSONObject {
        val year = LocalDate.now().year
        val byDay = meals.groupBy { it.date }.mapValues { (_, dayMeals) ->
            val portions = household.allocateWholeServings(year, dayMeals)
            JSONObject()
                .put("base_1_serving_calories", dayMeals.sumOf { it.calories })
                .put("base_1_serving_protein", dayMeals.sumOf { it.protein })
                .put("base_1_serving_fiber", dayMeals.sumOf { it.fiber })
                .apply {
                    if (portions.isNotEmpty()) {
                        put("family_daily_totals", JSONArray(portions.map { p ->
                            val totals = p.dayMacros(dayMeals)
                            JSONObject()
                                .put("name", p.member.name)
                                .put("calories", totals.calories)
                                .put("target_calories", p.targets?.calories ?: JSONObject.NULL)
                                .put("protein", totals.protein)
                                .put("fiber", totals.fiber)
                        }))
                    }
                }
                .put("meals", JSONArray(dayMeals.map { m ->
                    JSONObject()
                        .put("id", m.id)
                        .put("type", m.type)
                        .put("title", m.title)
                        .put("serving_size", m.servingSize)
                        .put("servings_cooked", m.servingCount)
                        .put("recipe_id", m.recipeId ?: JSONObject.NULL)
                        .put("calories", m.calories)
                        .put("protein", m.protein)
                        .put("carbs", m.carbs)
                        .put("fat", m.fat)
                        .put("fiber", m.fiber)
                        .put("locked", m.locked)
                        .apply {
                            if (includeMealPortions && portions.isNotEmpty()) {
                                put("servings_per_person", JSONObject(portions.associate { it.member.name to it.servingsFor(m) }))
                            }
                        }
                }))
        }
        return JSONObject(byDay)
    }

    private fun getMealPlan(args: JSONObject): JSONObject {
        val defaultStart = bridge.currentVisibleWeekStart()
        val start = args.optString("start_date").takeIf(String::isNotBlank)
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: defaultStart
        val end = args.optString("end_date").takeIf(String::isNotBlank)
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: start.plusDays(6)
        val startStr = start.toString()
        val endStr = end.toString()
        val meals = bridge.currentPlan()
            .filter { it.date >= startStr && it.date <= endStr }
            .sortedWith(compareBy({ it.date }, { validMealTypes.indexOf(it.type) }))
        val household = bridge.currentFamilyMembers()
        val baseTarget = household.baseOneServingDailyTargets(LocalDate.now().year)

        return JSONObject()
            .put("start_date", startStr)
            .put("end_date", endStr)
            .put("total_meals", meals.size)
            .put("base_1_serving_daily_target", baseTarget?.let { t ->
                JSONObject().put("calories", t.calories).put("protein", t.protein)
                    .put("carbs", t.carbs).put("fat", t.fat).put("fiber", t.fiber)
            } ?: JSONObject.NULL)
            .put("days", buildPlanDaysSummary(meals, household, includeMealPortions = true))
    }

    private suspend fun generateWeekPlan(args: JSONObject, changes: MutableList<String>): JSONObject {
        val rawDate = args.optString("week_start").takeIf(String::isNotBlank)
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val weekStart = (rawDate ?: bridge.currentVisibleWeekStart()).with(DayOfWeek.MONDAY)
        val targetDates = (0..6).map { weekStart.plusDays(it.toLong()).toString() }.toSet()
        val extraRequest = args.optString("extra_request").trim().takeIf(String::isNotBlank)
        val household = bridge.currentFamilyMembers()
        val year = LocalDate.now().year
        val servings = args.optInt("servings", 0).takeIf { it in 1..12 }
            ?: household.size.takeIf { it > 0 }
            ?: bridge.settings.servings

        val currentPlan = bridge.currentPlan()
        val generated = client.makePlan(
            weekStart = weekStart,
            sharedRequest = extraRequest,
            recentPlan = currentPlan,
            familyNutrition = household.planningTargets(year),
            servings = servings
        ).withWholeFamilyBatchServings(household, year)
        val merged = currentPlan.filterNot { it.date in targetDates } + generated
        bridge.updatePlan(merged, focusDate = weekStart.toString(), selectDates = targetDates)

        val dayGroups = generated.groupBy { it.date }
        val dayCount = dayGroups.size.coerceAtLeast(1)
        val memberSummaries = household.map { member ->
            var sumKcal = 0; var sumP = 0; var sumFib = 0
            dayGroups.values.forEach { dMeals ->
                val planForMember = household.allocateWholeServings(year, dMeals).first { it.member.id == member.id }
                val dm = planForMember.dayMacros(dMeals)
                sumKcal += dm.calories; sumP += dm.protein; sumFib += dm.fiber
            }
            val target = member.nutritionTargets(year)
            JSONObject()
                .put("name", member.name)
                .put("avg_daily_calories", sumKcal / dayCount)
                .put("target_calories", target?.calories ?: JSONObject.NULL)
                .put("avg_daily_protein", sumP / dayCount)
                .put("target_protein", target?.protein ?: JSONObject.NULL)
                .put("avg_daily_fiber", sumFib / dayCount)
        }

        val msg = "Generated 7-day meal plan for $weekStart."
        changes += msg
        return JSONObject()
            .put("week_start", weekStart.toString())
            .put("meals_generated", generated.size)
            .put("family_summary", JSONArray(memberSummaries))
            .put("days", buildPlanDaysSummary(generated, household, includeMealPortions = true))
    }

    private suspend fun bulkUpdateMealPlan(args: JSONObject, changes: MutableList<String>): JSONObject {
        val byId = bridge.currentPlan().associateBy { it.id }.toMutableMap()
        val recipesById = bridge.database.all().associateBy { it.id }
        val household = bridge.currentFamilyMembers()
        val defaultServings = household.size.takeIf { it > 0 } ?: bridge.settings.servings
        val familyNutSpec = household.planningTargets(LocalDate.now().year)
        var changedSlots = 0
        var savedRecipesCount = 0
        val errors = mutableListOf<String>()

        fun normalizeType(raw: String): String? =
            validMealTypes.firstOrNull { it.equals(raw.trim(), ignoreCase = true) }

        // 1. Clear slots / days
        args.optJSONArray("clear_slots").objects().forEach { item ->
            val date = item.optString("date").trim()
            val rawType = item.optString("type").trim()
            if (rawType.isBlank() || rawType.equals("ALL", true)) {
                val removed = byId.keys.filter { it.startsWith("$date-") }
                removed.forEach(byId::remove)
                changedSlots += removed.size
            } else {
                val type = normalizeType(rawType)
                if (type != null && byId.remove("$date-$type") != null) changedSlots++
            }
        }

        // 2. Copy days
        args.optJSONArray("copy_days").objects().forEach { item ->
            val fromDate = item.optString("from_date").trim()
            val toDate = item.optString("to_date").trim()
            if (runCatching { LocalDate.parse(fromDate); LocalDate.parse(toDate) }.isSuccess) {
                val sourceMeals = byId.values.filter { it.date == fromDate }
                sourceMeals.forEach { m ->
                    val newId = "$toDate-${m.type}"
                    byId[newId] = m.copy(id = newId, date = toDate, checkedIngredients = emptySet(), checkedSteps = emptySet())
                    changedSlots++
                }
            } else errors += "Invalid date in copy_days ($fromDate -> $toDate)."
        }

        // 3. Swap slots
        args.optJSONArray("swap_slots").objects().forEach { item ->
            val dateA = item.optString("date_a").trim()
            val typeA = normalizeType(item.optString("type_a"))
            val dateB = item.optString("date_b").trim()
            val typeB = normalizeType(item.optString("type_b"))
            if (typeA != null && typeB != null) {
                val idA = "$dateA-$typeA"
                val idB = "$dateB-$typeB"
                val mealA = byId[idA]
                val mealB = byId[idB]
                if (mealA != null && mealB != null) {
                    byId[idA] = mealB.copy(id = idA, date = dateA, type = typeA)
                    byId[idB] = mealA.copy(id = idB, date = dateB, type = typeB)
                    changedSlots += 2
                } else errors += "Both slots ($idA and $idB) must exist to swap."
            }
        }

        // 4. Set slots from saved recipes
        args.optJSONArray("set_from_recipes").objects().forEach { item ->
            val date = item.optString("date").trim()
            val type = normalizeType(item.optString("type"))
            val recipe = recipesById[item.optLong("recipe_id")]
            if (runCatching { LocalDate.parse(date) }.isFailure || type == null || recipe == null) {
                errors += "Invalid date, meal type, or recipe_id in set_from_recipes."
            } else if (recipe.hasExcludedFoods()) {
                errors += "Recipe '${recipe.title}' contains excluded foods (fish/mushrooms)."
            } else {
                val srv = item.optInt("servings", defaultServings).coerceIn(1, 12)
                val id = "$date-$type"
                val meal = recipe.asMeal(id, date, type, srv)
                val customPortion = item.optString("serving_size").trim()
                byId[id] = if (customPortion.isNotBlank()) meal.copy(servingSize = customPortion) else meal
                changedSlots++
            }
        }

        // 5. Set custom meals
        args.optJSONArray("set_custom_meals").objects().forEach { item ->
            val date = item.optString("date").trim()
            val type = normalizeType(item.optString("type"))
            val title = item.optString("title").trim()
            val servingSize = item.optString("serving_size").trim()
            val summary = item.optString("summary").trim()
            val ingredients = item.optJSONArray("ingredients").toStrings()
            val steps = item.optJSONArray("steps").toStrings()
            if (runCatching { LocalDate.parse(date) }.isFailure || type == null || title.isBlank() || ingredients.isEmpty() || steps.isEmpty()) {
                errors += "Custom meal requires valid date, type, title, ingredients, and steps."
            } else if (containsExcludedFoods(title, summary, *ingredients.toTypedArray(), *steps.toTypedArray())) {
                errors += "Custom meal '$title' includes excluded foods (fish/mushrooms)."
            } else {
                val id = "$date-$type"
                val srv = item.optInt("servings", defaultServings).coerceIn(1, 12)
                byId[id] = Meal(
                    id = id,
                    date = date,
                    type = type,
                    title = title,
                    summary = summary,
                    ingredients = ingredients,
                    steps = steps,
                    calories = item.optInt("calories", 0).coerceAtLeast(0),
                    protein = item.optInt("protein", 0).coerceAtLeast(0),
                    carbs = item.optInt("carbs", 0).coerceAtLeast(0),
                    fat = item.optInt("fat", 0).coerceAtLeast(0),
                    fiber = item.optInt("fiber", 0).coerceAtLeast(0),
                    servings = srv,
                    estimatedNutrition = nutritionFields,
                    servingSize = servingSize.ifBlank { if (srv > 1) "1/$srv of batch" else "1 serving" }
                )
                changedSlots++
            }
        }

        // 6. Quick-rotate specific slots from saved recipe library (falls back to AI if <2 matching recipes)
        val allLibraryRecipes = recipesById.values.toList()
        args.optJSONArray("rotate_slots").objects().forEach { item ->
            val date = item.optString("date").trim()
            val type = normalizeType(item.optString("type"))
            val parsedDate = runCatching { LocalDate.parse(date) }.getOrNull()
            if (type != null && parsedDate != null) {
                val id = "$date-$type"
                val current = byId[id]
                val wkDates = (0..6).map { parsedDate.with(DayOfWeek.MONDAY).plusDays(it.toLong()).toString() }.toSet()
                val picked = pickNextLibraryMeal(
                    slotDate = date,
                    slotType = type,
                    currentMeal = current,
                    recipes = allLibraryRecipes,
                    plan = byId.values.toList(),
                    weekDates = wkDates,
                    defaultServings = defaultServings
                )
                if (picked != null) {
                    byId[id] = picked.first.copy(locked = current?.locked ?: false)
                    changedSlots++
                } else {
                    val seed = current ?: Meal(id, date, type, "Previous meal", "", emptyList(), emptyList(), 0, 0, 0, 0, 0, servings = defaultServings)
                    val sameDay = byId.values.filter { it.date == date }
                    runCatching { client.replaceMeal(seed, familyNutrition = familyNutSpec, dayMeals = sameDay) }
                        .onSuccess { replaced ->
                            byId[id] = replaced.copy(locked = current?.locked ?: false)
                            changedSlots++
                        }
                        .onFailure { errors += "Failed to rotate $id: ${it.message}" }
                }
            }
        }

        // 7. Regenerate specific slots with AI
        args.optJSONArray("regenerate_slots").objects().take(7).forEach { item ->
            val date = item.optString("date").trim()
            val type = normalizeType(item.optString("type"))
            if (type != null && runCatching { LocalDate.parse(date) }.isSuccess) {
                val id = "$date-$type"
                val seed = byId[id] ?: Meal(id, date, type, "Previous meal", "", emptyList(), emptyList(), 0, 0, 0, 0, 0, servings = defaultServings)
                val sameDay = byId.values.filter { it.date == date }
                runCatching { client.replaceMeal(seed, familyNutrition = familyNutSpec, dayMeals = sameDay) }
                    .onSuccess { replaced ->
                        byId[id] = replaced.copy(locked = seed.locked)
                        changedSlots++
                    }
                    .onFailure { errors += "Failed to regenerate $id: ${it.message}" }
            }
        }

        // 8. Update servings, serving_size, notes, or locked (pin) state on existing slots
        args.optJSONArray("update_slots").objects().forEach { item ->
            val date = item.optString("date").trim()
            val type = normalizeType(item.optString("type"))
            val id = if (type != null) "$date-$type" else item.optString("meal_id")
            val existing = byId[id]
            if (existing == null) {
                errors += "Planned meal '$id' not found."
            } else {
                val nextSrv = if (item.has("servings")) item.optInt("servings", existing.servingCount).coerceIn(1, 12) else existing.servingCount
                val nextNotes = if (item.has("notes")) item.optString("notes", existing.notes) else existing.notes
                val nextSize = if (item.has("serving_size")) item.optString("serving_size", existing.servingSize).trim() else existing.servingSize
                val nextLocked = if (item.has("locked")) item.optBoolean("locked", existing.locked) else existing.locked
                byId[id] = existing.copy(
                    servingOverride = nextSrv.takeIf { it != existing.servings },
                    notes = nextNotes,
                    servingSize = nextSize,
                    locked = nextLocked
                )
                changedSlots++
            }
        }

        // 8. Save planned meals to Recipe Book
        val existingTitles = bridge.database.all().map { it.title.lowercase() }.toMutableSet()
        args.optJSONArray("save_meals_to_recipes").objects().forEach { item ->
            val mealId = item.optString("meal_id").trim()
            val meal = byId[mealId]
            if (meal == null) {
                errors += "Meal '$mealId' not found."
            } else {
                val saveTitle = item.optString("title", meal.title).trim().ifBlank { meal.title }
                if (saveTitle.lowercase() in existingTitles) {
                    errors += "Recipe '$saveTitle' is already saved."
                } else if (meal.ingredients.isEmpty() || meal.steps.isEmpty()) {
                    errors += "Meal '$saveTitle' needs ingredients and steps before saving."
                } else {
                    val bookId = if (item.has("book_id") && !item.isNull("book_id")) item.optLong("book_id", -1).takeIf { it > 0 } else null
                    val rid = bridge.database.save(
                        Recipe(
                            title = saveTitle,
                            category = item.optString("category", meal.type).trim(),
                            servings = meal.servings,
                            ingredients = meal.ingredients,
                            steps = meal.steps,
                            calories = meal.calories,
                            protein = meal.protein,
                            carbs = meal.carbs,
                            fat = meal.fat,
                            fiber = meal.fiber,
                            note = meal.notes,
                            estimatedNutrition = meal.estimatedNutrition,
                            reportedZeroNutrition = meal.reportedZeroNutrition,
                            bookId = bookId
                        )
                    )
                    if (rid > 0) {
                        existingTitles += saveTitle.lowercase()
                        byId[mealId] = meal.copy(recipeId = rid)
                        savedRecipesCount++
                    }
                }
            }
        }

        if (savedRecipesCount > 0) {
            bridge.onLibraryChanged()
            changes += "Saved $savedRecipesCount planned meal(s) to Recipes."
        }
        if (changedSlots > 0 || savedRecipesCount > 0) {
            val sortedMeals = byId.values.sortedWith(compareBy({ it.date }, { validMealTypes.indexOf(it.type) }))
            bridge.updatePlan(sortedMeals)
            if (changedSlots > 0) changes += "Updated $changedSlots meal plan slot(s)."
        }

        return JSONObject()
            .put("updated_slots", changedSlots)
            .put("saved_to_recipes", savedRecipesCount)
            .put("errors", JSONArray(errors))
    }

    // =========================================================================
    // 4. SHOPPING IMPLEMENTATIONS
    // =========================================================================

    private fun getShoppingList(): JSONObject {
        val snap = bridge.currentShopping()
        val selectedDates = bridge.currentSelectedDates()
        val items = snap.structuredItems()
        return JSONObject()
            .put("total_items", items.size)
            .put("unchecked_count", items.count { !it.checked })
            .put("checked_count", items.count { it.checked })
            .put("linked_dates", JSONArray(snap.dates.sorted()))
            .put("selected_dates", JSONArray(selectedDates.sorted()))
            .put("is_out_of_date", snap.isOutOfDate(bridge.currentPlan().filter { it.date in selectedDates }))
            .put("items", JSONArray(items.map { row ->
                JSONObject()
                    .put("id", row.id)
                    .put("category", row.category)
                    .put("text", row.text)
                    .put("checked", row.checked)
                    .put("manual", row.manual)
                    .put("linked_meals", JSONArray(row.links.toList()))
            }))
    }

    private suspend fun rebuildShoppingList(args: JSONObject, changes: MutableList<String>): JSONObject {
        val requestedDates = args.optJSONArray("dates").toStrings().toSet()
        val requestedTypes = args.optJSONArray("meal_types").toStrings()
            .mapNotNull { raw -> allMealTypes.firstOrNull { it.equals(raw.trim(), ignoreCase = true) } }
            .toSet()
        val activeTypes = requestedTypes.ifEmpty { bridge.settings.visibleMealTypes }
        val plan = bridge.currentPlan()
        val dates = when {
            requestedDates.isNotEmpty() -> requestedDates
            bridge.currentSelectedDates().isNotEmpty() -> bridge.currentSelectedDates()
            else -> {
                val wk = bridge.currentVisibleWeekStart()
                (0..6).map { wk.plusDays(it.toLong()).toString() }.toSet()
            }
        }
        val sourceMeals = plan.filter { it.date in dates && it.type in activeTypes }
        if (sourceMeals.isEmpty()) return JSONObject().put("error", "No planned meals matching ${activeTypes.joinToString()} found on ${dates.sorted().joinToString()}.")
        val scaledMeals = sourceMeals.map { meal ->
            meal.copy(
                ingredients = meal.ingredients.map { it.scaleIngredient(meal.servings, meal.servingCount) },
                servings = meal.servingCount,
                servingOverride = null
            )
        }
        val entries = client.shoppingList(scaledMeals)
        val actualDates = sourceMeals.map { it.date }.toSet()
        val next = bridge.currentShopping().rebuild(entries, actualDates, shoppingPlanKey(sourceMeals))
        bridge.updateShopping(next, selectedDates = actualDates)
        val total = next.structuredItems().size
        changes += "Rebuilt shopping list ($total items across ${actualDates.size} day(s))."
        return JSONObject()
            .put("rebuilt", true)
            .put("total_items", total)
            .put("meal_types", JSONArray(allMealTypes.filter { it in activeTypes }))
            .put("dates", JSONArray(actualDates.sorted()))
    }

    private suspend fun bulkUpdateShoppingList(args: JSONObject, changes: MutableList<String>): JSONObject {
        val current = bridge.currentShopping()
        val existingRows = current.structuredItems()

        val addItems = args.optJSONArray("add_items").objects().mapNotNull { obj ->
            val text = obj.optString("text").trim()
            if (text.isBlank()) null else obj.optString("category", "Other") to text
        }
        val editItems = args.optJSONArray("edit_items").objects().mapNotNull { obj ->
            val id = obj.optString("item_id").trim()
            if (id.isBlank()) null else Triple(
                id,
                if (obj.has("text")) obj.optString("text") else null,
                if (obj.has("category")) obj.optString("category") else null
            )
        }

        fun resolveMatchingIds(explicitIds: List<String>, textQueries: List<String>): Set<String> {
            val loweredQueries = textQueries.map { it.trim().lowercase() }.filter(String::isNotBlank)
            val matchedByText = if (loweredQueries.isEmpty()) emptySet() else {
                existingRows.filter { row -> loweredQueries.any { q -> row.text.lowercase().contains(q) } }
                    .map { it.id }.toSet()
            }
            return explicitIds.toSet() + matchedByText
        }

        val checkIds = resolveMatchingIds(
            args.optJSONArray("check_item_ids").toStrings(),
            args.optJSONArray("check_matching_texts").toStrings()
        )
        val uncheckIds = resolveMatchingIds(
            args.optJSONArray("uncheck_item_ids").toStrings(),
            args.optJSONArray("uncheck_matching_texts").toStrings()
        )
        val removeIds = resolveMatchingIds(
            args.optJSONArray("remove_item_ids").toStrings(),
            args.optJSONArray("remove_matching_texts").toStrings()
        )
        val clearChecked = args.optBoolean("clear_checked", false)
        val clearAll = args.optBoolean("clear_all", false)

        val updated = current.bulkModify(
            addItems = addItems,
            editItems = editItems,
            checkIds = checkIds,
            uncheckIds = uncheckIds,
            removeIds = removeIds,
            clearChecked = clearChecked,
            clearAll = clearAll
        )
        bridge.updateShopping(updated)
        val newItems = updated.structuredItems()
        val msg = "Updated shopping list (${newItems.size} total items, ${newItems.count { !it.checked }} unchecked)."
        changes += msg
        return JSONObject()
            .put("total_items", newItems.size)
            .put("unchecked_count", newItems.count { !it.checked })
            .put("message", msg)
    }

    // =========================================================================
    // 5. NUTRITION & FAMILY IMPLEMENTATIONS
    // =========================================================================

    private fun getNutritionOverview(args: JSONObject): JSONObject {
        val defaultDate = bridge.currentNutritionDate()
        val start = args.optString("start_date").takeIf(String::isNotBlank)
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: defaultDate
        val end = args.optString("end_date").takeIf(String::isNotBlank)
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: start
        val clampedEnd = if (end.isBefore(start)) start else if (start.plusDays(30).isBefore(end)) start.plusDays(30) else end

        val plan = bridge.currentPlan()
        val daysArray = JSONArray()
        var cursor = start
        while (!cursor.isAfter(clampedEnd)) {
            daysArray.put(bridge.foodLog.day(cursor, plan))
            cursor = cursor.plusDays(1)
        }

        val year = LocalDate.now().year
        val family = bridge.currentFamilyMembers().map { m ->
            val targets = m.nutritionTargets(year)
            JSONObject()
                .put("id", m.id)
                .put("name", m.name)
                .put("birth_year", m.birthYear)
                .put("height_cm", m.heightCm)
                .put("weight_kg", m.weightKg)
                .put("bmi", ((m.bmi() * 10).toInt() / 10.0))
                .put("sex", m.sex.name)
                .put("activity", m.activity.name)
                .put("goal", m.goal.name)
                .put("use_targets", m.useTargets)
                .put("targets", targets?.let { t ->
                    JSONObject()
                        .put("calories", t.calories)
                        .put("maintenance_calories", t.maintenanceCalories)
                        .put("protein", t.protein)
                        .put("carbs", t.carbs)
                        .put("fat", t.fat)
                        .put("fiber", t.fiber)
                } ?: JSONObject.NULL)
        }

        return JSONObject()
            .put("start_date", start.toString())
            .put("end_date", clampedEnd.toString())
            .put("days", daysArray)
            .put("family_members", JSONArray(family))
    }

    private fun bulkManageFoodLog(args: JSONObject, changes: MutableList<String>): JSONObject {
        val ops = args.optJSONArray("operations").objects()
        if (ops.isEmpty()) return JSONObject().put("error", "Provide a non-empty operations array.")
        val today = bridge.currentNutritionDate()
        val activeCooking = bridge.currentCookingContext()?.meal?.takeIf { it.date.isBlank() }
        val basePlan = bridge.currentPlan()
        val mealsForLog = if (activeCooking == null) basePlan else basePlan + activeCooking.copy(date = LocalDate.now().toString())

        val results = mutableListOf<String>()
        val errors = mutableListOf<String>()
        ops.forEachIndexed { idx, op ->
            try {
                results += bridge.foodLog.record(op, mealsForLog, today)
            } catch (e: Exception) {
                errors += "Operation ${idx + 1}: ${e.message ?: "Invalid food entry"}"
            }
        }
        if (results.isNotEmpty()) {
            changes += results.joinToString(" ")
        }
        return JSONObject()
            .put("completed_count", results.size)
            .put("results", JSONArray(results))
            .put("errors", JSONArray(errors))
    }

    private suspend fun bulkManageFamilyMembers(args: JSONObject, changes: MutableList<String>): JSONObject {
        val year = LocalDate.now().year
        val byId = bridge.currentFamilyMembers().associateBy { it.id }.toMutableMap()
        val errors = mutableListOf<String>()
        var updatedCount = 0

        val removeIds = args.optJSONArray("remove_ids").toStrings().toSet()
        removeIds.forEach { id ->
            if (byId.remove(id) != null) updatedCount++
        }

        args.optJSONArray("upsert").objects().forEach { item ->
            val rawId = item.optString("id").trim()
            val existing = rawId.takeIf(String::isNotBlank)?.let { byId[it] }
                ?: item.optString("name").trim().takeIf(String::isNotBlank)?.let { nm ->
                    byId.values.firstOrNull { it.name.equals(nm, ignoreCase = true) }
                }
            val id = existing?.id ?: UUID.randomUUID().toString()
            val name = item.optString("name", existing?.name.orEmpty()).trim().take(60)
            val birthYear = item.optInt("birth_year", existing?.birthYear ?: -1)
            val heightCm = item.optDouble("height_cm", existing?.heightCm ?: Double.NaN)
            val weightKg = item.optDouble("weight_kg", existing?.weightKg ?: Double.NaN)
            val sex = runCatching { NutritionSex.entries.first { it.name.equals(item.optString("sex", existing?.sex?.name.orEmpty()), true) } }.getOrNull()
            val activity = runCatching { ActivityLevel.entries.first { it.name.equals(item.optString("activity", existing?.activity?.name ?: "Inactive"), true) } }
                .getOrDefault(existing?.activity ?: ActivityLevel.Inactive)
            val requestedGoal = runCatching { WeightGoal.entries.first { it.name.equals(item.optString("goal", existing?.goal?.name ?: "Maintain"), true) } }
                .getOrDefault(existing?.goal ?: WeightGoal.Maintain)
            val useTargets = if (item.has("use_targets")) item.optBoolean("use_targets", true) else existing?.useTargets ?: true

            if (name.isBlank() || birthYear !in (year - 120)..year || heightCm !in 30.0..260.0 || weightKg !in 2.0..450.0 || sex == null) {
                errors += "Member '${name.ifBlank { id }}': valid name, birth_year, height_cm, weight_kg, and sex (Female|Male) are required."
            } else if (existing == null && byId.size >= 12) {
                errors += "Maximum of 12 family members reached."
            } else {
                val draft = FamilyMember(id, name, birthYear, heightCm, weightKg, sex, activity, requestedGoal, useTargets)
                val safeGoal = if (draft.isAdult(year) && (requestedGoal != WeightGoal.Lose || draft.canSetLossGoal(year))) requestedGoal else WeightGoal.Maintain
                byId[id] = draft.copy(goal = safeGoal)
                updatedCount++
            }
        }

        val finalList = byId.values.toList()
        if (updatedCount > 0) {
            bridge.updateFamilyMembers(finalList)
            changes += "Updated family members & calorie goals."
        }
        return JSONObject()
            .put("updated_count", updatedCount)
            .put("family_members", JSONArray(finalList.map { m ->
                val t = m.nutritionTargets(year)
                JSONObject()
                    .put("id", m.id)
                    .put("name", m.name)
                    .put("goal", m.goal.name)
                    .put("activity", m.activity.name)
                    .put("target_summary", t?.label() ?: "General meal planning")
            }))
            .put("errors", JSONArray(errors))
    }

    // =========================================================================
    // 6. SETTINGS & COOKING IMPLEMENTATIONS
    // =========================================================================

    private fun getAppSettings(): JSONObject {
        val cooking = bridge.currentCookingContext()
        return JSONObject()
            .put("style_prompt", bridge.settings.stylePrompt)
            .put("default_servings", bridge.settings.servings)
            .put("use_shared_text_for_planning", bridge.settings.useSharedTextForPlanning)
            .put("use_recent_chat_context", bridge.settings.useRecentChatContext)
            .put("visible_meal_types", JSONArray(allMealTypes.filter { it in bridge.settings.visibleMealTypes }))
            .put("plan_week_overview", bridge.settings.planWeekOverview)
            .put("show_plan_card_macros", bridge.settings.showPlanMacrosOnCards)
            .put("show_plan_daily_targets", bridge.settings.showPlanDailyTargets)
            .put("gemini_model", bridge.settings.geminiModel.label)
            .put("active_cooking", cooking?.let { c ->
                JSONObject()
                    .put("meal_id", c.meal.id)
                    .put("title", c.meal.title)
                    .put("servings", c.meal.servingCount)
                    .put("step_index", c.stepIndex ?: JSONObject.NULL)
                    .put("checked_steps", JSONArray(c.meal.checkedSteps.sorted()))
                    .put("notes", c.meal.notes)
            } ?: JSONObject.NULL)
    }

    private suspend fun updateAppSettings(args: JSONObject, changes: MutableList<String>): JSONObject {
        var nextPrompt: String? = null
        if (args.has("style_prompt") && !args.isNull("style_prompt")) {
            val candidate = args.optString("style_prompt").trim()
            if (candidate.isNotBlank()) nextPrompt = candidate
        } else if (args.optString("refine_request").isNotBlank()) {
            nextPrompt = client.refinePrompt(bridge.settings.stylePrompt, args.optString("refine_request").trim())
        }
        val nextServings = if (args.has("servings") && !args.isNull("servings")) args.optInt("servings").coerceIn(1, 12) else null
        val nextShared = if (args.has("use_shared_text_for_planning")) args.optBoolean("use_shared_text_for_planning") else null
        val nextContext = if (args.has("use_recent_chat_context")) args.optBoolean("use_recent_chat_context") else null
        val nextVisibleTypes = if (args.has("visible_meal_types") && !args.isNull("visible_meal_types")) {
            args.optJSONArray("visible_meal_types").toStrings()
                .mapNotNull { raw -> allMealTypes.firstOrNull { it.equals(raw.trim(), ignoreCase = true) } }
                .toSet()
                .ifEmpty { allMealTypes.toSet() }
        } else null
        val nextWeekOverview = if (args.has("plan_week_overview")) args.optBoolean("plan_week_overview") else null
        val nextCardMacros = if (args.has("show_plan_card_macros")) args.optBoolean("show_plan_card_macros") else null
        val nextDailyTargets = if (args.has("show_plan_daily_targets")) args.optBoolean("show_plan_daily_targets") else null

        bridge.updatePreferences(
            stylePrompt = nextPrompt,
            servings = nextServings,
            useSharedText = nextShared,
            useRecentContext = nextContext,
            visibleMealTypes = nextVisibleTypes,
            planWeekOverview = nextWeekOverview,
            showPlanCardMacros = nextCardMacros,
            showPlanDailyTargets = nextDailyTargets
        )
        changes += "Updated app settings."
        return getAppSettings()
    }

    private suspend fun manageActiveCooking(args: JSONObject, changes: MutableList<String>): JSONObject {
        // 1. Open a recipe or planned meal for cooking if requested
        if (args.has("open_recipe_id") && !args.isNull("open_recipe_id")) {
            val rid = args.optLong("open_recipe_id")
            val recipe = bridge.database.get(rid) ?: return JSONObject().put("error", "Recipe ID $rid not found.")
            val srv = args.optInt("servings", recipe.servings).coerceIn(1, 12)
            val msg = bridge.openCookingMeal(recipe.asMeal("recipe-${recipe.id}", servingCount = srv), args.optBoolean("step_by_step", false))
            changes += msg
            return JSONObject().put("message", msg)
        }
        if (args.optString("open_meal_id").isNotBlank()) {
            val mid = args.optString("open_meal_id").trim()
            val meal = bridge.currentPlan().firstOrNull { it.id == mid }
                ?: return JSONObject().put("error", "Planned meal '$mid' not found.")
            val msg = bridge.openCookingMeal(meal, args.optBoolean("step_by_step", false))
            changes += msg
            return JSONObject().put("message", msg)
        }

        // 2. Revise active cooking recipe
        val reviseObj = args.optJSONObject("revise")
        if (reviseObj != null) {
            val cooking = bridge.currentCookingContext()
                ?: return JSONObject().put("error", "No recipe is currently open in Cook/Guide.")
            val revised = cooking.revisedMealFromTool(reviseObj)
            val summary = bridge.applyCookingRevision(revised)
            changes += summary
            return JSONObject().put("message", summary)
        }

        // 3. Update active cooking servings / notes / checked steps
        val msg = bridge.updateActiveCookingMeal { current ->
            var next = current
            if (args.has("servings") && !args.isNull("servings")) {
                next = next.copy(servingOverride = args.optInt("servings", current.servingCount).coerceIn(1, 12))
            }
            if (args.has("set_notes") && !args.isNull("set_notes")) {
                next = next.copy(notes = args.optString("set_notes").trim())
            }
            if (args.optString("append_note").isNotBlank()) {
                val appended = listOf(next.notes, args.optString("append_note").trim())
                    .filter(String::isNotBlank).distinct().joinToString("\n\n")
                next = next.copy(notes = appended)
            }
            val checkSteps = args.optJSONArray("check_step_numbers").toInts().map { it - 1 }.filter { it in next.steps.indices }.toSet()
            val uncheckSteps = args.optJSONArray("uncheck_step_numbers").toInts().map { it - 1 }.filter { it in next.steps.indices }.toSet()
            if (checkSteps.isNotEmpty() || uncheckSteps.isNotEmpty()) {
                next = next.copy(checkedSteps = (next.checkedSteps + checkSteps) - uncheckSteps)
            }
            next
        }
        changes += msg
        return JSONObject().put("message", msg)
    }

    // =========================================================================
    // 7. WEB RECIPES IMPLEMENTATIONS
    // =========================================================================

    private suspend fun inspectOrImportUrls(args: JSONObject, changes: MutableList<String>): JSONObject {
        val urls = args.optJSONArray("urls").toStrings().map(String::trim).filter { it.startsWith("http://") || it.startsWith("https://") }
        if (urls.isEmpty()) return JSONObject().put("error", "Provide one or more http(s) URLs.")
        val shouldImport = args.optBoolean("import_to_library", false)
        val question = args.optString("question").trim()
        return if (shouldImport) {
            val beforeIds = bridge.database.all().map { it.id }.toSet()
            val summary = client.importRecipeLinks(urls, question)
            val bookId = if (args.has("book_id") && !args.isNull("book_id")) args.optLong("book_id", -1).takeIf { it > 0 } else null
            val category = args.optString("category").trim()
            if (bookId != null || category.isNotBlank()) {
                bridge.database.all().filter { it.id !in beforeIds }.forEach { newlyImported ->
                    bridge.database.save(
                        newlyImported.copy(
                            bookId = bookId ?: newlyImported.bookId,
                            category = category.ifBlank { newlyImported.category }
                        )
                    )
                }
            }
            bridge.onLibraryChanged()
            changes += summary
            JSONObject().put("imported", true).put("summary", summary)
        } else {
            val summary = client.inspectRecipeLinks(urls, question)
            JSONObject().put("imported", false).put("summary", summary)
        }
    }

    // =========================================================================
    // TOOL DECLARATIONS (COMPACT & MODULAR)
    // =========================================================================

    private fun loadToolsetDeclaration(): JSONObject {
        val domainEnum = JSONArray(AgentToolDomain.entries.map { it.id })
        val domainDocs = AgentToolDomain.entries.joinToString(" | ") { "${it.id}: ${it.summary}" }
        return JSONObject()
            .put("name", "load_toolset")
            .put("description", "Dynamically load tool declarations for one or more app domains before reading or modifying app data. Available domains -> $domainDocs")
            .put("parameters", JSONObject()
                .put("type", "OBJECT")
                .put("properties", JSONObject()
                    .put("domains", JSONObject()
                        .put("type", "ARRAY")
                        .put("description", "Domains to activate for this request.")
                        .put("items", JSONObject().put("type", "STRING").put("enum", domainEnum))))
                .put("required", JSONArray().put("domains")))
    }

    private fun domainDeclarations(domain: AgentToolDomain): List<JSONObject> = when (domain) {
        AgentToolDomain.RECIPES -> listOf(
            decl(
                "search_recipes",
                "Search and filter saved recipes. Returns compact index rows by default (set include_details=true only for <=15 items, or use get_recipes).",
                """{
                    "type":"OBJECT",
                    "properties":{
                        "query":{"type":"STRING","description":"Keyword matching title, ingredient, chapter, cuisine, tag, tips, or note."},
                        "book_id":{"type":"INTEGER","description":"Filter by RecipeBook ID, or 0 for unassigned recipes."},
                        "category":{"type":"STRING","description":"Exact chapter/category name, or 'Uncategorized'."},
                        "cuisine":{"type":"STRING"},
                        "tag":{"type":"STRING"},
                        "favorites_only":{"type":"BOOLEAN"},
                        "min_rating":{"type":"INTEGER","description":"1 to 5"},
                        "missing_nutrition_only":{"type":"BOOLEAN"},
                        "min_page":{"type":"INTEGER"},
                        "max_page":{"type":"INTEGER"},
                        "sort_by":{"type":"STRING","enum":["title","page","rating","recent","calories","protein","time"]},
                        "limit":{"type":"INTEGER","description":"Default 35, max 100 (or max 15 when include_details=true)."},
                        "offset":{"type":"INTEGER"},
                        "include_details":{"type":"BOOLEAN","description":"False by default to save context."}
                    }
                }"""
            ),
            decl(
                "get_recipes",
                "Fetch full ingredients, steps, tips, notes, and nutrition for up to 15 recipe IDs.",
                """{
                    "type":"OBJECT",
                    "properties":{"recipe_ids":{"type":"ARRAY","items":{"type":"INTEGER"}}},
                    "required":["recipe_ids"]
                }"""
            ),
            decl(
                "bulk_add_recipes",
                "Add one or multiple recipes at once. Automatically estimates missing per-serving nutrition.",
                """{
                    "type":"OBJECT",
                    "properties":{
                        "recipes":{
                            "type":"ARRAY",
                            "items":{
                                "type":"OBJECT",
                                "properties":{
                                    "title":{"type":"STRING"},
                                    "ingredients":{"type":"ARRAY","items":{"type":"STRING"}},
                                    "steps":{"type":"ARRAY","items":{"type":"STRING"}},
                                    "category":{"type":"STRING"},
                                    "cuisine":{"type":"STRING"},
                                    "servings":{"type":"INTEGER"},
                                    "prep_time_minutes":{"type":"INTEGER"},
                                    "cook_time_minutes":{"type":"INTEGER"},
                                    "page_number":{"type":"INTEGER"},
                                    "book_id":{"type":"INTEGER"},
                                    "is_favorite":{"type":"BOOLEAN"},
                                    "rating":{"type":"INTEGER"},
                                    "tags":{"type":"ARRAY","items":{"type":"STRING"}},
                                    "tips":{"type":"STRING"},
                                    "note":{"type":"STRING"},
                                    "reported_nutrition":{"type":"OBJECT","properties":{"calories":{"type":"NUMBER"},"protein":{"type":"NUMBER"},"carbs":{"type":"NUMBER"},"fat":{"type":"NUMBER"},"fiber":{"type":"NUMBER"}}}
                                },
                                "required":["title","ingredients","steps"]
                            }
                        }
                    },
                    "required":["recipes"]
                }"""
            ),
            decl(
                "bulk_update_recipes",
                "Update one or many recipes. Use target_recipe_ids (or filter_*) + set_*/add_tags/estimate_missing_nutrition for fast batch edits across dozens/hundreds of recipes, or updates[] for individual recipe field edits.",
                """{
                    "type":"OBJECT",
                    "properties":{
                        "target_recipe_ids":{"type":"ARRAY","items":{"type":"INTEGER"}},
                        "filter_query":{"type":"STRING"},
                        "filter_book_id":{"type":"INTEGER","description":"Book ID, or 0 for unassigned."},
                        "filter_category":{"type":"STRING"},
                        "filter_cuisine":{"type":"STRING"},
                        "filter_tag":{"type":"STRING"},
                        "filter_favorites_only":{"type":"BOOLEAN"},
                        "filter_missing_nutrition_only":{"type":"BOOLEAN"},
                        "set_book_id":{"type":"INTEGER"},
                        "clear_book":{"type":"BOOLEAN"},
                        "set_category":{"type":"STRING"},
                        "set_cuisine":{"type":"STRING"},
                        "set_favorite":{"type":"BOOLEAN"},
                        "set_rating":{"type":"INTEGER"},
                        "add_tags":{"type":"ARRAY","items":{"type":"STRING"}},
                        "remove_tags":{"type":"ARRAY","items":{"type":"STRING"}},
                        "estimate_missing_nutrition":{"type":"BOOLEAN","description":"Batch-estimate missing macros (up to 40 recipes per call)."},
                        "fix_clarity":{"type":"BOOLEAN","description":"AI-polish steps & missing nutrition on up to 5 target recipes."},
                        "updates":{
                            "type":"ARRAY",
                            "items":{
                                "type":"OBJECT",
                                "properties":{
                                    "recipe_id":{"type":"INTEGER"},
                                    "title":{"type":"STRING"},
                                    "category":{"type":"STRING"},
                                    "cuisine":{"type":"STRING"},
                                    "servings":{"type":"INTEGER"},
                                    "prep_time_minutes":{"type":"INTEGER"},
                                    "cook_time_minutes":{"type":"INTEGER"},
                                    "page_number":{"type":"INTEGER"},
                                    "book_id":{"type":"INTEGER"},
                                    "clear_book":{"type":"BOOLEAN"},
                                    "is_favorite":{"type":"BOOLEAN"},
                                    "rating":{"type":"INTEGER"},
                                    "tags":{"type":"ARRAY","items":{"type":"STRING"}},
                                    "ingredients":{"type":"ARRAY","items":{"type":"STRING"}},
                                    "steps":{"type":"ARRAY","items":{"type":"STRING"}},
                                    "tips":{"type":"STRING"},
                                    "note":{"type":"STRING"},
                                    "reported_nutrition":{"type":"OBJECT","properties":{"calories":{"type":"NUMBER"},"protein":{"type":"NUMBER"},"carbs":{"type":"NUMBER"},"fat":{"type":"NUMBER"},"fiber":{"type":"NUMBER"}}},
                                    "estimate_nutrition":{"type":"ARRAY","items":{"type":"STRING"}}
                                },
                                "required":["recipe_id"]
                            }
                        }
                    }
                }"""
            ),
            decl(
                "merge_recipes",
                "Merge one or multiple split/continuation recipes (source_recipe_id) into primary recipes (target_recipe_id).",
                """{
                    "type":"OBJECT",
                    "properties":{
                        "target_recipe_id":{"type":"INTEGER"},
                        "source_recipe_id":{"type":"INTEGER"},
                        "merges":{"type":"ARRAY","items":{"type":"OBJECT","properties":{"target_recipe_id":{"type":"INTEGER"},"source_recipe_id":{"type":"INTEGER"}},"required":["target_recipe_id","source_recipe_id"]}},
                        "queue_delete_sources":{"type":"BOOLEAN","description":"Default true: prompts user to confirm deleting merged duplicate sources."}
                    }
                }"""
            ),
            decl(
                "bulk_delete_recipes",
                "Queue one or multiple recipes for user-confirmed deletion. Only call on explicit delete requests.",
                """{
                    "type":"OBJECT",
                    "properties":{"recipe_ids":{"type":"ARRAY","items":{"type":"INTEGER"}}},
                    "required":["recipe_ids"]
                }"""
            )
        )

        AgentToolDomain.BOOKS_AND_NOTES -> listOf(
            decl(
                "list_library_overview",
                "Get counts of books, recipes, notes, unassigned items, chapters per book, note sections, and missing nutrition.",
                """{"type":"OBJECT","properties":{}}"""
            ),
            decl(
                "bulk_manage_books",
                "Create, update, or request deleting RecipeBook containers, and bulk-assign recipe_ids/note_ids to books (pass book_id=0 to unassign).",
                """{
                    "type":"OBJECT",
                    "properties":{
                        "create":{"type":"ARRAY","items":{"type":"OBJECT","properties":{"title":{"type":"STRING"},"subtitle":{"type":"STRING"},"description":{"type":"STRING"}},"required":["title"]}},
                        "update":{"type":"ARRAY","items":{"type":"OBJECT","properties":{"book_id":{"type":"INTEGER"},"title":{"type":"STRING"},"subtitle":{"type":"STRING"},"description":{"type":"STRING"}},"required":["book_id"]}},
                        "assign":{"type":"ARRAY","items":{"type":"OBJECT","properties":{"book_id":{"type":"INTEGER","description":"Target book ID, or 0 to unassign."},"recipe_ids":{"type":"ARRAY","items":{"type":"INTEGER"}},"note_ids":{"type":"ARRAY","items":{"type":"INTEGER"}}}}},
                        "delete_book_ids":{"type":"ARRAY","items":{"type":"INTEGER"}}
                    }
                }"""
            ),
            decl(
                "search_book_notes",
                "Search and read text-only note & tips pages.",
                """{
                    "type":"OBJECT",
                    "properties":{
                        "query":{"type":"STRING"},
                        "book_id":{"type":"INTEGER","description":"Book ID, or 0 for unassigned."},
                        "section":{"type":"STRING"},
                        "tag":{"type":"STRING"},
                        "pinned_only":{"type":"BOOLEAN"},
                        "limit":{"type":"INTEGER"},
                        "offset":{"type":"INTEGER"},
                        "include_content":{"type":"BOOLEAN"}
                    }
                }"""
            ),
            decl(
                "bulk_add_book_notes",
                "Create one or multiple text-only note or tips & tricks pages.",
                """{
                    "type":"OBJECT",
                    "properties":{
                        "notes":{
                            "type":"ARRAY",
                            "items":{
                                "type":"OBJECT",
                                "properties":{
                                    "title":{"type":"STRING"},
                                    "section":{"type":"STRING"},
                                    "content":{"type":"STRING"},
                                    "page_number":{"type":"INTEGER"},
                                    "book_id":{"type":"INTEGER"},
                                    "tags":{"type":"ARRAY","items":{"type":"STRING"}},
                                    "is_pinned":{"type":"BOOLEAN"}
                                },
                                "required":["title","content"]
                            }
                        }
                    },
                    "required":["notes"]
                }"""
            ),
            decl(
                "bulk_update_book_notes",
                "Batch-update note pages via target_note_ids + set_* fields, or individual edits via updates[].",
                """{
                    "type":"OBJECT",
                    "properties":{
                        "target_note_ids":{"type":"ARRAY","items":{"type":"INTEGER"}},
                        "set_book_id":{"type":"INTEGER"},
                        "clear_book":{"type":"BOOLEAN"},
                        "set_section":{"type":"STRING"},
                        "set_pinned":{"type":"BOOLEAN"},
                        "add_tags":{"type":"ARRAY","items":{"type":"STRING"}},
                        "remove_tags":{"type":"ARRAY","items":{"type":"STRING"}},
                        "updates":{
                            "type":"ARRAY",
                            "items":{
                                "type":"OBJECT",
                                "properties":{
                                    "note_id":{"type":"INTEGER"},
                                    "title":{"type":"STRING"},
                                    "section":{"type":"STRING"},
                                    "content":{"type":"STRING"},
                                    "page_number":{"type":"INTEGER"},
                                    "book_id":{"type":"INTEGER"},
                                    "clear_book":{"type":"BOOLEAN"},
                                    "tags":{"type":"ARRAY","items":{"type":"STRING"}},
                                    "is_pinned":{"type":"BOOLEAN"}
                                },
                                "required":["note_id"]
                            }
                        }
                    }
                }"""
            ),
            decl(
                "merge_or_delete_book_notes",
                "Merge split note pages and/or queue note_ids for user-confirmed deletion.",
                """{
                    "type":"OBJECT",
                    "properties":{
                        "merges":{"type":"ARRAY","items":{"type":"OBJECT","properties":{"target_note_id":{"type":"INTEGER"},"source_note_id":{"type":"INTEGER"}},"required":["target_note_id","source_note_id"]}},
                        "queue_delete_sources":{"type":"BOOLEAN"},
                        "delete_note_ids":{"type":"ARRAY","items":{"type":"INTEGER"}}
                    }
                }"""
            )
        )

        AgentToolDomain.MEAL_PLAN -> listOf(
            decl(
                "get_meal_plan",
                "Read planned meals, 1x standard serving sizes, daily macro totals, and per-family-member portion multipliers, batch shares, and nutrient coverage for a date range.",
                """{
                    "type":"OBJECT",
                    "properties":{
                        "start_date":{"type":"STRING","description":"YYYY-MM-DD, defaults to visible week Monday."},
                        "end_date":{"type":"STRING","description":"YYYY-MM-DD, defaults to start_date + 6 days."}
                    }
                }"""
            ),
            decl(
                "generate_week_plan",
                "Generate a nutrient-focused 7-day (28-meal) plan tailored to all family members' calorie, protein, fiber, carb, fat, and micronutrient needs, complete with measurable per-person portions.",
                """{
                    "type":"OBJECT",
                    "properties":{
                        "week_start":{"type":"STRING","description":"YYYY-MM-DD inside target week."},
                        "extra_request":{"type":"STRING","description":"Optional specific themes, nutrient focuses, or ingredients for this week."},
                        "servings":{"type":"INTEGER"}
                    }
                }"""
            ),
            decl(
                "bulk_update_meal_plan",
                "Bulk add, replace, quick-rotate from library (rotate_slots), AI-regenerate, pin/unpin (locked), swap, copy, update servings/serving_size/notes, clear slots/days, or save planned meals to Recipes. Valid types: Breakfast, Lunch, Dinner, Snack.",
                """{
                    "type":"OBJECT",
                    "properties":{
                        "set_from_recipes":{"type":"ARRAY","items":{"type":"OBJECT","properties":{"date":{"type":"STRING"},"type":{"type":"STRING"},"recipe_id":{"type":"INTEGER"},"servings":{"type":"INTEGER"},"serving_size":{"type":"STRING"}},"required":["date","type","recipe_id"]}},
                        "set_custom_meals":{"type":"ARRAY","items":{"type":"OBJECT","properties":{"date":{"type":"STRING"},"type":{"type":"STRING"},"title":{"type":"STRING"},"serving_size":{"type":"STRING"},"summary":{"type":"STRING"},"ingredients":{"type":"ARRAY","items":{"type":"STRING"}},"steps":{"type":"ARRAY","items":{"type":"STRING"}},"servings":{"type":"INTEGER"},"calories":{"type":"INTEGER"},"protein":{"type":"INTEGER"},"carbs":{"type":"INTEGER"},"fat":{"type":"INTEGER"},"fiber":{"type":"INTEGER"}},"required":["date","type","title","ingredients","steps"]}},
                        "rotate_slots":{"type":"ARRAY","items":{"type":"OBJECT","properties":{"date":{"type":"STRING"},"type":{"type":"STRING"}},"required":["date","type"]}},
                        "regenerate_slots":{"type":"ARRAY","items":{"type":"OBJECT","properties":{"date":{"type":"STRING"},"type":{"type":"STRING"}},"required":["date","type"]}},
                        "swap_slots":{"type":"ARRAY","items":{"type":"OBJECT","properties":{"date_a":{"type":"STRING"},"type_a":{"type":"STRING"},"date_b":{"type":"STRING"},"type_b":{"type":"STRING"}},"required":["date_a","type_a","date_b","type_b"]}},
                        "copy_days":{"type":"ARRAY","items":{"type":"OBJECT","properties":{"from_date":{"type":"STRING"},"to_date":{"type":"STRING"}},"required":["from_date","to_date"]}},
                        "update_slots":{"type":"ARRAY","items":{"type":"OBJECT","properties":{"date":{"type":"STRING"},"type":{"type":"STRING"},"meal_id":{"type":"STRING"},"servings":{"type":"INTEGER"},"serving_size":{"type":"STRING"},"notes":{"type":"STRING"},"locked":{"type":"BOOLEAN"}}}},
                        "clear_slots":{"type":"ARRAY","items":{"type":"OBJECT","properties":{"date":{"type":"STRING"},"type":{"type":"STRING","description":"Breakfast|Lunch|Dinner|Snack, or ALL to clear entire day."}},"required":["date"]}},
                        "save_meals_to_recipes":{"type":"ARRAY","items":{"type":"OBJECT","properties":{"meal_id":{"type":"STRING"},"title":{"type":"STRING"},"book_id":{"type":"INTEGER"},"category":{"type":"STRING"}},"required":["meal_id"]}}
                    }
                }"""
            )
        )

        AgentToolDomain.SHOPPING -> listOf(
            decl(
                "get_shopping_list",
                "Read all items, IDs, categories, check states, and linked dates in the current shopping list.",
                """{"type":"OBJECT","properties":{}}"""
            ),
            decl(
                "rebuild_shopping_list",
                "Consolidate and rebuild the shopping list from planned meals on the given dates (YYYY-MM-DD) and optional meal_types (defaults to currently visible meal types).",
                """{
                    "type":"OBJECT",
                    "properties":{
                        "dates":{"type":"ARRAY","items":{"type":"STRING"}},
                        "meal_types":{"type":"ARRAY","items":{"type":"STRING"}}
                    }
                }"""
            ),
            decl(
                "bulk_update_shopping_list",
                "Bulk add, edit, check, uncheck, remove, or clear shopping list items. Categories: Produce, Pantry, Dairy, Meat, Frozen, Bakery, Other.",
                """{
                    "type":"OBJECT",
                    "properties":{
                        "add_items":{"type":"ARRAY","items":{"type":"OBJECT","properties":{"text":{"type":"STRING"},"category":{"type":"STRING"}},"required":["text"]}},
                        "edit_items":{"type":"ARRAY","items":{"type":"OBJECT","properties":{"item_id":{"type":"STRING"},"text":{"type":"STRING"},"category":{"type":"STRING"}},"required":["item_id"]}},
                        "check_item_ids":{"type":"ARRAY","items":{"type":"STRING"}},
                        "check_matching_texts":{"type":"ARRAY","items":{"type":"STRING"}},
                        "uncheck_item_ids":{"type":"ARRAY","items":{"type":"STRING"}},
                        "uncheck_matching_texts":{"type":"ARRAY","items":{"type":"STRING"}},
                        "remove_item_ids":{"type":"ARRAY","items":{"type":"STRING"}},
                        "remove_matching_texts":{"type":"ARRAY","items":{"type":"STRING"}},
                        "clear_checked":{"type":"BOOLEAN"},
                        "clear_all":{"type":"BOOLEAN"}
                    }
                }"""
            )
        )

        AgentToolDomain.NUTRITION_AND_FAMILY -> listOf(
            decl(
                "get_nutrition_overview",
                "Read logged foods, daily totals, planned meals, and family member calorie/macro targets for a date or range (up to 31 days).",
                """{
                    "type":"OBJECT",
                    "properties":{
                        "start_date":{"type":"STRING","description":"YYYY-MM-DD"},
                        "end_date":{"type":"STRING","description":"YYYY-MM-DD"}
                    }
                }"""
            ),
            decl(
                "bulk_manage_food_log",
                "Bulk add, edit, or remove consumed food entries in the nutrition log. Never log hypothetical meals unless eaten.",
                """{
                    "type":"OBJECT",
                    "properties":{
                        "operations":{
                            "type":"ARRAY",
                            "items":{
                                "type":"OBJECT",
                                "properties":{
                                    "entry_id":{"type":"STRING","description":"Existing entry ID for edit or remove."},
                                    "date":{"type":"STRING","description":"YYYY-MM-DD"},
                                    "name":{"type":"STRING"},
                                    "portion":{"type":"STRING"},
                                    "type":{"type":"STRING","enum":["Candy","Dairy","Fruit","Vegetables","Grains","Meat & seafood","Beans & nuts","Drinks","Mixed meal","Other"]},
                                    "meal_id":{"type":"STRING","description":"Planned meal ID from get_nutrition_overview."},
                                    "batch_fraction":{"type":"NUMBER","description":"0..1 fraction of whole cooked batch eaten (use with meal_id)."},
                                    "meal_servings":{"type":"NUMBER","description":"Servings eaten (use with meal_id instead of batch_fraction)."},
                                    "portion_multiplier":{"type":"NUMBER","description":"Scale existing entry nutrients proportionally."},
                                    "remove":{"type":"BOOLEAN"},
                                    "estimated":{"type":"BOOLEAN"},
                                    "nutrition":{"type":"OBJECT","properties":{"calories":{"type":"NUMBER"},"protein":{"type":"NUMBER"},"carbs":{"type":"NUMBER"},"fat":{"type":"NUMBER"},"fiber":{"type":"NUMBER"}}}
                                }
                            }
                        }
                    },
                    "required":["operations"]
                }"""
            ),
            decl(
                "bulk_manage_family_members",
                "Add, update, or remove family members and calculate their Mifflin-St Jeor TDEE & daily calorie/macro targets.",
                """{
                    "type":"OBJECT",
                    "properties":{
                        "upsert":{
                            "type":"ARRAY",
                            "items":{
                                "type":"OBJECT",
                                "properties":{
                                    "id":{"type":"STRING","description":"Existing member ID (or omit to match by name / add new)."},
                                    "name":{"type":"STRING"},
                                    "birth_year":{"type":"INTEGER"},
                                    "height_cm":{"type":"NUMBER"},
                                    "weight_kg":{"type":"NUMBER"},
                                    "sex":{"type":"STRING","enum":["Female","Male"]},
                                    "activity":{"type":"STRING","enum":["Inactive","LowActive","Active","VeryActive"]},
                                    "goal":{"type":"STRING","enum":["Lose","Maintain","Gain"]},
                                    "use_targets":{"type":"BOOLEAN"}
                                }
                            }
                        },
                        "remove_ids":{"type":"ARRAY","items":{"type":"STRING"}}
                    }
                }"""
            )
        )

        AgentToolDomain.SETTINGS_AND_COOKING -> listOf(
            decl(
                "get_app_settings",
                "Read meal-planning style prompt, default servings, Plan view settings (visible meal types, Day/Week view, card macros), toggles, model, and active cooking session.",
                """{"type":"OBJECT","properties":{}}"""
            ),
            decl(
                "update_app_settings",
                "Update meal-planning style prompt, refine preferences, default servings (1..12), Plan view settings (visible_meal_types, plan_week_overview, show_plan_card_macros, show_plan_daily_targets), or sharing/context toggles.",
                """{
                    "type":"OBJECT",
                    "properties":{
                        "style_prompt":{"type":"STRING"},
                        "refine_request":{"type":"STRING","description":"Natural-language adjustment to refine current style_prompt."},
                        "servings":{"type":"INTEGER"},
                        "visible_meal_types":{"type":"ARRAY","items":{"type":"STRING","enum":["Breakfast","Lunch","Dinner","Snack"]}},
                        "plan_week_overview":{"type":"BOOLEAN"},
                        "show_plan_card_macros":{"type":"BOOLEAN"},
                        "show_plan_daily_targets":{"type":"BOOLEAN"},
                        "use_shared_text_for_planning":{"type":"BOOLEAN"},
                        "use_recent_chat_context":{"type":"BOOLEAN"}
                    }
                }"""
            ),
            decl(
                "manage_active_cooking",
                "Open a recipe/meal in Cook or step-by-step Guide, update servings/notes/checked steps, or revise the remaining steps of an active cooking session.",
                """{
                    "type":"OBJECT",
                    "properties":{
                        "open_recipe_id":{"type":"INTEGER"},
                        "open_meal_id":{"type":"STRING"},
                        "step_by_step":{"type":"BOOLEAN"},
                        "servings":{"type":"INTEGER"},
                        "set_notes":{"type":"STRING"},
                        "append_note":{"type":"STRING"},
                        "check_step_numbers":{"type":"ARRAY","items":{"type":"INTEGER"}},
                        "uncheck_step_numbers":{"type":"ARRAY","items":{"type":"INTEGER"}},
                        "revise":{
                            "type":"OBJECT",
                            "properties":{
                                "title":{"type":"STRING"},
                                "summary":{"type":"STRING"},
                                "ingredients":{"type":"ARRAY","items":{"type":"STRING"}},
                                "steps":{"type":"ARRAY","items":{"type":"STRING"},"description":"Remaining unfinished steps only."},
                                "calories":{"type":"INTEGER"},
                                "protein":{"type":"INTEGER"},
                                "carbs":{"type":"INTEGER"},
                                "fat":{"type":"INTEGER"},
                                "fiber":{"type":"INTEGER"}
                            },
                            "required":["title","summary","ingredients","steps","calories","protein","carbs","fat","fiber"]
                        }
                    }
                }"""
            )
        )

        AgentToolDomain.WEB_RECIPES -> listOf(
            decl(
                "find_online_recipes",
                "Find published recipes on the web (1 to 5 results), and optionally save them when explicitly requested.",
                """{
                    "type":"OBJECT",
                    "properties":{
                        "query":{"type":"STRING","description":"1-3 dish keywords."},
                        "count":{"type":"INTEGER","description":"1 to 5, default 1."},
                        "save":{"type":"BOOLEAN","description":"True only when user explicitly asks to add/save."},
                        "source_url":{"type":"STRING","description":"Exact publisher URL from previous reply when asked to save it."}
                    },
                    "required":["query","save"]
                }"""
            ),
            decl(
                "inspect_or_import_urls",
                "Inspect or bulk-import recipes from one or more public webpage URLs.",
                """{
                    "type":"OBJECT",
                    "properties":{
                        "urls":{"type":"ARRAY","items":{"type":"STRING"}},
                        "import_to_library":{"type":"BOOLEAN","description":"True only when user explicitly asks to import/add/save the links."},
                        "book_id":{"type":"INTEGER"},
                        "category":{"type":"STRING"},
                        "question":{"type":"STRING"}
                    },
                    "required":["urls","import_to_library"]
                }"""
            )
        )
    }

    private fun decl(name: String, description: String, parametersJson: String): JSONObject =
        JSONObject()
            .put("name", name)
            .put("description", description)
            .put("parameters", JSONObject(parametersJson))
}

internal fun JSONArray?.toLongs(): List<Long> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { idx ->
        val v = optLong(idx, Long.MIN_VALUE)
        v.takeIf { it != Long.MIN_VALUE }
    }

internal fun CookingChatContext.revisedMealFromTool(args: JSONObject): Meal {
    val title = args.optString("title").trim()
    val summary = args.optString("summary").trim()
    val ingredients = args.optJSONArray("ingredients").toStrings()
    val remaining = args.optJSONArray("steps").toStrings()
    val calories = args.optInt("calories", -1)
    val protein = args.optInt("protein", -1)
    val carbs = args.optInt("carbs", -1)
    val fat = args.optInt("fat", -1)
    val fiber = args.optInt("fiber", -1)
    require(title.isNotBlank() && summary.isNotBlank() && ingredients.isNotEmpty() && remaining.isNotEmpty() &&
        listOf(calories, protein, carbs, fat, fiber).all { it >= 0 }) {
        "Gemini returned an incomplete recipe revision. Try asking for the change again."
    }
    val completed = meal.steps.filterIndexed { index, _ -> index in meal.checkedSteps }
    val steps = completed + remaining
    require(!containsExcludedFoods(title, summary, *ingredients.toTypedArray(), *steps.toTypedArray())) {
        "This revision includes fish or mushrooms. Ask for a different ingredient."
    }
    val checkedAmounts = meal.checkedIngredients.mapNotNull(meal.ingredients::getOrNull).toMutableList()
    val revised = meal.copy(
        title = title,
        summary = summary,
        ingredients = ingredients,
        steps = steps,
        checkedIngredients = ingredients.indices.filter { checkedAmounts.remove(ingredients[it]) }.toSet(),
        checkedSteps = completed.indices.toSet()
    )
    if (ingredients.sorted() == meal.ingredients.sorted()) return revised
    return revised.copy(
        calories = calories,
        protein = protein,
        carbs = carbs,
        fat = fat,
        fiber = fiber,
        estimatedNutrition = nutritionFields,
        reportedZeroNutrition = emptySet()
    )
}
