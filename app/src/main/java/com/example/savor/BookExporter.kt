package com.example.savor

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter

internal data class BookExportOptions(
    val bookTitle: String = "My Recipe Book",
    val subtitle: String = "Collected Recipes, Tips & Notes",
    val includeToc: Boolean = true,
    val includeNutrition: Boolean = true,
    val includeTipsAndNotes: Boolean = true,
    val includeIndex: Boolean = true
)

internal fun exportBookHtml(
    recipes: List<Recipe>,
    notes: List<BookNote>,
    options: BookExportOptions = BookExportOptions()
): String {
    val dateLabel = LocalDate.now().format(DateTimeFormatter.ofPattern("MMMM d, yyyy"))
    val sortedNotes = notes.sortedWith(
        compareByDescending<BookNote> { it.isPinned }
            .thenBy { it.pageNumber ?: Int.MAX_VALUE }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
    )
    val sortedRecipes = recipes.sortedWith(
        compareBy<Recipe> { it.category.ifBlank { "zzz" }.lowercase() }
            .thenBy { it.pageNumber ?: Int.MAX_VALUE }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
    )
    val chapters = sortedRecipes.groupBy { it.category.ifBlank { "Uncategorized" } }
    val chapterNamesLower = chapters.keys.map { it.lowercase() }.toSet()
    val generalNotes = sortedNotes.filter { it.section.lowercase() !in chapterNamesLower }
    val chapterNotes = sortedNotes.filter { it.section.lowercase() in chapterNamesLower }
        .groupBy { it.section.lowercase() }

    return buildString {
        appendLine("<!DOCTYPE html>")
        appendLine("<html lang=\"en\">")
        appendLine("<head>")
        appendLine("<meta charset=\"UTF-8\">")
        appendLine("<title>${options.bookTitle.escapeHtml()}</title>")
        appendLine("<style>")
        appendLine("""
            body { font-family: Georgia, 'Times New Roman', serif; color: #222; line-height: 1.55; max-width: 780px; margin: 40px auto; padding: 0 24px; }
            .cover { text-align: center; padding: 60px 20px; border-bottom: 2px solid #4f6b3a; margin-bottom: 36px; }
            .cover h1 { font-size: 32pt; color: #2f4222; margin-bottom: 8px; }
            .cover .subtitle { font-size: 14pt; color: #555; font-style: italic; margin-bottom: 16px; }
            .cover .meta { font-size: 10pt; color: #777; font-family: Arial, sans-serif; }
            h1 { font-size: 20pt; color: #2f4222; border-bottom: 1.5px solid #c5d1b8; padding-bottom: 4px; margin-top: 32px; page-break-before: always; }
            h2 { font-size: 15pt; color: #3d2b1f; margin-top: 24px; margin-bottom: 6px; }
            h3 { font-size: 11pt; color: #4f6b3a; text-transform: uppercase; letter-spacing: 0.6px; margin-top: 14px; margin-bottom: 4px; font-family: Arial, sans-serif; }
            .recipe-meta { font-family: Arial, sans-serif; font-size: 9.5pt; color: #555; margin-bottom: 10px; }
            table.nutrition { border-collapse: collapse; margin: 10px 0 14px 0; font-family: Arial, sans-serif; font-size: 9.5pt; width: 100%; max-width: 520px; }
            table.nutrition th, table.nutrition td { border: 1px solid #d5dccd; padding: 5px 10px; text-align: center; }
            table.nutrition th { background-color: #f1f5ec; color: #2f4222; }
            .tips-box { background-color: #faf6ee; border-left: 4px solid #c97a4b; padding: 10px 14px; margin: 12px 0; }
            .note-box { background-color: #f4f7f1; border-left: 4px solid #4f6b3a; padding: 12px 16px; margin: 14px 0; }
            ul, ol { margin-top: 4px; margin-bottom: 10px; }
            li { margin-bottom: 4px; }
            .toc-section { margin-bottom: 12px; }
            hr.recipe-sep { border: none; border-top: 1px dashed #d5d5d5; margin: 24px 0; }
        """.trimIndent())
        appendLine("</style>")
        appendLine("</head>")
        appendLine("<body>")

        // Cover
        appendLine("<div class=\"cover\">")
        appendLine("<h1>${options.bookTitle.escapeHtml()}</h1>")
        if (options.subtitle.isNotBlank()) {
            appendLine("<p class=\"subtitle\">${options.subtitle.escapeHtml()}</p>")
        }
        appendLine("<p class=\"meta\">${recipes.size} Recipes &middot; ${notes.size} Note Pages &middot; Exported $dateLabel</p>")
        appendLine("</div>")

        // Table of Contents
        if (options.includeToc && (recipes.isNotEmpty() || notes.isNotEmpty())) {
            appendLine("<h1>Table of Contents</h1>")
            if (options.includeTipsAndNotes && generalNotes.isNotEmpty()) {
                generalNotes.groupBy { it.section }.forEach { (section, secNotes) ->
                    appendLine("<div class=\"toc-section\"><strong>${section.escapeHtml()}</strong><ul>")
                    secNotes.forEach { n ->
                        val page = n.pageNumber?.let { " (p. $it)" }.orEmpty()
                        appendLine("<li>${n.title.escapeHtml()}$page</li>")
                    }
                    appendLine("</ul></div>")
                }
            }
            chapters.forEach { (chapter, list) ->
                appendLine("<div class=\"toc-section\"><strong>${chapter.escapeHtml()}</strong> (${list.size})<ul>")
                list.forEach { r ->
                    val page = r.pageNumber?.let { " (p. $it)" }.orEmpty()
                    val cal = r.nutritionValues()["calories"]?.let {
                        val prefix = if ("calories" in r.estimatedNutrition) "≈" else ""
                        " &mdash; $prefix$it kcal"
                    }.orEmpty()
                    appendLine("<li>${r.title.escapeHtml()}$page$cal</li>")
                }
                appendLine("</ul></div>")
            }
        }

        // General Notes / Tips & Tricks Pages
        if (options.includeTipsAndNotes && generalNotes.isNotEmpty()) {
            generalNotes.groupBy { it.section }.forEach { (section, secNotes) ->
                appendLine("<h1>${section.escapeHtml()}</h1>")
                secNotes.forEach { note ->
                    appendNoteHtml(note)
                }
            }
        }

        // Recipe Chapters
        chapters.forEach { (chapter, chapterRecipes) ->
            appendLine("<h1>${chapter.escapeHtml()}</h1>")
            if (options.includeTipsAndNotes) {
                chapterNotes[chapter.lowercase()].orEmpty().forEach { note ->
                    appendNoteHtml(note)
                }
            }
            chapterRecipes.forEachIndexed { idx, recipe ->
                if (idx > 0) appendLine("<hr class=\"recipe-sep\">")
                appendRecipeHtml(recipe, options)
            }
        }

        // Alphabetical Index
        if (options.includeIndex && recipes.isNotEmpty()) {
            appendLine("<h1>Recipe Index</h1>")
            appendLine("<ul>")
            recipes.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, Recipe::title)).forEach { r ->
                val cat = r.category.ifBlank { r.cuisine }.takeIf { it.isNotBlank() }?.let { " &mdash; ${it.escapeHtml()}" }.orEmpty()
                val page = r.pageNumber?.let { " (p. $it)" }.orEmpty()
                appendLine("<li><strong>${r.title.escapeHtml()}</strong>$cat$page</li>")
            }
            appendLine("</ul>")
        }

        appendLine("</body></html>")
    }
}

