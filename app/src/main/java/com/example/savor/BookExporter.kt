package com.example.savor

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal data class BookExportOptions(
    val bookTitle: String = "My Recipe Book",
    val subtitle: String = "Collected Recipes, Tips & Notes",
    val includeToc: Boolean = true,
    val includeNutrition: Boolean = true,
    val includeTipsAndNotes: Boolean = true,
    val includeIndex: Boolean = true
)

internal data class BookTocEntry(
    val title: String,
    val startPage: Int,
    val anchor: String
)

internal data class BookIndexEntry(
    val chapter: String,
    val title: String,
    val startPage: Int,
    val anchor: String
)

internal data class BookLayout(
    val chapters: List<Pair<String, List<Recipe>>>,
    val notesBySection: List<Pair<String, List<BookNote>>>,
    val tocEntries: List<BookTocEntry>,
    val indexEntries: List<BookIndexEntry>,
    val recipeStartPages: Map<Long, Int>,
    val recipeAnchors: Map<Long, String>,
    val chapterAnchors: Map<String, String>,
    val notesStartPage: Int?,
    val indexStartPage: Int?
)

private const val LINES_PER_PAGE = 44

private fun chapterOrderIndex(chapter: String): Int {
    if (chapter.equals("Uncategorized", ignoreCase = true)) return Int.MAX_VALUE
    val idx = defaultBookCategories.indexOfFirst { it.equals(chapter, ignoreCase = true) }
    return if (idx >= 0) idx else defaultBookCategories.size
}

internal fun orderedBookChapters(recipes: List<Recipe>): List<Pair<String, List<Recipe>>> {
    val grouped = recipes.groupBy { it.category.trim().ifBlank { "Uncategorized" } }
    return grouped.keys
        .sortedWith(compareBy<String>({ chapterOrderIndex(it) }, { it.lowercase() }))
        .map { chapter ->
            val list = grouped[chapter].orEmpty().sortedWith(
                compareBy<Recipe> { it.pageNumber ?: Int.MAX_VALUE }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
            )
            chapter to list
        }
}

