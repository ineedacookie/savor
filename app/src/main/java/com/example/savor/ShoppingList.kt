package com.example.savor

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** The complete generated shopping list and its check state, persisted as one settings value. */
data class ShoppingListSnapshot(
    val text: String = "",
    val dates: Set<String> = emptySet(),
    val checkedItemIds: Set<String> = emptySet(),
    val planKey: String? = null,
    val manualItemIds: Set<String> = emptySet(),
    val mealLinks: Map<String, Set<String>> = emptyMap()
) {
    val parts: List<String> = splitUnder500(text)

    fun toJson(): String = JSONObject()
        .put("text", text)
        .put("dates", JSONArray(dates.sorted()))
        .put("checked", JSONArray(checkedItemIds.sorted()))
        .put("planKey", planKey)
        .put("manualItems", JSONArray(manualItemIds.sorted()))
        .put("mealLinks", JSONObject(mealLinks.mapValues { JSONArray(it.value.sorted()) }))
        .toString()

    fun isOutOfDate(meals: List<Meal>): Boolean =
        text.isNotBlank() && dates.isNotEmpty() && planKey != shoppingPlanKey(meals)

    fun editItem(id: String?, text: String?): ShoppingListSnapshot {
        val value = text.orEmpty().cleanShoppingItem()
        val rows = rows().toMutableList()
        val index = rows.indexOfFirst { it.id == id }
        when {
            id == null && value.isNotBlank() -> rows.add(ShoppingRow("Other", value, manual = true))
            index >= 0 && value.isBlank() -> rows.removeAt(index)
            index >= 0 -> {
                val current = rows[index]
                rows[index] = current.copy(text = value,
                    links = current.links.takeIf { value.shoppingMatchKey() == current.text.shoppingMatchKey() }.orEmpty())
            }
        }
        return withRows(rows)
    }

    fun addMissingIngredient(text: String, mealLink: String?): ShoppingListSnapshot {
        val value = text.cleanShoppingItem()
        if (value.isBlank()) return this
        val rows = rows().toMutableList()
        val index = rows.indexOfFirst { it.text.shoppingMatchKey() == value.shoppingMatchKey() }
        val links = setOfNotNull(mealLink)
        if (index < 0) rows.add(ShoppingRow("Other", value, manual = true, links = links))
        else rows[index] = rows[index].copy(manual = true, checked = false, links = rows[index].links + links)
        return withRows(rows)
    }

    fun rebuild(entries: List<ShoppingEntry>, dates: Set<String>, planKey: String): ShoppingListSnapshot {
        val previous = rows()
        val previousByText = previous.groupBy { it.text.shoppingMatchKey() }
        val rows = entries.groupBy { it.text.shoppingMatchKey() }.map { (key, matches) ->
            val entry = matches.first()
            val existing = previousByText[key].orEmpty()
            val manual = existing.firstOrNull { it.manual }
            ShoppingRow(entry.category, manual?.text ?: entry.text, existing.any { it.checked }, manual != null,
                matches.flatMap { it.mealLinks }.toSet() + manual?.links.orEmpty())
        }
        val generatedKeys = rows.map { it.text.shoppingMatchKey() }.toSet()
        return copy(dates = dates, planKey = planKey).withRows(
            rows + previous.filter { it.manual && it.text.shoppingMatchKey() !in generatedKeys }
        )
    }

    internal fun structuredItems(): List<ShoppingRowSnapshot> = rows().mapNotNull { row ->
        val id = row.id ?: return@mapNotNull null
        ShoppingRowSnapshot(id, row.category, row.text, row.checked, row.manual, row.links)
    }

    internal fun bulkModify(
        addItems: List<Pair<String, String>> = emptyList(),
        editItems: List<Triple<String, String?, String?>> = emptyList(),
        checkIds: Set<String> = emptySet(),
        uncheckIds: Set<String> = emptySet(),
        removeIds: Set<String> = emptySet(),
        clearChecked: Boolean = false,
        clearAll: Boolean = false
    ): ShoppingListSnapshot {
        if (clearAll) return ShoppingListSnapshot()
        val rows = rows().toMutableList()
        if (removeIds.isNotEmpty()) {
            rows.removeAll { row -> row.id != null && row.id in removeIds }
        }
        if (clearChecked) {
            rows.removeAll { it.checked }
        }
        for (i in rows.indices) {
            val row = rows[i]
            val id = row.id ?: continue
            var nextChecked = row.checked
            if (id in checkIds) nextChecked = true
            if (id in uncheckIds) nextChecked = false
            if (nextChecked != row.checked) rows[i] = row.copy(checked = nextChecked)
        }
        for ((id, newText, newCat) in editItems) {
            val idx = rows.indexOfFirst { it.id == id }
            if (idx < 0) continue
            val cleanedText = newText?.cleanShoppingItem()
            if (cleanedText != null && cleanedText.isBlank()) {
                rows.removeAt(idx)
                continue
            }
            val current = rows[idx]
            val cat = newCat?.let(::normalizeShoppingCategory) ?: current.category
            val textVal = cleanedText ?: current.text
            rows[idx] = current.copy(
                category = cat,
                text = textVal,
                links = current.links.takeIf { textVal.shoppingMatchKey() == current.text.shoppingMatchKey() }.orEmpty()
            )
        }
        for ((rawCat, rawText) in addItems) {
            val cleaned = rawText.cleanShoppingItem()
            if (cleaned.isBlank()) continue
            val cat = normalizeShoppingCategory(rawCat)
            val existingIdx = rows.indexOfFirst { it.text.shoppingMatchKey() == cleaned.shoppingMatchKey() }
            if (existingIdx >= 0) {
                rows[existingIdx] = rows[existingIdx].copy(category = cat, checked = false, manual = true)
            } else {
                rows.add(ShoppingRow(cat, cleaned, checked = false, manual = true))
            }
        }
        return withRows(rows)
    }

    private fun rows() = shoppingGroups(text).flatMap { group ->
        group.items.map { item ->
            ShoppingRow(group.name, item.text, item.id in checkedItemIds, item.id in manualItemIds,
                mealLinks[item.id].orEmpty(), item.id)
        }
    }

    private fun withRows(rows: List<ShoppingRow>): ShoppingListSnapshot {
        val groups = rows.groupBy { it.category }.toSortedMap(compareBy { shoppingCategories.indexOf(it) })
        val updatedText = groups.entries.joinToString("\n") { (category, items) ->
            "$category:\n" + items.joinToString("\n") { "- ${it.text}" }
        }
        val paired = shoppingGroups(updatedText).flatMap { it.items }.zip(groups.values.flatten())
        return copy(text = updatedText,
            checkedItemIds = paired.filter { it.second.checked }.map { it.first.id }.toSet(),
            manualItemIds = paired.filter { it.second.manual }.map { it.first.id }.toSet(),
            mealLinks = paired.filter { it.second.links.isNotEmpty() }.associate { it.first.id to it.second.links })
    }

    companion object {
        fun fromJson(json: String): ShoppingListSnapshot {
            val value = JSONObject(json)
            val links = value.optJSONObject("mealLinks") ?: JSONObject()
            return ShoppingListSnapshot(
                text = value.getString("text"),
                dates = value.getJSONArray("dates").toStrings().toSet(),
                checkedItemIds = value.getJSONArray("checked").toStrings().toSet(),
                planKey = value.optString("planKey").takeIf(String::isNotBlank),
                manualItemIds = value.optJSONArray("manualItems").toStrings().toSet(),
                mealLinks = links.keys().asSequence().associateWith { links.optJSONArray(it).toStrings().toSet() }
            )
        }
    }
}

