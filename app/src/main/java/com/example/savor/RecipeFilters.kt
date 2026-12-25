package com.example.savor

internal enum class RecipeMetric(val label: String, val unit: String) {
    PROTEIN("Protein", "g"),
    RATING("Rating", "stars"),
    TOTAL_TIME("Total time", "min"),
    FAT("Fat", "g"),
    CARBS("Carbs", "g"),
    FIBER("Fiber", "g"),
    CALORIES("Calories", "kcal");

    fun accepts(value: Int): Boolean = if (this == RATING) value in 1..5 else value >= 0

    fun value(recipe: Recipe): Int? = when (this) {
        RATING -> recipe.rating.takeIf(::accepts)
        TOTAL_TIME -> recipe.totalTimeMinutes.takeIf { it > 0 }
        else -> recipe.nutritionValues()[name.lowercase()]
    }
}

internal data class RecipeRange(val minimum: Int?, val maximum: Int?) {
    fun matches(value: Int): Boolean =
        (minimum == null || value >= minimum) && (maximum == null || value <= maximum)

    fun label(metric: RecipeMetric): String {
        val limits = when {
            minimum != null && maximum != null -> "$minimum–$maximum"
            minimum != null -> "≥$minimum"
            else -> "≤$maximum"
        }
        return "${metric.label} $limits ${metric.unit}"
    }
}

internal enum class RecipeSortField(val label: String) {
    NAME("Name"),
    CATEGORY("Chapter / Category"),
    PAGE_NUMBER("Book page"),
    FAVORITES("Favorites first"),
    RECENT("Recently added")
}

internal data class RecipeSort(
    val field: RecipeSortField = RecipeSortField.NAME,
    val metric: RecipeMetric? = null,
    val descending: Boolean = false
) {
    val label: String
        get() = if (metric != null) {
            "${metric.label} ${if (descending) "high to low" else "low to high"}"
        } else {
            when (this.field) {
                RecipeSortField.NAME -> if (descending) "Name Z–A" else "Name A–Z"
                RecipeSortField.CATEGORY -> if (descending) "Chapter Z–A" else "Chapter A–Z"
                RecipeSortField.PAGE_NUMBER -> if (descending) "Page high to low" else "Page low to high"
                RecipeSortField.FAVORITES -> "Favorites first"
                RecipeSortField.RECENT -> if (descending) "Oldest first" else "Newest first"
            }
        }
}

internal data class RecipeFilters(
    val ranges: Map<RecipeMetric, RecipeRange> = emptyMap(),
    val sort: RecipeSort? = null,
    val category: String? = null,
    val tag: String? = null,
    val favoritesOnly: Boolean = false
) {
    fun applyTo(recipes: List<Recipe>, query: String): List<Recipe> {
        val search = query.trim()
        val matches = recipes.filter { recipe ->
            val matchesQuery = search.isEmpty() ||
                recipe.title.contains(search, ignoreCase = true) ||
                recipe.cuisine.contains(search, ignoreCase = true) ||
                recipe.category.contains(search, ignoreCase = true) ||
                recipe.tips.contains(search, ignoreCase = true) ||
                recipe.note.contains(search, ignoreCase = true) ||
                recipe.tags.any { it.contains(search, ignoreCase = true) } ||
                recipe.ingredients.any { it.contains(search, ignoreCase = true) }
            val matchesCategory = category == null ||
                (category == "Uncategorized" && recipe.category.isBlank()) ||
                recipe.category.equals(category, ignoreCase = true)
            val matchesTag = tag == null || recipe.tags.any { it.equals(tag, ignoreCase = true) }
            val matchesFav = !favoritesOnly || recipe.isFavorite
            val matchesRanges = ranges.all { (metric, range) ->
                metric.value(recipe)?.let(range::matches) == true
            }
            matchesQuery && matchesCategory && matchesTag && matchesFav && matchesRanges
        }
        val order = sort ?: return matches
        val byTitle = compareBy(String.CASE_INSENSITIVE_ORDER, Recipe::title)
        val metric = order.metric
        if (metric != null) {
            val numericOrder = if (order.descending) reverseOrder<Int>() else naturalOrder()
            val orderedMetric = compareBy(nullsLast(numericOrder), metric::value)
            return matches.sortedWith(orderedMetric.then(byTitle))
        }
        val comparator: Comparator<Recipe> = when (order.field) {
            RecipeSortField.NAME -> if (order.descending) byTitle.reversed() else byTitle
            RecipeSortField.CATEGORY -> {
                val byCat = compareBy<Recipe> { it.category.ifBlank { "zzz" }.lowercase() }
                (if (order.descending) byCat.reversed() else byCat).then(byTitle)
            }
            RecipeSortField.PAGE_NUMBER -> {
                val numOrder = if (order.descending) reverseOrder<Int>() else naturalOrder()
                compareBy<Recipe, Int?>(nullsLast(numOrder)) { it.pageNumber }.then(byTitle)
            }
            RecipeSortField.FAVORITES -> compareByDescending<Recipe> { it.isFavorite }.then(byTitle)
            RecipeSortField.RECENT -> {
                if (order.descending) compareBy<Recipe> { it.createdAt }.then(byTitle)
                else compareByDescending<Recipe> { it.createdAt }.then(byTitle)
            }
        }
        return matches.sortedWith(comparator)
    }
}

internal fun filterBookNotes(
    notes: List<BookNote>,
    query: String,
    section: String? = null,
    tag: String? = null
): List<BookNote> {
    val search = query.trim()
    return notes.filter { note ->
        val matchesQuery = search.isEmpty() ||
            note.title.contains(search, ignoreCase = true) ||
            note.section.contains(search, ignoreCase = true) ||
            note.content.contains(search, ignoreCase = true) ||
            note.tags.any { it.contains(search, ignoreCase = true) }
        val matchesSection = section == null || note.section.equals(section, ignoreCase = true)
        val matchesTag = tag == null || note.tags.any { it.equals(tag, ignoreCase = true) }
        matchesQuery && matchesSection && matchesTag
    }
}