internal fun buildBookLayout(
    recipes: List<Recipe>,
    notes: List<BookNote>,
    options: BookExportOptions = BookExportOptions()
): BookLayout {
    val chapters = orderedBookChapters(recipes)
    val sortedNotes = if (options.includeTipsAndNotes) {
        notes.sortedWith(
            compareBy<BookNote> { it.section.ifBlank { "Tips & Tricks" }.lowercase() }
                .thenByDescending { it.isPinned }
                .thenBy { it.pageNumber ?: Int.MAX_VALUE }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
        )
    } else emptyList()
    val notesBySection = sortedNotes
        .groupBy { it.section.ifBlank { "Tips & Tricks" } }
        .entries
        .map { it.key to it.value }

    // Page 1: Cover page
    var currentPage = 1
    // Page 2: Table of Contents (if included)
    if (options.includeToc && (chapters.isNotEmpty() || notesBySection.isNotEmpty())) {
        val tocLines = 3 + chapters.size + (if (notesBySection.isNotEmpty()) 1 else 0) + (if (options.includeIndex && recipes.isNotEmpty()) 1 else 0)
        val tocPages = ((tocLines - 1) / LINES_PER_PAGE) + 1
        currentPage += tocPages
    }

    val tocEntries = mutableListOf<BookTocEntry>()
    val chapterAnchors = mutableMapOf<String, String>()
    val recipeAnchors = mutableMapOf<Long, String>()
    val recipeStartPages = mutableMapOf<Long, Int>()
    val indexEntries = mutableListOf<BookIndexEntry>()

    chapters.forEachIndexed { cIdx, (chapter, chapterRecipes) ->
        currentPage += 1
        val chapterStartPage = currentPage
        val chapAnchor = "chap_$cIdx"
        chapterAnchors[chapter] = chapAnchor
        tocEntries += BookTocEntry(chapter, chapterStartPage, chapAnchor)

        var linesOnPage = 3 // Chapter heading + spacing
        chapterRecipes.forEachIndexed { rIdx, recipe ->
            val recipeLines = estimateRecipeLines(recipe, options)
            if (rIdx > 0 && linesOnPage + minOf(recipeLines, 12) > LINES_PER_PAGE) {
                currentPage += 1
                linesOnPage = 0
            }
            val rStartPage = currentPage
            val rAnchor = "rec_${cIdx}_${rIdx}_${recipe.id.coerceAtLeast(0)}"
            recipeAnchors[recipe.id] = rAnchor
            recipeStartPages[recipe.id] = rStartPage
            indexEntries += BookIndexEntry(chapter, recipe.title, rStartPage, rAnchor)

            linesOnPage += recipeLines
            while (linesOnPage > LINES_PER_PAGE) {
                currentPage += 1
                linesOnPage -= LINES_PER_PAGE
            }
        }
    }

    var notesStartPage: Int? = null
    if (options.includeTipsAndNotes && notesBySection.isNotEmpty()) {
        currentPage += 1
        notesStartPage = currentPage
        tocEntries += BookTocEntry("Notes & Tips", notesStartPage, "sec_notes")
        var linesOnPage = 3
        notesBySection.forEach { (_, secNotes) ->
            linesOnPage += 3
            secNotes.forEach { note ->
                val noteLines = 3 + note.content.lines().sumOf { (it.length / 72) + 1 }
                if (linesOnPage + minOf(noteLines, 8) > LINES_PER_PAGE) {
                    currentPage += 1
                    linesOnPage = 0
                }
                linesOnPage += noteLines
                while (linesOnPage > LINES_PER_PAGE) {
                    currentPage += 1
                    linesOnPage -= LINES_PER_PAGE
                }
            }
        }
    }

    var indexStartPage: Int? = null
    if (options.includeIndex && recipes.isNotEmpty()) {
        currentPage += 1
        indexStartPage = currentPage
        tocEntries += BookTocEntry("Recipe Index", indexStartPage, "sec_index")
    }

    // Sort index by chapter (in book chapter order) then alphabetically by title
    val chapterOrderMap = chapters.mapIndexed { idx, (name, _) -> name to idx }.toMap()
    val sortedIndex = indexEntries.sortedWith(
        compareBy<BookIndexEntry> { chapterOrderMap[it.chapter] ?: Int.MAX_VALUE }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
    )

    return BookLayout(
        chapters = chapters,
        notesBySection = notesBySection,
        tocEntries = tocEntries,
        indexEntries = sortedIndex,
        recipeStartPages = recipeStartPages,
        recipeAnchors = recipeAnchors,
        chapterAnchors = chapterAnchors,
        notesStartPage = notesStartPage,
        indexStartPage = indexStartPage
    )
}

private fun estimateRecipeLines(recipe: Recipe, options: BookExportOptions): Int {
    var lines = 4 // title + metadata + spacing
    if (options.includeNutrition && recipe.nutritionValues().isNotEmpty()) lines += 5
    if (recipe.ingredients.isNotEmpty()) lines += 2 + recipe.ingredients.sumOf { (it.length / 70) + 1 }
    if (recipe.steps.isNotEmpty()) lines += 2 + recipe.steps.sumOf { (it.length / 66) + 1 }
    if (options.includeTipsAndNotes && recipe.tips.isNotBlank()) lines += 2 + (recipe.tips.length / 68) + 1
    if (options.includeTipsAndNotes && recipe.note.isNotBlank()) lines += 1 + (recipe.note.length / 68) + 1
    return lines
}