internal data class ShoppingRowSnapshot(
    val id: String,
    val category: String,
    val text: String,
    val checked: Boolean,
    val manual: Boolean,
    val links: Set<String>
)

internal fun normalizeShoppingCategory(raw: String?): String {
    val clean = raw?.trim().orEmpty()
    return shoppingCategories.firstOrNull { it.equals(clean, ignoreCase = true) }
        ?: when (clean.lowercase()) {
            "fruits", "vegetables", "fruit & vegetables", "fruits & vegetables", "veggies", "herbs" -> "Produce"
            "dry goods", "canned", "spices", "grains", "beans", "oils" -> "Pantry"
            "refrigerated", "cheese", "eggs", "milk" -> "Dairy"
            "meat & seafood", "meat and seafood", "poultry", "protein" -> "Meat"
            "bread" -> "Bakery"
            else -> "Other"
        }
}

private data class ShoppingRow(
    val category: String,
    val text: String,
    val checked: Boolean = false,
    val manual: Boolean = false,
    val links: Set<String> = emptySet(),
    val id: String? = null
)

data class ShoppingEntry(val category: String, val text: String, val mealLinks: Set<String>)

val shoppingCategories = listOf("Produce", "Pantry", "Dairy", "Meat", "Frozen", "Bakery", "Other")
fun Meal.shoppingLink() = "$id|$title"
fun String.cleanShoppingItem() = trim().replace(Regex("\\s+"), " ")
private fun String.shoppingMatchKey() = cleanShoppingItem().lowercase()

