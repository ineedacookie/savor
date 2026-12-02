package com.example.savor

internal enum class RecipeMetric(val label: String, val unit: String) {
    PROTEIN("Protein", "g"),
    RATING("Rating", "stars"),
    FAT("Fat", "g"),
    CARBS("Carbs", "g"),
    FIBER("Fiber", "g"),
    CALORIES("Calories", "kcal");

    fun accepts(value: Int): Boolean = if (this == RATING) value in 1..5 else value >= 0

    fun value(recipe: Recipe): Int? = if (this == RATING) recipe.rating.takeIf(::accepts)
        else recipe.nutritionValues()[name.lowercase()]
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

internal data class RecipeSort(val metric: RecipeMetric? = null, val descending: Boolean = false) {
    val label: String get() = if (metric == null) {
        if (descending) "Name Z–A" else "Name A–Z"
    } else {
        "${metric.label} ${if (descending) "high to low" else "low to high"}"
    }
}

internal data class RecipeFilters(
    val ranges: Map<RecipeMetric, RecipeRange> = emptyMap(),
    val sort: RecipeSort? = null
) {
    fun applyTo(recipes: List<Recipe>, query: String): List<Recipe> {
        val search = query.trim()
        val matches = recipes.filter { recipe ->
            (recipe.title.contains(search, ignoreCase = true) ||
                recipe.ingredients.any { it.contains(search, ignoreCase = true) }) &&
                ranges.all { (metric, range) ->
                    metric.value(recipe)?.let(range::matches) == true
                }
        }
        val order = sort ?: return matches
        val byTitle = compareBy(String.CASE_INSENSITIVE_ORDER, Recipe::title)
        val metric = order.metric ?: return matches.sortedWith(if (order.descending) byTitle.reversed() else byTitle)
        val numericOrder = if (order.descending) reverseOrder<Int>() else naturalOrder()
        val orderedMetric = compareBy(nullsLast(numericOrder), metric::value)
        return matches.sortedWith(orderedMetric.then(byTitle))
    }
}