internal fun exportBookDocx(
    recipes: List<Recipe>,
    notes: List<BookNote>,
    options: BookExportOptions = BookExportOptions()
): ByteArray {
    val layout = buildBookLayout(recipes, notes, options)
    val documentXml = buildDocumentXml(recipes, notes, options, layout)

    return ByteArrayOutputStream().use { out ->
        ZipOutputStream(out).use { zip ->
            zip.putTextEntry("[Content_Types].xml", CONTENT_TYPES_XML)
            zip.putTextEntry("_rels/.rels", ROOT_RELS_XML)
            zip.putTextEntry("word/_rels/document.xml.rels", DOCUMENT_RELS_XML)
            zip.putTextEntry("word/styles.xml", STYLES_XML)
            zip.putTextEntry("word/numbering.xml", NUMBERING_XML)
            zip.putTextEntry("word/footer1.xml", FOOTER_XML)
            zip.putTextEntry("word/document.xml", documentXml)
        }
        out.toByteArray()
    }
}

private fun ZipOutputStream.putTextEntry(name: String, content: String) {
    putNextEntry(ZipEntry(name))
    write(content.toByteArray(Charsets.UTF_8))
    closeEntry()
}

private fun buildDocumentXml(
    recipes: List<Recipe>,
    notes: List<BookNote>,
    options: BookExportOptions,
    layout: BookLayout
): String {
    val dateLabel = LocalDate.now().format(DateTimeFormatter.ofPattern("MMMM d, yyyy"))
    var nextBookmarkId = 1

    fun StringBuilder.appendBookmarkWrapped(anchor: String, innerXml: String) {
        val id = nextBookmarkId++
        append("<w:bookmarkStart w:id=\"$id\" w:name=\"${anchor.escapeXml()}\"/>")
        append(innerXml)
        append("<w:bookmarkEnd w:id=\"$id\"/>")
    }

    return buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
        append("<w:body>")

        // 1. COVER PAGE
        appendParagraph(spacingBefore = 2400, spacingAfter = 240, align = "center", style = "Title") {
            appendRun(options.bookTitle.ifBlank { "My Recipe Book" }, bold = true, sizeHalfPt = 56, color = "2F4222")
        }
        if (options.subtitle.isNotBlank()) {
            appendParagraph(spacingBefore = 0, spacingAfter = 320, align = "center", style = "Subtitle") {
                appendRun(options.subtitle, italic = true, sizeHalfPt = 28, color = "555555")
            }
        }
        appendParagraph(spacingBefore = 400, spacingAfter = 200, align = "center") {
            appendRun(
                "${recipes.size} Recipes  •  ${if (options.includeTipsAndNotes) notes.size else 0} Note Pages  •  Exported $dateLabel",
                sizeHalfPt = 20,
                color = "666666"
            )
        }
        appendPageBreak()

        // 2. TABLE OF CONTENTS (Chapters only + end sections, with start pages)
        if (options.includeToc && layout.tocEntries.isNotEmpty()) {
            appendParagraph(spacingBefore = 0, spacingAfter = 240, style = "Heading1") {
                appendRun("Table of Contents")
            }
            // Word/Google Docs TOC SDT wrapper with TOC \o "1-1" (Heading 1 chapters only) + pre-rendered leader lines
            append("""<w:sdt><w:sdtPr><w:docPartObj><w:docPartGallery w:val="Table of Contents"/><w:docPartUnique/></w:docPartObj></w:sdtPr><w:sdtContent>""")
            append("""<w:p><w:r><w:fldChar w:fldCharType="begin"/></w:r><w:r><w:instrText xml:space="preserve"> TOC \o "1-1" \h \z \u </w:instrText></w:r><w:r><w:fldChar w:fldCharType="separate"/></w:r></w:p>""")
            layout.tocEntries.forEach { entry ->
                append("""<w:p><w:pPr><w:pStyle w:val="TOC1"/><w:tabs><w:tab w:val="right" w:leader="dot" w:pos="9360"/></w:tabs><w:spacing w:before="80" w:after="80"/></w:pPr>""")
                append("""<w:hyperlink w:anchor="${entry.anchor.escapeXml()}" w:history="1">""")
                appendRun(entry.title, bold = true, sizeHalfPt = 22, color = "2F4222")
                append("""<w:r><w:tab/></w:r>""")
                appendRun(entry.startPage.toString(), bold = true, sizeHalfPt = 22, color = "4F6B3A")
                append("</w:hyperlink></w:p>")
            }
            append("""<w:p><w:r><w:fldChar w:fldCharType="end"/></w:r></w:p>""")
            append("</w:sdtContent></w:sdt>")
            appendPageBreak()
        }

        // 3. RECIPE CHAPTERS
        layout.chapters.forEachIndexed { cIdx, (chapter, chapterRecipes) ->
            if (cIdx > 0) appendPageBreak()
            val chapAnchor = layout.chapterAnchors[chapter] ?: "chap_$cIdx"
            append("""<w:p><w:pPr><w:pStyle w:val="Heading1"/><w:keepNext/></w:pPr>""")
            appendBookmarkWrapped(chapAnchor, buildRunXml(chapter))
            append("</w:p>")

            chapterRecipes.forEachIndexed { rIdx, recipe ->
                if (rIdx > 0) {
                    appendParagraph(spacingBefore = 180, spacingAfter = 180, bottomBorderColor = "D8DFCF") { }
                }
                val rAnchor = layout.recipeAnchors[recipe.id] ?: "rec_${cIdx}_${rIdx}"
                val favPrefix = if (recipe.isFavorite) "★ " else ""
                append("""<w:p><w:pPr><w:pStyle w:val="Heading2"/><w:keepNext/></w:pPr>""")
                appendBookmarkWrapped(rAnchor, buildRunXml("$favPrefix${recipe.title}"))
                append("</w:p>")

                val metaParts = buildList {
                    if (recipe.cuisine.isNotBlank()) add(recipe.cuisine)
                    add("${recipe.servings} servings")
                    if (recipe.prepTimeMinutes > 0) add("Prep ${recipe.prepTimeMinutes} min")
                    if (recipe.cookTimeMinutes > 0) add("Cook ${recipe.cookTimeMinutes} min")
                    if (recipe.rating in 1..5) add("Rating: ${"★".repeat(recipe.rating)}")
                    recipe.pageNumber?.let { add("Source p. $it") }
                    if (recipe.tags.isNotEmpty()) add(recipe.tags.joinToString(", ") { "#$it" })
                }
                appendParagraph(spacingBefore = 0, spacingAfter = 140) {
                    appendRun(metaParts.joinToString("  •  "), sizeHalfPt = 19, color = "555555")
                }

                // Approximate Nutrition Table
                if (options.includeNutrition) {
                    val nutrition = recipe.nutritionValues()
                    if (nutrition.isNotEmpty()) {
                        val est = recipe.estimatedNutrition
                        val estLabel = if (est.isNotEmpty()) " (≈ estimated)" else ""
                        appendParagraph(spacingBefore = 100, spacingAfter = 80, style = "Heading3", keepNext = true) {
                            appendRun("Approximate Nutrition Per Serving$estLabel")
                        }
                        appendNutritionTable(
                            calories = "${est.nutritionAmount("calories", nutrition["calories"])} kcal",
                            protein = "${est.nutritionAmount("protein", nutrition["protein"])} g",
                            carbs = "${est.nutritionAmount("carbs", nutrition["carbs"])} g",
                            fat = "${est.nutritionAmount("fat", nutrition["fat"])} g",
                            fiber = "${est.nutritionAmount("fiber", nutrition["fiber"])} g"
                        )
                    }
                }

                // Ingredients (bulleted)
                if (recipe.ingredients.isNotEmpty()) {
                    appendParagraph(spacingBefore = 140, spacingAfter = 60, style = "Heading3", keepNext = true) {
                        appendRun("Ingredients")
                    }
                    recipe.ingredients.forEach { ing ->
                        appendListParagraph(numId = 1, text = ing)
                    }
                }

                // Instructions (numbered)
                if (recipe.steps.isNotEmpty()) {
                    appendParagraph(spacingBefore = 140, spacingAfter = 60, style = "Heading3", keepNext = true) {
                        appendRun("Instructions")
                    }
                    recipe.steps.forEachIndexed { idx, step ->
                        appendParagraph(spacingBefore = 40, spacingAfter = 60) {
                            appendRun("${idx + 1}. ", bold = true, color = "4F6B3A")
                            appendRun(step)
                        }
                    }
                }

                // Tips & Tricks Callout
                if (options.includeTipsAndNotes && recipe.tips.isNotBlank()) {
                    appendCalloutBox(
                        heading = "Tips & Tricks",
                        body = recipe.tips,
                        fillHex = "FAF6EE",
                        borderHex = "C97A4B",
                        headingColor = "9C5227"
                    )
                }

                // Recipe Notes
                if (options.includeTipsAndNotes && recipe.note.isNotBlank()) {
                    appendParagraph(spacingBefore = 100, spacingAfter = 100) {
                        appendRun("Notes: ", bold = true, color = "444444")
                        appendRun(recipe.note, color = "444444")
                    }
                }
            }
        }

        // 4. NOTES & TIPS PAGES AT THE VERY END
        if (options.includeTipsAndNotes && layout.notesBySection.isNotEmpty()) {
            if (layout.chapters.isNotEmpty()) appendPageBreak()
            append("""<w:p><w:pPr><w:pStyle w:val="Heading1"/><w:keepNext/></w:pPr>""")
            appendBookmarkWrapped("sec_notes", buildRunXml("Notes & Tips"))
            append("</w:p>")

            layout.notesBySection.forEach { (section, secNotes) ->
                appendParagraph(spacingBefore = 200, spacingAfter = 100, style = "Heading2", keepNext = true) {
                    appendRun(section)
                }
                secNotes.forEach { note ->
                    val meta = listOfNotNull(
                        note.pageNumber?.let { "Source p. $it" },
                        if (note.isPinned) "Pinned" else null,
                        note.tags.takeIf { it.isNotEmpty() }?.joinToString(" ") { "#$it" }
                    ).joinToString("  •  ")
                    val fullBody = if (meta.isNotBlank()) "$meta\n\n${note.content}" else note.content
                    appendCalloutBox(
                        heading = note.title,
                        body = fullBody,
                        fillHex = "F4F7F1",
                        borderHex = "4F6B3A",
                        headingColor = "2F4222"
                    )
                }
            }
        }

        // 5. RECIPE INDEX AT THE VERY END (sorted by chapter, then alphabetical)
        if (options.includeIndex && layout.indexEntries.isNotEmpty()) {
            if (layout.chapters.isNotEmpty() || layout.notesBySection.isNotEmpty()) appendPageBreak()
            append("""<w:p><w:pPr><w:pStyle w:val="Heading1"/><w:keepNext/></w:pPr>""")
            appendBookmarkWrapped("sec_index", buildRunXml("Recipe Index"))
            append("</w:p>")

            var currentChapter: String? = null
            layout.indexEntries.forEach { entry ->
                if (entry.chapter != currentChapter) {
                    currentChapter = entry.chapter
                    appendParagraph(spacingBefore = 180, spacingAfter = 60, style = "Heading2", keepNext = true) {
                        appendRun(entry.chapter)
                    }
                }
                append("""<w:p><w:pPr><w:tabs><w:tab w:val="right" w:leader="dot" w:pos="9360"/></w:tabs><w:spacing w:before="40" w:after="40"/><w:ind w:left="240"/></w:pPr>""")
                append("""<w:hyperlink w:anchor="${entry.anchor.escapeXml()}" w:history="1">""")
                appendRun(entry.title, sizeHalfPt = 21, color = "222222")
                append("""<w:r><w:tab/></w:r>""")
                appendRun("p. ${entry.startPage}", sizeHalfPt = 20, color = "4F6B3A")
                append("</w:hyperlink></w:p>")
            }
        }

        // Section properties (US Letter, 1" margins, page footer)
        append("""<w:sectPr><w:footerReference w:type="default" r:id="rId3"/><w:pgSz w:w="12240" w:h="15840"/><w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440" w:header="720" w:footer="720" w:gutter="0"/></w:sectPr>""")
        append("</w:body></w:document>")
    }
}

