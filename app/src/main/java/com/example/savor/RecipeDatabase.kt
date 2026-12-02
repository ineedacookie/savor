package com.example.savor

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.content.ContentValues
import android.util.AtomicFile
import org.json.JSONArray

class RecipeDatabase(context: Context) : SQLiteOpenHelper(context, "savor.db", null, 3) {
    private val filesDir = context.filesDir

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE recipes (
            id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, cuisine TEXT NOT NULL,
            servings INTEGER NOT NULL, ingredients TEXT NOT NULL, steps TEXT NOT NULL,
            calories INTEGER NOT NULL, protein INTEGER NOT NULL, carbs INTEGER NOT NULL,
            fat INTEGER NOT NULL, fiber INTEGER NOT NULL, rating INTEGER NOT NULL DEFAULT 0,
            note TEXT NOT NULL DEFAULT '', estimated_nutrition TEXT NOT NULL DEFAULT '[]',
            reported_zero_nutrition TEXT NOT NULL DEFAULT '[]')""")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE recipes ADD COLUMN estimated_nutrition TEXT NOT NULL DEFAULT '[]'")
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE recipes ADD COLUMN reported_zero_nutrition TEXT NOT NULL DEFAULT '[]'")
        }
    }

    @Synchronized fun save(recipe: Recipe): Long = writableDatabase.let { db ->
        if (recipe.id > 0) {
            db.update("recipes", values(recipe), "id=?", arrayOf(recipe.id.toString()))
            recipe.id
        } else insert(db, recipe)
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
                    val id = db.insertOrThrow("recipes", null, values(recipe))
                    titles += recipe.title
                    added += recipe.copy(id = id)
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
    }

    @Synchronized fun all(): List<Recipe> = readableDatabase.rawQuery("SELECT * FROM recipes ORDER BY title", null).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(Recipe(
                id = cursor.getLong(0), title = cursor.getString(1), cuisine = cursor.getString(2), servings = cursor.getInt(3),
                ingredients = JSONArray(cursor.getString(4)).toStrings(), steps = JSONArray(cursor.getString(5)).toStrings(),
                calories = cursor.getInt(6), protein = cursor.getInt(7), carbs = cursor.getInt(8), fat = cursor.getInt(9),
                fiber = cursor.getInt(10), rating = cursor.getInt(11), note = cursor.getString(12),
                estimatedNutrition = JSONArray(cursor.getString(13)).toStrings().toSet(),
                reportedZeroNutrition = JSONArray(cursor.getString(14)).toStrings().toSet()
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
}
