package com.example.savor

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.content.ContentValues
import android.util.AtomicFile
import org.json.JSONArray

class RecipeDatabase(context: Context) : SQLiteOpenHelper(context, "savor.db", null, 4) {
    private val filesDir = context.filesDir

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE recipes (
            id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, cuisine TEXT NOT NULL,
            servings INTEGER NOT NULL, ingredients TEXT NOT NULL, steps TEXT NOT NULL,
            calories INTEGER NOT NULL, protein INTEGER NOT NULL, carbs INTEGER NOT NULL,
            fat INTEGER NOT NULL, fiber INTEGER NOT NULL, rating INTEGER NOT NULL DEFAULT 0,
            note TEXT NOT NULL DEFAULT '', estimated_nutrition TEXT NOT NULL DEFAULT '[]',
            reported_zero_nutrition TEXT NOT NULL DEFAULT '[]',
            category TEXT NOT NULL DEFAULT '', tags TEXT NOT NULL DEFAULT '[]',
            prep_time INTEGER NOT NULL DEFAULT 0, cook_time INTEGER NOT NULL DEFAULT 0,
            tips TEXT NOT NULL DEFAULT '', page_number INTEGER,
            is_favorite INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL DEFAULT 0)""")
        db.execSQL("""CREATE TABLE book_notes (
            id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL,
            section TEXT NOT NULL DEFAULT 'Tips & Tricks', content TEXT NOT NULL,
            page_number INTEGER, tags TEXT NOT NULL DEFAULT '[]',
            is_pinned INTEGER NOT NULL DEFAULT 0, updated_at INTEGER NOT NULL DEFAULT 0)""")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE recipes ADD COLUMN estimated_nutrition TEXT NOT NULL DEFAULT '[]'")
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE recipes ADD COLUMN reported_zero_nutrition TEXT NOT NULL DEFAULT '[]'")
        }
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE recipes ADD COLUMN category TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE recipes ADD COLUMN tags TEXT NOT NULL DEFAULT '[]'")
            db.execSQL("ALTER TABLE recipes ADD COLUMN prep_time INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE recipes ADD COLUMN cook_time INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE recipes ADD COLUMN tips TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE recipes ADD COLUMN page_number INTEGER")
            db.execSQL("ALTER TABLE recipes ADD COLUMN is_favorite INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE recipes ADD COLUMN created_at INTEGER NOT NULL DEFAULT 0")
            db.execSQL("""CREATE TABLE IF NOT EXISTS book_notes (
                id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL,
                section TEXT NOT NULL DEFAULT 'Tips & Tricks', content TEXT NOT NULL,
                page_number INTEGER, tags TEXT NOT NULL DEFAULT '[]',
                is_pinned INTEGER NOT NULL DEFAULT 0, updated_at INTEGER NOT NULL DEFAULT 0)""")
        }
    }

    @Synchronized fun save(recipe: Recipe): Long = writableDatabase.let { db ->
        val toSave = if (recipe.id <= 0 && recipe.createdAt <= 0L) recipe.copy(createdAt = System.currentTimeMillis()) else recipe
        if (toSave.id > 0) {
            db.update("recipes", values(toSave), "id=?", arrayOf(toSave.id.toString()))
            toSave.id
        } else insert(db, toSave)
    }

    @Synchronized fun saveImported(recipes: List<Recipe>): Pair<List<Recipe>, List<String>> {
        if (recipes.isEmpty()) return emptyList<Recipe>() to emptyList()
        val db = writableDatabase
        val added = mutableListOf<Recipe>()
        val existing = mutableListOf<String>()
        db.beginTransaction()
        try {
            val titles = all().map { it.title }.toMutableList()
            for (recipe in recipes) {
                if (titles.any { it.equals(recipe.title, ignoreCase = true) }) {
                    existing += recipe.title
                } else {
                    val toSave = if (recipe.createdAt <= 0L) recipe.copy(createdAt = System.currentTimeMillis()) else recipe
                    val id = db.insertOrThrow("recipes", null, values(toSave))
                    titles += toSave.title
                    added += toSave.copy(id = id)
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return added to existing
    }

    private fun insert(db: SQLiteDatabase, recipe: Recipe) = db.insert("recipes", null, values(recipe))

    private fun values(recipe: Recipe) = ContentValues().apply {
        put("title", recipe.title); put("cuisine", recipe.cuisine); put("servings", recipe.servings)
        put("ingredients", JSONArray(recipe.ingredients).toString()); put("steps", JSONArray(recipe.steps).toString())
        put("calories", recipe.calories); put("protein", recipe.protein); put("carbs", recipe.carbs)
        put("fat", recipe.fat); put("fiber", recipe.fiber); put("rating", recipe.rating); put("note", recipe.note)
        put("estimated_nutrition", JSONArray(recipe.estimatedNutrition.toList()).toString())
        put("reported_zero_nutrition", JSONArray(recipe.reportedZeroNutrition.toList()).toString())
        put("category", recipe.category)
        put("tags", JSONArray(recipe.tags).toString())
        put("prep_time", recipe.prepTimeMinutes)
        put("cook_time", recipe.cookTimeMinutes)
        put("tips", recipe.tips)
        if (recipe.pageNumber != null) put("page_number", recipe.pageNumber) else putNull("page_number")
        put("is_favorite", if (recipe.isFavorite) 1 else 0)
        put("created_at", recipe.createdAt)
    }

    @Synchronized fun all(): List<Recipe> = readableDatabase.rawQuery("SELECT * FROM recipes ORDER BY title", null).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(Recipe(
                id = cursor.getLong(0), title = cursor.getString(1), cuisine = cursor.getString(2), servings = cursor.getInt(3),
                ingredients = JSONArray(cursor.getString(4)).toStrings(), steps = JSONArray(cursor.getString(5)).toStrings(),
                calories = cursor.getInt(6), protein = cursor.getInt(7), carbs = cursor.getInt(8), fat = cursor.getInt(9),
                fiber = cursor.getInt(10), rating = cursor.getInt(11), note = cursor.getString(12),
                estimatedNutrition = JSONArray(cursor.getString(13)).toStrings().toSet(),
                reportedZeroNutrition = JSONArray(cursor.getString(14)).toStrings().toSet(),
                category = cursor.getString(15),
                tags = JSONArray(cursor.getString(16)).toStrings(),
                prepTimeMinutes = cursor.getInt(17),
                cookTimeMinutes = cursor.getInt(18),
                tips = cursor.getString(19),
                pageNumber = if (cursor.isNull(20)) null else cursor.getInt(20),
                isFavorite = cursor.getInt(21) != 0,
                createdAt = cursor.getLong(22)
            ))
        }
    }

    @Synchronized fun get(id: Long): Recipe? = all().firstOrNull { it.id == id }

    @Synchronized fun savePhoto(id: Long, jpeg: ByteArray) {
        val exists = readableDatabase.query("recipes", arrayOf("id"), "id=?", arrayOf(id.toString()),
            null, null, null).use { it.moveToFirst() }
        if (!exists) return
        val path = recipePhotoFile(filesDir, id)
        path.parentFile?.mkdirs()
        val file = AtomicFile(path)
        val stream = file.startWrite()
        try {
            stream.write(jpeg)
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
    }

    @Synchronized fun delete(id: Long): Boolean {
        val deleted = writableDatabase.delete("recipes", "id=?", arrayOf(id.toString())) > 0
        if (deleted) AtomicFile(recipePhotoFile(filesDir, id)).delete()
        return deleted
    }

    @Synchronized fun allNotes(): List<BookNote> = readableDatabase.rawQuery(
        "SELECT * FROM book_notes ORDER BY is_pinned DESC, COALESCE(page_number, 999999) ASC, title COLLATE NOCASE ASC",
        null
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(BookNote(
                id = cursor.getLong(0),
                title = cursor.getString(1),
                section = cursor.getString(2),
                content = cursor.getString(3),
                pageNumber = if (cursor.isNull(4)) null else cursor.getInt(4),
                tags = JSONArray(cursor.getString(5)).toStrings(),
                isPinned = cursor.getInt(6) != 0,
                updatedAt = cursor.getLong(7)
            ))
        }
    }

    @Synchronized fun getNote(id: Long): BookNote? = allNotes().firstOrNull { it.id == id }

    @Synchronized fun saveNote(note: BookNote): Long = writableDatabase.let { db ->
        val toSave = note.copy(updatedAt = System.currentTimeMillis())
        val cv = ContentValues().apply {
            put("title", toSave.title)
            put("section", toSave.section.ifBlank { "Tips & Tricks" })
            put("content", toSave.content)
            if (toSave.pageNumber != null) put("page_number", toSave.pageNumber) else putNull("page_number")
            put("tags", JSONArray(toSave.tags).toString())
            put("is_pinned", if (toSave.isPinned) 1 else 0)
            put("updated_at", toSave.updatedAt)
        }
        if (toSave.id > 0) {
            db.update("book_notes", cv, "id=?", arrayOf(toSave.id.toString()))
            toSave.id
        } else db.insert("book_notes", null, cv)
    }

    @Synchronized fun deleteNote(id: Long): Boolean =
        writableDatabase.delete("book_notes", "id=?", arrayOf(id.toString())) > 0
}