private fun StringBuilder.appendPageBreak() {
    append("""<w:p><w:r><w:br w:type="page"/></w:r></w:p>""")
}

private fun StringBuilder.appendParagraph(
    spacingBefore: Int = 0,
    spacingAfter: Int = 100,
    align: String? = null,
    style: String? = null,
    keepNext: Boolean = false,
    bottomBorderColor: String? = null,
    content: StringBuilder.() -> Unit
) {
    append("<w:p><w:pPr>")
    if (style != null) append("""<w:pStyle w:val="$style"/>""")
    if (keepNext) append("<w:keepNext/>")
    if (bottomBorderColor != null) {
        append("""<w:pBdr><w:bottom w:val="single" w:sz="6" w:space="4" w:color="$bottomBorderColor"/></w:pBdr>""")
    }
    append("""<w:spacing w:before="$spacingBefore" w:after="$spacingAfter"/>""")
    if (align != null) append("""<w:jc w:val="$align"/>""")
    append("</w:pPr>")
    content()
    append("</w:p>")
}

private fun StringBuilder.appendListParagraph(numId: Int, text: String) {
    append("""<w:p><w:pPr><w:numPr><w:ilvl w:val="0"/><w:numId w:val="$numId"/></w:numPr><w:spacing w:before="20" w:after="40"/></w:pPr>""")
    appendRun(text)
    append("</w:p>")
}