fun shoppingPlanKey(meals: List<Meal>): String {
    val input = JSONArray(meals.sortedBy { it.id }.map { meal ->
        JSONArray(listOf(meal.id, meal.title, meal.servingCount, JSONArray(meal.ingredients)))
    }).toString()
    return MessageDigest.getInstance("SHA-256").digest(input.toByteArray()).joinToString("") { "%02x".format(it) }
}

data class GroceryItem(val id: String, val text: String)
data class GroceryGroup(val name: String, val items: List<GroceryItem>)

fun shoppingGroups(text: String): List<GroceryGroup> {
    val categories = mapOf(
        "produce" to "Produce", "fruit & vegetables" to "Produce", "fruits & vegetables" to "Produce",
        "pantry" to "Pantry", "dry goods" to "Pantry", "dairy" to "Dairy", "refrigerated" to "Dairy",
        "meat & seafood" to "Meat", "meat and seafood" to "Meat", "meat" to "Meat",
        "other" to "Other", "frozen" to "Frozen", "bakery" to "Bakery"
    )
    val grouped = linkedMapOf<String, MutableList<String>>()
    var currentCategory = "Other"
    text.lineSequence().forEach { rawLine ->
        val trimmed = rawLine.trim()
        val markedItem = trimmed.startsWith("- ") || trimmed.startsWith("• ")
        val line = if (markedItem) trimmed.drop(2).trim() else trimmed.trimStart('-', '•', '*').trim()
        if (line.isBlank()) return@forEach
        val colon = line.indexOf(':')
        val heading = (if (colon >= 0) line.substring(0, colon) else line).trim().lowercase()
        val category = if (markedItem) null else categories[heading]
        if (category != null) {
            currentCategory = category
            val remainder = if (colon >= 0) line.substring(colon + 1).trim() else ""
            if (remainder.isNotBlank()) grouped.getOrPut(currentCategory, ::mutableListOf).add(remainder)
        } else {
            val itemText = if (markedItem) line else line.replace(Regex("^\\d+[.)]\\s+"), "")
            grouped.getOrPut(currentCategory, ::mutableListOf).add(itemText)
        }
    }
    return shoppingCategories.mapNotNull { category ->
        grouped[category]?.takeIf { it.isNotEmpty() }?.let { items ->
            val occurrences = mutableMapOf<String, Int>()
            GroceryGroup(category, items.map { item ->
                val occurrence = occurrences.getOrDefault(item, 0)
                occurrences[item] = occurrence + 1
                GroceryItem("$category|$item|$occurrence", item)
            })
        }
    }
}

private fun splitUnder500(text: String): List<String> {
    val result = mutableListOf<String>()
    var current = StringBuilder()
    text.lineSequence().forEach { line ->
        var remaining = line
        while (remaining.length > 500) {
            if (current.isNotEmpty()) { result += current.toString().trim(); current = StringBuilder() }
            result += remaining.take(500)
            remaining = remaining.drop(500)
        }
        val separatorLength = if (current.isEmpty()) 0 else 1
        if (current.length + remaining.length + separatorLength > 500) {
            result += current.toString().trim(); current = StringBuilder()
        }
        if (current.isNotEmpty()) current.append('\n')
        current.append(remaining)
    }
    if (current.isNotEmpty()) result += current.toString().trim()
    return result.filter(String::isNotBlank)
}