private fun StringBuilder.appendNoteHtml(note: BookNote) {
    val page = note.pageNumber?.let { " &middot; Page $it" }.orEmpty()
    val tags = if (note.tags.isNotEmpty()) " &middot; ${note.tags.joinToString(", ") { "#$it" }.escapeHtml()}" else ""
    appendLine("<div class=\"note-box\">")
    appendLine("<h2>${note.title.escapeHtml()}</h2>")
    if (page.isNotEmpty() || tags.isNotEmpty()) {
        appendLine("<p class=\"recipe-meta\">${note.section.escapeHtml()}$page$tags</p>")
    }
    note.content.split(Regex("\\n\\s*\\n")).forEach { para ->
        val trimmed = para.trim()
        if (trimmed.isNotEmpty()) {
            appendLine("<p>${trimmed.escapeHtml().replace("\n", "<br>")}</p>")
        }
    }
    appendLine("</div>")
}

private fun StringBuilder.appendRecipeHtml(recipe: Recipe, options: BookExportOptions) {
    val fav = if (recipe.isFavorite) "★ " else ""
    val page = recipe.pageNumber?.let { " (p. $it)" }.orEmpty()
    appendLine("<h2>$fav${recipe.title.escapeHtml()}$page</h2>")

    val metaParts = buildList {
        if (recipe.cuisine.isNotBlank()) add(recipe.cuisine)
        add("${recipe.servings} servings")
        if (recipe.prepTimeMinutes > 0) add("Prep ${recipe.prepTimeMinutes} min")
        if (recipe.cookTimeMinutes > 0) add("Cook ${recipe.cookTimeMinutes} min")
        if (recipe.rating in 1..5) add("Rating: ${"★".repeat(recipe.rating)}")
        if (recipe.tags.isNotEmpty()) add(recipe.tags.joinToString(", ") { "#$it" })
    }
    appendLine("<p class=\"recipe-meta\">${metaParts.joinToString(" &middot; ").escapeHtml()}</p>")

    if (options.includeNutrition) {
        val nutrition = recipe.nutritionValues()
        if (nutrition.isNotEmpty()) {
            val est = recipe.estimatedNutrition
            val hasEst = est.isNotEmpty()
            appendLine("<h3>Approximate Nutrition Per Serving${if (hasEst) " (≈ estimated)" else ""}</h3>")
            appendLine("<table class=\"nutrition\"><tr><th>Calories</th><th>Protein</th><th>Carbs</th><th>Fat</th><th>Fiber</th></tr><tr>")
            appendLine("<td>${est.nutritionAmount("calories", nutrition["calories"])} kcal</td>")
            appendLine("<td>${est.nutritionAmount("protein", nutrition["protein"])} g</td>")
            appendLine("<td>${est.nutritionAmount("carbs", nutrition["carbs"])} g</td>")
            appendLine("<td>${est.nutritionAmount("fat", nutrition["fat"])} g</td>")
            appendLine("<td>${est.nutritionAmount("fiber", nutrition["fiber"])} g</td>")
            appendLine("</tr></table>")
        }
    }

    if (recipe.ingredients.isNotEmpty()) {
        appendLine("<h3>Ingredients</h3><ul>")
        recipe.ingredients.forEach { appendLine("<li>${it.escapeHtml()}</li>") }
        appendLine("</ul>")
    }

    if (recipe.steps.isNotEmpty()) {
        appendLine("<h3>Instructions</h3><ol>")
        recipe.steps.forEach { appendLine("<li>${it.escapeHtml()}</li>") }
        appendLine("</ol>")
    }

    if (options.includeTipsAndNotes) {
        if (recipe.tips.isNotBlank()) {
            appendLine("<div class=\"tips-box\"><strong>Tips &amp; Tricks:</strong> ${recipe.tips.escapeHtml().replace("\n", "<br>")}</div>")
        }
        if (recipe.note.isNotBlank()) {
            appendLine("<p><strong>Notes:</strong> ${recipe.note.escapeHtml().replace("\n", "<br>")}</p>")
        }
    }
}

private fun String.escapeHtml(): String =
    replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

internal fun shareBookHtmlToGoogleDocs(context: Context, html: String, fileName: String) {
    val dir = File(context.cacheDir, "book-exports").apply { mkdirs() }
    val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "recipe-book.html" }
    val file = File(dir, if (safeName.endsWith(".html", true)) safeName else "$safeName.html")
    file.writeText(html, Charsets.UTF_8)
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.recipe-photos", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/html"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, fileName.removeSuffix(".html"))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Export to Google Drive / Docs"))
}