private fun StringBuilder.appendCalloutBox(
    heading: String,
    body: String,
    fillHex: String,
    borderHex: String,
    headingColor: String
) {
    val lines = body.lines()
    append("""<w:p><w:pPr><w:pBdr><w:left w:val="single" w:sz="24" w:space="10" w:color="$borderHex"/></w:pBdr><w:shd w:val="clear" w:color="auto" w:fill="$fillHex"/><w:ind w:left="160" w:right="160"/><w:spacing w:before="140" w:after="140"/></w:pPr>""")
    appendRun(heading, bold = true, sizeHalfPt = 22, color = headingColor)
    lines.forEach { line ->
        append("<w:r><w:br/></w:r>")
        if (line.isNotEmpty()) appendRun(line, sizeHalfPt = 21, color = "222222")
    }
    append("</w:p>")
}

private fun StringBuilder.appendNutritionTable(
    calories: String,
    protein: String,
    carbs: String,
    fat: String,
    fiber: String
) {
    append("""<w:tbl><w:tblPr><w:tblW w:w="9360" w:type="dxa"/><w:tblBorders>""")
    listOf("top", "left", "bottom", "right", "insideH", "insideV").forEach { side ->
        append("""<w:$side w:val="single" w:sz="4" w:space="0" w:color="D5DCCD"/>""")
    }
    append("</w:tblBorders></w:tblPr>")
    append("<w:tblGrid>")
    repeat(5) { append("""<w:gridCol w:w="1872"/>""") }
    append("</w:tblGrid>")

    // Header row
    append("<w:tr>")
    listOf("Calories", "Protein", "Carbs", "Fat", "Fiber").forEach { header ->
        append("""<w:tc><w:tcPr><w:tcW w:w="1872" w:type="dxa"/><w:shd w:val="clear" w:color="auto" w:fill="F1F5EC"/></w:tcPr>""")
        appendParagraph(spacingBefore = 40, spacingAfter = 40, align = "center") {
            appendRun(header, bold = true, sizeHalfPt = 19, color = "2F4222")
        }
        append("</w:tc>")
    }
    append("</w:tr>")

    // Value row
    append("<w:tr>")
    listOf(calories, protein, carbs, fat, fiber).forEach { value ->
        append("""<w:tc><w:tcPr><w:tcW w:w="1872" w:type="dxa"/></w:tcPr>""")
        appendParagraph(spacingBefore = 40, spacingAfter = 40, align = "center") {
            appendRun(value, sizeHalfPt = 20, color = "222222")
        }
        append("</w:tc>")
    }
    append("</w:tr></w:tbl>")
}

