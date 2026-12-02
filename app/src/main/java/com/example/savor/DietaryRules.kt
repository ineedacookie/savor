package com.example.savor

private val excludedFoodPattern = Regex(
    "\\b(?:mushrooms?|shiitake|portobello|cremini|crimini|porcini|morels?|enoki|maitake|chanterelle|truffles?|fungi|fungus|fish|salmon|tuna|cod|trout|tilapia|sardines?|anchov(?:y|ies)|mackerel|halibut|mahi(?:[ -]?mahi)?|pollock|haddock|barramundi|snapper|sole|swordfish|catfish|herring|eel|whitefish|bass|grouper|perch|flounder|mullet|bluefish)\\b",
    RegexOption.IGNORE_CASE
)

fun containsExcludedFoods(vararg text: String): Boolean = text.any(excludedFoodPattern::containsMatchIn)

fun Recipe.hasExcludedFoods(): Boolean = containsExcludedFoods(title, cuisine, note, *ingredients.toTypedArray(), *steps.toTypedArray())

fun Meal.hasExcludedFoods(): Boolean = containsExcludedFoods(title, summary, *ingredients.toTypedArray(), *steps.toTypedArray())
