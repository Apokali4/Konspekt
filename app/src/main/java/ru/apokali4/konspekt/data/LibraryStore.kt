package ru.apokali4.konspekt.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class Material(
    val id: String, val filename: String, val title: String, val course: String,
    val questions: List<StudyEntry>, val practice: List<StudyEntry>, val glossary: Map<String, String>,
    val sourceText: String
)

data class StudyEntry(val id: String, val number: String, val question: String, val answer: String, val recipe: String = "")

class LibraryStore(context: Context) : SQLiteOpenHelper(context, "library.sqlite3", null, 1) {
    private val app = context.applicationContext

    init {
        ensureBundledPharmacology()
    }

    @Synchronized
    private fun ensureBundledPharmacology() {
        val db = writableDatabase
        db.rawQuery("SELECT 1 FROM materials WHERE id = ?", arrayOf("bundled-pharmacology")).use {
            if (it.moveToFirst()) return
        }
        val content = app.assets.open("pharmacology.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        val json = JSONObject(content)
        val questions = json.optJSONArray("questions")
            ?: error("Встроенная база фармакологии повреждена: нет массива questions")
        require(questions.length() == 70) {
            "Встроенная база фармакологии должна содержать 70 вопросов, найдено: ${questions.length()}"
        }
        for (i in 0 until questions.length()) {
            val item = questions.getJSONObject(i)
            require(item.optString("q").isNotBlank() && item.optString("a").isNotBlank()) {
                "Вопрос фармакологии №${item.optString("n", (i + 1).toString())} не содержит вопрос или ответ"
            }
        }
        db.execSQL(
            "INSERT OR IGNORE INTO materials(id,filename,title,course,created_at,content_json,source_text) VALUES(?,?,?,?,?,?,?)",
            arrayOf("bundled-pharmacology", "pharmacology.json", "Фармакология", "Фармакология",
                java.time.Instant.now().toString(), content, "Встроенный учебный материал")
        )
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS materials (id TEXT PRIMARY KEY, filename TEXT NOT NULL, title TEXT NOT NULL, course TEXT NOT NULL, created_at TEXT NOT NULL, content_json TEXT NOT NULL, source_text TEXT NOT NULL, source_blob BLOB)")
        db.execSQL("CREATE TABLE IF NOT EXISTS study_sessions (id TEXT PRIMARY KEY, material_id TEXT NOT NULL, mode TEXT NOT NULL, total INTEGER NOT NULL, correct INTEGER NOT NULL, duration_seconds INTEGER NOT NULL, answers_json TEXT NOT NULL, completed_at TEXT NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS practice_progress (material_id TEXT NOT NULL, task_id TEXT NOT NULL, completed INTEGER NOT NULL, updated_at TEXT NOT NULL, PRIMARY KEY(material_id, task_id))")
        db.execSQL("CREATE TABLE IF NOT EXISTS card_reviews (material_id TEXT NOT NULL, card_id TEXT NOT NULL, known_count INTEGER NOT NULL DEFAULT 0, again_count INTEGER NOT NULL DEFAULT 0, last_rating TEXT NOT NULL, updated_at TEXT NOT NULL, PRIMARY KEY(material_id, card_id))")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    @Synchronized
    fun importDatabase(uri: Uri): Int {
        val temp = File(app.cacheDir, "library-import-${UUID.randomUUID()}.sqlite3")
        app.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Не удалось открыть файл базы" }
            FileOutputStream(temp).use { output -> input.copyTo(output) }
        }
        try {
            validateLegacyDatabase(temp)
            close()
            val target = app.getDatabasePath("library.sqlite3")
            target.parentFile?.mkdirs()
            val backup = File(target.parentFile, "library.sqlite3.backup")
            val wal = File(target.path + "-wal")
            val shm = File(target.path + "-shm")
            if (target.exists()) target.copyTo(backup, overwrite = true)
            wal.delete()
            shm.delete()
            if (target.exists() && !target.delete()) error("Не удалось подготовить замену базы")
            if (!temp.renameTo(target)) {
                if (backup.exists()) backup.copyTo(target, overwrite = true)
                error("Не удалось заменить локальную базу")
            }
            backup.delete()
            ensureBundledPharmacology()
            return all().size
        } finally {
            temp.delete()
        }
    }

    private fun validateLegacyDatabase(file: File) {
        val check = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        try {
            val columns = mutableSetOf<String>()
            check.rawQuery("PRAGMA table_info(materials)", null).use { cursor ->
                while (cursor.moveToNext()) columns += cursor.getString(cursor.getColumnIndexOrThrow("name"))
            }
            val required = setOf("id", "filename", "title", "course", "created_at", "content_json", "source_text")
            require(columns.containsAll(required)) {
                "Схема базы не подходит. Не хватает столбцов: ${(required - columns).joinToString()}"
            }
            check.rawQuery("SELECT content_json FROM materials", null).use { cursor ->
                while (cursor.moveToNext()) JSONObject(cursor.getString(0))
            }
        } finally {
            check.close()
        }
    }

    @Synchronized
    fun all(): List<Material> {
        val result = mutableListOf<Material>()
        readableDatabase.rawQuery("SELECT id, filename, title, course, content_json, source_text FROM materials ORDER BY created_at DESC", null).use { cursor ->
            while (cursor.moveToNext()) {
                val json = JSONObject(cursor.getString(4))
                fun entries(key: String) = buildList {
                    val array = json.optJSONArray(key) ?: return@buildList
                    for (i in 0 until array.length()) {
                        val item = array.optJSONObject(i) ?: continue
                        val number = item.optString("n", (i + 1).toString())
                        add(StudyEntry("${key}_$number", number, item.optString("q"), item.optString("a"), item.optString("rx")))
                    }
                }
                val glossaryJson = json.optJSONObject("glossary") ?: JSONObject()
                val glossary = buildMap {
                    val keys = glossaryJson.keys()
                    while (keys.hasNext()) { val key = keys.next(); put(key, glossaryJson.optString(key)) }
                }
                result += Material(cursor.getString(0), cursor.getString(1), cursor.getString(2), cursor.getString(3),
                    entries("questions"), entries("practice"), glossary, cursor.getString(5))
            }
        }
        return result
    }

    fun saveSession(materialId: String, mode: String, total: Int, correct: Int) {
        val id = UUID.randomUUID().toString()
        writableDatabase.execSQL("INSERT INTO study_sessions VALUES(?,?,?,?,?,?,?,?)",
            arrayOf<Any?>(id, materialId, mode, total, correct.coerceIn(0, total), 0, "[]", java.time.Instant.now().toString()))
    }
}