private fun StringBuilder.appendRun(
    text: String,
    bold: Boolean = false,
    italic: Boolean = false,
    sizeHalfPt: Int? = null,
    color: String? = null
) {
    append(buildRunXml(text, bold, italic, sizeHalfPt, color))
}

private fun buildRunXml(
    text: String,
    bold: Boolean = false,
    italic: Boolean = false,
    sizeHalfPt: Int? = null,
    color: String? = null
): String = buildString {
    append("<w:r>")
    if (bold || italic || sizeHalfPt != null || color != null) {
        append("<w:rPr>")
        if (bold) append("<w:b/>")
        if (italic) append("<w:i/>")
        if (color != null) append("""<w:color w:val="$color"/>""")
        if (sizeHalfPt != null) append("""<w:sz w:val="$sizeHalfPt"/><w:szCs w:val="$sizeHalfPt"/>""")
        append("</w:rPr>")
    }
    append("""<w:t xml:space="preserve">${text.escapeXml()}</w:t>""")
    append("</w:r>")
}

private fun String.escapeXml(): String =
    replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

internal const val DOCX_MIME_TYPE = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"

internal fun shareBookDocxToGoogleDocs(context: Context, docxBytes: ByteArray, fileName: String) {
    val dir = File(context.cacheDir, "book-exports").apply { mkdirs() }
    val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "recipe-book.docx" }
    val file = File(dir, if (safeName.endsWith(".docx", true)) safeName else "$safeName.docx")
    file.writeBytes(docxBytes)
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.recipe-photos", file)

    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, DOCX_MIME_TYPE)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val docsViewer = Intent(viewIntent).setPackage("com.google.android.apps.docs.editors.docs")
    if (docsViewer.resolveActivity(context.packageManager) != null) {
        context.startActivity(docsViewer)
        return
    }
    if (viewIntent.resolveActivity(context.packageManager) != null) {
        context.startActivity(Intent.createChooser(viewIntent, "Open in Google Docs"))
        return
    }
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = DOCX_MIME_TYPE
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, fileName.removeSuffix(".docx"))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(sendIntent, "Share to Google Docs / Drive"))
}

