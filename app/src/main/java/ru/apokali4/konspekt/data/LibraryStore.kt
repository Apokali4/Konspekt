package ru.apokali4.konspekt.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipFile

 data class Material(
    val id: String, val filename: String, val title: String, val course: String,
    val questions: List<StudyEntry>, val practice: List<StudyEntry>, val glossary: Map<String, String>,
    val sourceText: String
)

data class StudyEntry(val id: String, val number: String, val question: String, val answer: String, val recipe: String = "")

class LibraryStore(context: Context) : SQLiteOpenHelper(context, "library.sqlite3", null, 1) {
    private val app = context.applicationContext
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS materials (id TEXT PRIMARY KEY, filename TEXT NOT NULL, title TEXT NOT NULL, course TEXT NOT NULL, created_at TEXT NOT NULL, content_json TEXT NOT NULL, source_text TEXT NOT NULL, source_blob BLOB)")
        db.execSQL("CREATE TABLE IF NOT EXISTS study_sessions (id TEXT PRIMARY KEY, material_id TEXT NOT NULL, mode TEXT NOT NULL, total INTEGER NOT NULL, correct INTEGER NOT NULL, duration_seconds INTEGER NOT NULL, answers_json TEXT NOT NULL, completed_at TEXT NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS practice_progress (material_id TEXT NOT NULL, task_id TEXT NOT NULL, completed INTEGER NOT NULL, updated_at TEXT NOT NULL, PRIMARY KEY(material_id, task_id))")
        db.execSQL("CREATE TABLE IF NOT EXISTS card_reviews (material_id TEXT NOT NULL, card_id TEXT NOT NULL, known_count INTEGER NOT NULL DEFAULT 0, again_count INTEGER NOT NULL DEFAULT 0, last_rating TEXT NOT NULL, updated_at TEXT NOT NULL, PRIMARY KEY(material_id, card_id))")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    @Synchronized fun importDatabase(uri: Uri): Int {
        val temp = File(app.cacheDir, "library-import.sqlite3")
        app.contentResolver.openInputStream(uri).use { input -> requireNotNull(input) { "Не удалось открыть файл базы" }; FileOutputStream(temp).use { output -> input.copyTo(output) } }
        val check = SQLiteDatabase.openDatabase(temp.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        try {
            require(check.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name='materials'", null).use { it.moveToFirst() }) { "Это не база Конспекта: таблица materials не найдена" }
        } finally { check.close() }
        close()
        val target = app.getDatabasePath("library.sqlite3")
        target.parentFile?.mkdirs()
        temp.copyTo(target, overwrite = true)
        temp.delete()
        return all().size
    }

    @Synchronized fun all(): List<Material> {
        val db = readableDatabase
        val result = mutableListOf<Material>()
        db.rawQuery("SELECT id, filename, title, course, content_json, source_text FROM materials ORDER BY created_at DESC", null).use { c ->
            while (c.moveToNext()) {
                val json = JSONObject(c.getString(4))
                fun entries(key: String) = buildList {
                    val a = json.optJSONArray(key) ?: return@buildList
                    for (i in 0 until a.length()) {
                        val o = a.optJSONObject(i) ?: continue
                        add(StudyEntry(o.optString("n", (i + 1).toString()), o.optString("n", (i + 1).toString()), o.optString("q"), o.optString("a"), o.optString("rx")))
                    }
                }
                val glossaryJson = json.optJSONObject("glossary") ?: JSONObject()
                val glossary = buildMap { val keys = glossaryJson.keys(); while (keys.hasNext()) { val k = keys.next(); put(k, glossaryJson.optString(k)) } }
                result += Material(c.getString(0), c.getString(1), c.getString(2), c.getString(3), entries("questions"), entries("practice"), glossary, c.getString(5))
            }
        }
        return result
    }

    fun saveSession(materialId: String, mode: String, total: Int, correct: Int) {
        val id = java.util.UUID.randomUUID().toString()
        writableDatabase.execSQL("INSERT INTO study_sessions VALUES(?,?,?,?,?,?,?,?)", arrayOf<Any?>(id, materialId, mode, total, correct, 0, "[]", java.time.Instant.now().toString()))
    }
}