private const val CONTENT_TYPES_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
  <Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
  <Override PartName="/word/numbering.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.numbering+xml"/>
  <Override PartName="/word/footer1.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.footer+xml"/>
</Types>"""

private const val ROOT_RELS_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""

private const val DOCUMENT_RELS_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/numbering" Target="numbering.xml"/>
  <Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/footer" Target="footer1.xml"/>
</Relationships>"""

private const val STYLES_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:docDefaults>
    <w:rPrDefault><w:rPr>
      <w:rFonts w:ascii="Georgia" w:hAnsi="Georgia" w:cs="Georgia"/>
      <w:color w:val="222222"/>
      <w:sz w:val="22"/><w:szCs w:val="22"/>
    </w:rPr></w:rPrDefault>
    <w:pPrDefault><w:pPr>
      <w:spacing w:line="276" w:lineRule="auto"/>
    </w:pPr></w:pPrDefault>
  </w:docDefaults>
  <w:style w:type="paragraph" w:default="1" w:styleId="Normal">
    <w:name w:val="Normal"/>
  </w:style>
  <w:style w:type="paragraph" w:styleId="Title">
    <w:name w:val="Title"/>
    <w:basedOn w:val="Normal"/>
    <w:rPr><w:b/><w:color w:val="2F4222"/><w:sz w:val="56"/><w:szCs w:val="56"/></w:rPr>
  </w:style>
  <w:style w:type="paragraph" w:styleId="Subtitle">
    <w:name w:val="Subtitle"/>
    <w:basedOn w:val="Normal"/>
    <w:rPr><w:i/><w:color w:val="555555"/><w:sz w:val="28"/><w:szCs w:val="28"/></w:rPr>
  </w:style>
  <w:style w:type="paragraph" w:styleId="Heading1">
    <w:name w:val="heading 1"/>
    <w:basedOn w:val="Normal"/>
    <w:next w:val="Normal"/>
    <w:pPr><w:keepNext/><w:pBdr><w:bottom w:val="single" w:sz="12" w:space="4" w:color="C5D1B8"/></w:pBdr><w:spacing w:before="200" w:after="160"/><w:outlineLvl w:val="0"/></w:pPr>
    <w:rPr><w:b/><w:color w:val="2F4222"/><w:sz w:val="40"/><w:szCs w:val="40"/></w:rPr>
  </w:style>
  <w:style w:type="paragraph" w:styleId="Heading2">
    <w:name w:val="heading 2"/>
    <w:basedOn w:val="Normal"/>
    <w:next w:val="Normal"/>
    <w:pPr><w:keepNext/><w:spacing w:before="200" w:after="80"/><w:outlineLvl w:val="1"/></w:pPr>
    <w:rPr><w:b/><w:color w:val="3D2B1F"/><w:sz w:val="30"/><w:szCs w:val="30"/></w:rPr>
  </w:style>
  <w:style w:type="paragraph" w:styleId="Heading3">
    <w:name w:val="heading 3"/>
    <w:basedOn w:val="Normal"/>
    <w:next w:val="Normal"/>
    <w:pPr><w:keepNext/><w:spacing w:before="140" w:after="60"/><w:outlineLvl w:val="2"/></w:pPr>
    <w:rPr><w:rFonts w:ascii="Arial" w:hAnsi="Arial"/><w:b/><w:caps/><w:color w:val="4F6B3A"/><w:sz w:val="21"/><w:szCs w:val="21"/></w:rPr>
  </w:style>
  <w:style w:type="paragraph" w:styleId="TOC1">
    <w:name w:val="toc 1"/>
    <w:basedOn w:val="Normal"/>
  </w:style>
</w:styles>"""

private const val NUMBERING_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:numbering xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:abstractNum w:abstractNumId="1">
    <w:lvl w:ilvl="0">
      <w:start w:val="1"/>
      <w:numFmt w:val="bullet"/>
      <w:lvlText w:val="•"/>
      <w:lvlJc w:val="left"/>
      <w:pPr><w:ind w:left="540" w:hanging="260"/></w:pPr>
    </w:lvl>
  </w:abstractNum>
  <w:num w:numId="1"><w:abstractNumId w:val="1"/></w:num>
</w:numbering>"""

private const val FOOTER_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:ftr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:p>
    <w:pPr><w:jc w:val="center"/></w:pPr>
    <w:r><w:rPr><w:color w:val="777777"/><w:sz w:val="18"/></w:rPr><w:t xml:space="preserve">Page </w:t></w:r>
    <w:r><w:fldChar w:fldCharType="begin"/></w:r>
    <w:r><w:instrText xml:space="preserve"> PAGE </w:instrText></w:r>
    <w:r><w:fldChar w:fldCharType="separate"/></w:r>
    <w:r><w:rPr><w:color w:val="777777"/><w:sz w:val="18"/></w:rPr><w:t>1</w:t></w:r>
    <w:r><w:fldChar w:fldCharType="end"/></w:r>
    <w:r><w:rPr><w:color w:val="777777"/><w:sz w:val="18"/></w:rPr><w:t xml:space="preserve"> of </w:t></w:r>
    <w:r><w:fldChar w:fldCharType="begin"/></w:r>
    <w:r><w:instrText xml:space="preserve"> NUMPAGES </w:instrText></w:r>
    <w:r><w:fldChar w:fldCharType="separate"/></w:r>
    <w:r><w:rPr><w:color w:val="777777"/><w:sz w:val="18"/></w:rPr><w:t>1</w:t></w:r>
    <w:r><w:fldChar w:fldCharType="end"/></w:r>
  </w:p>
</w:ftr>"""
