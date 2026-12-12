package ru.apokali4.konspekt.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipInputStream
import java.util.zip.GZIPInputStream
import android.util.Base64
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper

internal fun readBundledZipEntryText(zip: ZipInputStream): String = String(zip.readBytes(), Charsets.UTF_8)

internal fun extractBundledDocxEntryText(docxBytes: ByteArray): String {
    ZipInputStream(ByteArrayInputStream(docxBytes)).use { document ->
        while (true) {
            val entry = document.nextEntry ?: break
            if (entry.name == "word/document.xml") {
                return extractBundledDocxText(document.bufferedReader(Charsets.UTF_8).readText())
            }
            document.closeEntry()
        }
    }
    return ""
}

internal fun extractBundledDocxText(documentXml: String): String {
    val paragraphPattern = Regex("<w:p(?:\\s[^>]*)?>(.*?)</w:p>", setOf(RegexOption.DOT_MATCHES_ALL))
    val textPattern = Regex("<w:t(?:\\s[^>]*)?>(.*?)</w:t>", setOf(RegexOption.DOT_MATCHES_ALL))
    return paragraphPattern.findAll(documentXml).mapNotNull { paragraph ->
        val value = buildString {
            textPattern.findAll(paragraph.groupValues[1]).forEach { append(decodeBundledXmlText(it.groupValues[1])) }
            if (paragraph.groupValues[1].contains("<w:tab")) append(" ")
        }.trim()
        value.takeIf { it.isNotBlank() }
    }.joinToString("\n")
}

private fun decodeBundledXmlText(value: String): String =
    value.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&apos;", "'")
        .replace(Regex("&#(\\d+);")) { match -> match.groupValues[1].toIntOrNull()?.toChar()?.toString().orEmpty() }
        .replace(Regex("&#x([0-9a-fA-F]+);")) { match -> match.groupValues[1].toIntOrNull(16)?.toChar()?.toString().orEmpty() }

data class StudyLecture(val id: String, val title: String, val text: String)

data class Material(
    val id: String, val filename: String, val title: String, val course: String,
    val questions: List<StudyEntry>, val practice: List<StudyEntry>, val glossary: Map<String, String>,
    val sourceText: String, val lectures: List<StudyLecture> = emptyList()
)
data class StudyEntry(val id: String, val number: String, val question: String, val answer: String, val recipe: String = "", val illustration: String = "", val options: List<String> = emptyList(), val correctAnswer: String = "", val visualSteps: List<String> = emptyList())

fun studyEntryId(section: String, number: String, index: Int): String {
    require(section.isNotBlank()) { "Section must not be blank" }
    require(index >= 0) { "Entry index must not be negative" }
    return "${section}_${number.ifBlank { "unnumbered" }}_${index}"
}

data class StudySessionRecord(
    val materialId: String,
    val mode: String,
    val total: Int,
    val correct: Int,
    val durationSeconds: Int
)

fun createStudySessionRecord(
    materialId: String,
    mode: String,
    total: Int,
    correct: Int,
    durationSeconds: Int
): StudySessionRecord {
    require(materialId.isNotBlank()) { "Material id must not be blank" }
    require(mode.isNotBlank()) { "Session mode must not be blank" }
    require(total >= 0) { "Total questions must not be negative" }
    require(durationSeconds >= 0) { "Duration must not be negative" }
    return StudySessionRecord(materialId, mode, total, correct.coerceIn(0, total), durationSeconds)
}

internal fun validateBundledPediatricsContent(content: String): JSONObject {
    val json = JSONObject(content)
    require(json.optString("title") == "Сестринское дело в педиатрии") { "Неверное название встроенного курса педиатрии" }
    val practice = json.optJSONArray("practice") ?: error("Во встроенном курсе педиатрии нет массива practice")
    require(practice.length() == 38) { "Курс педиатрии должен содержать 38 тем, найдено: ${practice.length()}" }
    require(json.optString("sourceText").isNotBlank()) { "В курсе педиатрии отсутствует пояснение к материалу" }
    for (i in 0 until practice.length()) {
        val item = practice.getJSONObject(i)
        require(item.optString("n") == (i + 1).toString()) { "Нарушена нумерация темы педиатрии №${i + 1}" }
        require(item.optString("q").isNotBlank() && item.optString("a").isNotBlank()) { "Пустая тема педиатрии №${i + 1}" }
        require(item.optString("illustration") == "pediatrics-%02d.webp".format(i + 1)) {
            "У темы №${i + 1} отсутствует или неверно названа иллюстрация"
        }
        val steps = item.optJSONArray("visualSteps") ?: error("У темы №${i + 1} нет наглядной схемы")
        require(steps.length() >= 3) { "В наглядной схеме темы №${i + 1} меньше трёх этапов" }
        for (step in 0 until steps.length()) require(steps.optString(step).isNotBlank()) { "Пустой этап схемы в теме №${i + 1}" }
    }
    return json
}

class LibraryStore(context: Context) : SQLiteOpenHelper(context, "library.sqlite3", null, 1) {
    companion object {
        private val pharmacologyIllustrations = mapOf(
            "4" to "drugforms-slide-06.webp",
            "5" to "drugforms-slide-07.webp",
            "6" to "drugforms-slide-08.webp",
            "7" to "drugforms-slide-04.webp",
            "8" to "drugforms-slide-09.webp",
            "9" to "drugforms-slide-10.webp",
            "10" to "drugforms-slide-11.webp",
            "11" to "cell-membrane-06.webp",
            "14" to "digestive-system-06.webp",
            "15" to "digestive-system-07.webp",
            "16" to "emergency-equipment-08.webp",
            "18" to "people-09.webp",
            "22" to "blood-immunology-07.webp",
            "23" to "blood-immunology-08.webp",
            "24" to "blood-immunology-09.webp",
            "25" to "blood-immunology-10.webp",
            "26" to "blood-immunology-11.webp",
            "27" to "blood-immunology-12.webp",
            "28" to "blood-immunology-13.webp",
            "29" to "blood-immunology-14.webp",
            "30" to "animals-09.webp",
            "31" to "neural-cells-06.webp",
            "32" to "nervous-system-07.webp",
            "33" to "neural-cells-07.webp",
            "34" to "receptors-channels-14.webp",
            "35" to "people-10.webp",
            "36" to "neural-cells-08.webp",
            "37" to "people-11.webp",
            "38" to "people-12.webp",
            "39" to "people-13.webp",
            "40" to "respiratory-system-06.webp",
            "41" to "respiratory-system-07.webp",
            "42" to "people-14.webp",
            "43" to "digestive-system-08.webp",
            "44" to "digestive-system-09.webp",
            "45" to "digestive-system-10.webp",
            "47" to "receptors-channels-15.webp",
            "48" to "heart-pathophysiology-06.webp",
            "49" to "arteries-pathophysiology-06.webp",
            "50" to "heart-pathophysiology-07.webp",
            "51" to "arteries-atherothrombosis-06.webp",
            "52" to "heart-pathophysiology-08.webp",
            "54" to "veins-06.webp",
            "55" to "veins-07.webp",
            "56" to "blood-immunology-15.webp",
            "57" to "urinary-system-06.webp",
            "58" to "digestive-system-11.webp",
            "59" to "digestive-system-12.webp",
            "60" to "digestive-system-13.webp",
            "61" to "digestive-system-14.webp",
            "62" to "digestive-system-15.webp",
            "63" to "digestive-system-16.webp",
            "64" to "digestive-system-17.webp",
            "65" to "digestive-system-18.webp",
            "66" to "blood-immunology-16.webp",
            "67" to "blood-immunology-17.webp",
            "68" to "blood-immunology-18.webp",
            "69" to "blood-immunology-19.webp",
            "70" to "people-15.webp",
            "71" to "dietetics-06.webp"
        )
    }
    private val app = context.applicationContext

    init {
        ensureBundledPharmacology()
        ensureBundledPharmacologyExam()
        ensureBundledChildrenHealth()
        ensureBundledPediatrics()
        removeBundledPediatricsExamNotes()
    }

    @Synchronized
    private fun ensureBundledPharmacology() {
        val db = writableDatabase
        val content = app.assets.open("pharmacology.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        val json = JSONObject(content)
        val questions = json.optJSONArray("questions")
            ?: error("Встроенная база фармакологии повреждена: нет массива questions")
        val glossary = json.optJSONObject("glossary")
            ?: error("Во встроенном материале отсутствует словарь")
        require(glossary.length() >= 100) {
            "Встроенный словарь неполный: найдено ${glossary.length()} терминов"
        }
        val glossaryKeys = glossary.keys()
        while (glossaryKeys.hasNext()) {
            val term = glossaryKeys.next()
            require(term.isNotBlank() && glossary.optString(term).isNotBlank()) {
                "Пустое определение в словаре: $term"
            }
        }
        require(questions.length() == 70) {
            "Встроенная база фармакологии должна содержать 70 вопросов, найдено: ${questions.length()}"
        }
        val practice = json.optJSONArray("practice")
            ?: error("Во встроенном материале отсутствует массив практических заданий")
        require(practice.length() == 37) {
            "Встроенная база должна содержать 37 практических заданий, найдено: ${practice.length()}"
        }
        for (i in 0 until practice.length()) {
            val item = practice.getJSONObject(i)
            require(item.optString("q").isNotBlank() && item.optString("a").isNotBlank() && item.optString("rx").isNotBlank()) {
                "Практическое задание №${item.optString("n", (i + 1).toString())} не содержит условие, описание или латинский рецепт"
            }
        }
        for (i in 0 until questions.length()) {
            val item = questions.getJSONObject(i)
            require(item.optString("q").isNotBlank() && item.optString("a").isNotBlank()) {
                "Вопрос фармакологии №${item.optString("n", (i + 1).toString())} не содержит вопрос или ответ"
            }
            val options = item.optJSONArray("options")
                ?: error("Вопрос фармакологии №${item.optString("n")} не содержит варианты теста")
            val values = (0 until options.length()).map { options.optString(it).trim() }
            require(values.size == 4 && values.all { it.isNotBlank() } && values.distinct().size == 4 && values.contains(item.optString("correctAnswer"))) {
                "Вопрос фармакологии №${item.optString("n")} должен содержать 4 разных варианта и один правильный"
            }
        }
        db.execSQL(
            "INSERT OR IGNORE INTO materials(id,filename,title,course,created_at,content_json,source_text) VALUES(?,?,?,?,?,?,?)",
            arrayOf("bundled-pharmacology", "pharmacology.json", "Фармакология", "Фармакология",
                java.time.Instant.now().toString(), content, "Встроенный учебный материал")
        )
        // Refresh the bundled course payload on existing installs as well.
        // Study progress is stored in separate tables and remains untouched.
        db.execSQL(
            "UPDATE materials SET content_json = ? WHERE id = ?",
            arrayOf(content, "bundled-pharmacology")
        )
    }

    @Synchronized
    private fun ensureBundledPharmacologyExam() {
        val content = app.assets.open("pharmacology_exam.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        val json = JSONObject(content)
        require(json.optString("courseId") == "bundled-pharmacology-exam") {
            "Неверный идентификатор нового курса фармакологии"
        }
        val questions = json.optJSONArray("questions")
            ?: error("В новом курсе фармакологии отсутствует массив questions")
        val lectures = json.optJSONArray("lectures")
            ?: error("В новом курсе фармакологии отсутствует массив lectures")
        require(questions.length() == 812) {
            "Новый курс фармакологии должен содержать 812 вопросов, найдено: ${questions.length()}"
        }
        require(lectures.length() == 70) {
            "Новый курс фармакологии должен содержать 70 тематических конспектов, найдено: ${lectures.length()}"
        }
        for (i in 0 until lectures.length()) {
            val item = lectures.getJSONObject(i)
            require(item.optString("title").isNotBlank() && item.optString("text").isNotBlank()) {
                "Пустая тема конспекта фармакологии №${i + 1}"
            }
        }
        for (i in 0 until questions.length()) {
            val item = questions.getJSONObject(i)
            val options = item.optJSONArray("options")
                ?: error("У вопроса фармакологии №${i + 1} отсутствуют варианты ответа")
            val values = (0 until options.length()).map { options.optString(it).trim() }
            val correct = item.optString("correctAnswer").trim()
            require(item.optString("q").isNotBlank() && item.optString("a").isNotBlank() &&
                values.size == 4 && values.all { it.isNotBlank() } && values.distinct().size == 4 &&
                correct.isNotBlank() && correct in values) {
                "Некорректные варианты ответа в вопросе фармакологии №${i + 1}"
            }
        }
        val db = writableDatabase
        val now = java.time.Instant.now().toString()
        val title = "Фармакология · новый курс"
        db.execSQL(
            "INSERT OR IGNORE INTO materials(id,filename,title,course,created_at,content_json,source_text) VALUES(?,?,?,?,?,?,?)",
            arrayOf("bundled-pharmacology-exam", "pharmacology_exam.json", title, title, now, json.toString(), json.optString("sourceText"))
        )
        // Refresh only this bundled course; the legacy pharmacology course and user progress remain untouched.
        db.execSQL(
            "UPDATE materials SET filename=?, title=?, course=?, content_json=?, source_text=? WHERE id=?",
            arrayOf("pharmacology_exam.json", title, title, json.toString(), json.optString("sourceText"), "bundled-pharmacology-exam")
        )
    }

    @Synchronized
    private fun ensureBundledChildrenHealth() {
        val db = writableDatabase
        val archive = runCatching { app.assets.open("Здоровье детей.zip") }.getOrNull() ?: return
        val lectures = mutableListOf<Pair<String, String>>()
        archive.use { input ->
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (!entry.isDirectory && entry.name.endsWith(".docx", ignoreCase = true) &&
                        entry.name.contains("Здоровье детей", ignoreCase = true)) {
                        val text = extractBundledDocxEntryText(zip.readBytes()).trim()
                        if (text.isNotBlank()) lectures += entry.name.substringAfterLast('/') to text
                    }
                    zip.closeEntry()
                }
            }
        }
        require(lectures.size == 8) { "В архиве «Здоровье детей» должно быть 8 непустых лекций, найдено: ${lectures.size}" }
        val study = JSONObject(app.assets.open("children_health.json").bufferedReader(Charsets.UTF_8).use { it.readText() })
        val questions = study.optJSONArray("questions") ?: error("В курсе «Здоровье детей» нет тестовых вопросов")
        val practice = study.optJSONArray("practice") ?: error("В курсе «Здоровье детей» нет практических заданий")
        val glossary = study.optJSONObject("glossary") ?: error("В курсе «Здоровье детей» нет словаря")
        require(questions.length() == 16 && practice.length() == 8 && glossary.length() >= 24) {
            "Неполная учебная база «Здоровье детей»: вопросы=${questions.length()}, практика=${practice.length()}, словарь=${glossary.length()}"
        }
        for (i in 0 until questions.length()) {
            val item = questions.getJSONObject(i)
            val options = item.optJSONArray("options") ?: error("У вопроса №${i + 1} нет вариантов")
            val values = (0 until options.length()).map { options.optString(it).trim() }
            require(item.optString("q").isNotBlank() && item.optString("a").isNotBlank() &&
                values.size == 4 && values.distinct().size == 4 && values.all { it.isNotBlank() } &&
                values.contains(item.optString("correctAnswer"))) { "Некорректный тестовый вопрос №${i + 1}" }
        }
        val lectureTitles = listOf(
            "Лекция 1. Понятие о периодах детского возраста, группы здоровья. Преконцепционный патронаж",
            "Лекция 2. Период новорождённости. Доношенный новорождённый. Транзиторные состояния",
            "Лекция 3. Период новорождённости: недоношенный новорождённый",
            "Лекция 4. АФО костной системы",
            "Лекция 5. Анатомо-физиологические особенности",
            "Лекция 6. Питание в детском возрасте",
            "Лекция 7. Вскармливание детей",
            "Лекция 8. Закаливание"
        )
        val lectureArray = org.json.JSONArray().apply {
            lectures.forEachIndexed { index, pair ->
                put(JSONObject().apply {
                    put("id", "children-lecture-${index + 1}")
                    put("title", lectureTitles[index])
                    put("filename", pair.first)
                    put("text", pair.second)
                })
            }
        }
        val payload = JSONObject(study.toString()).apply { put("lectures", lectureArray) }.toString()
        db.beginTransaction()
        try {
            // Remove only obsolete bundled lecture cards. Their progress rows are retained.
            db.delete("materials", "id LIKE ?", arrayOf("bundled-children-health-%"))
            val now = java.time.Instant.now().toString()
            db.execSQL(
                "INSERT OR IGNORE INTO materials(id,filename,title,course,created_at,content_json,source_text) VALUES(?,?,?,?,?,?,?)",
                arrayOf("bundled-children-health", "Здоровье детей.zip", "Здоровье детей", "Здоровье детей", now, payload, "")
            )
            db.execSQL(
                "UPDATE materials SET filename=?, title=?, course=?, content_json=?, source_text=? WHERE id=?",
                arrayOf("Здоровье детей.zip", "Здоровье детей", "Здоровье детей", payload, "", "bundled-children-health")
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    private fun ensureBundledPediatrics() {
        val asset = runCatching { app.assets.open("pediatrics.json.gz.b64") }.getOrNull() ?: return
        val encoded = asset.bufferedReader(Charsets.UTF_8).use { it.readText().trim() }
        val compressed = Base64.decode(encoded, Base64.DEFAULT)
        val content = GZIPInputStream(ByteArrayInputStream(compressed)).bufferedReader(Charsets.UTF_8).use { it.readText() }
        val validated = validateBundledPediatricsContent(content)
        val json = validated
        val mergedContent = json.toString()
        val db = writableDatabase
        val now = java.time.Instant.now().toString()
        db.execSQL(
            "INSERT OR IGNORE INTO materials(id,filename,title,course,created_at,content_json,source_text) VALUES(?,?,?,?,?,?,?)",
            arrayOf("bundled-pediatrics-nursing", "pediatrics.json", "Сестринское дело в педиатрии", "Сестринское дело в педиатрии", now, mergedContent, json.optString("sourceText"))
        )
        db.execSQL(
            "UPDATE materials SET filename=?, title=?, course=?, content_json=?, source_text=? WHERE id=?",
            arrayOf("pediatrics.json", "Сестринское дело в педиатрии", "Сестринское дело в педиатрии", mergedContent, json.optString("sourceText"), "bundled-pediatrics-nursing")
        )
    }

    @Synchronized
    private fun removeBundledPediatricsExamNotes() {
        // Remove the mistaken bundled DOCX course from existing installations.
        // User-created materials and the original 38-topic pediatrics course stay untouched.
        writableDatabase.delete("materials", "id = ?", arrayOf("bundled-pediatrics-exam-notes"))
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS materials (id TEXT PRIMARY KEY, filename TEXT NOT NULL, title TEXT NOT NULL, course TEXT NOT NULL, created_at TEXT NOT NULL, content_json TEXT NOT NULL, source_text TEXT NOT NULL, source_blob BLOB)")
        db.execSQL("CREATE TABLE IF NOT EXISTS study_sessions (id TEXT PRIMARY KEY, material_id TEXT NOT NULL, mode TEXT NOT NULL, total INTEGER NOT NULL, correct INTEGER NOT NULL, duration_seconds INTEGER NOT NULL, answers_json TEXT NOT NULL, completed_at TEXT NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS practice_progress (material_id TEXT NOT NULL, task_id TEXT NOT NULL, completed INTEGER NOT NULL, updated_at TEXT NOT NULL, PRIMARY KEY(material_id, task_id))")
        db.execSQL("CREATE TABLE IF NOT EXISTS card_reviews (material_id TEXT NOT NULL, card_id TEXT NOT NULL, known_count INTEGER NOT NULL DEFAULT 0, again_count INTEGER NOT NULL DEFAULT 0, last_rating TEXT NOT NULL, updated_at TEXT NOT NULL, PRIMARY KEY(material_id, card_id))")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        val columns = db.rawQuery("PRAGMA table_info(materials)", null).use { cursor ->
            buildSet {
                while (cursor.moveToNext()) add(cursor.getString(1))
            }
        }
        val required = setOf("id", "filename", "title", "course", "content_json", "source_text", "created_at")
        require(columns.containsAll(required)) {
            "База версии $oldVersion несовместима: отсутствуют поля ${required - columns}"
        }
    }

    @Synchronized
    fun importStudyFile(uri: Uri): Int {
        val resolver = app.contentResolver
        val name = resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "Новый материал"
        val extension = name.substringAfterLast('.', "").lowercase()
        val allowed = setOf("txt", "md", "csv", "html", "htm", "json", "xml", "pdf", "docx")
        require(extension in allowed) {
            "Поддерживаются PDF, DOCX, TXT, MD, CSV, HTML, JSON и XML."
        }
        val raw = when (extension) {
            "pdf" -> {
                PDFBoxResourceLoader.init(app)
                val input = resolver.openInputStream(uri) ?: error("Не удалось открыть PDF")
                input.use { stream -> PDDocument.load(stream).use { document -> PDFTextStripper().getText(document) } }
            }
            "docx" -> {
                val input = resolver.openInputStream(uri) ?: error("Не удалось открыть DOCX")
                input.use { stream ->
                    ZipInputStream(stream).use { zip ->
                        var documentXml: String? = null
                        while (true) {
                            val entry = zip.nextEntry ?: break
                            if (entry.name == "word/document.xml") {
                                documentXml = zip.bufferedReader(Charsets.UTF_8).readText()
                                break
                            }
                        }
                        val xml = documentXml ?: error("В DOCX не найден текст документа")
                        Regex("<w:t[^>]*>(.*?)</w:t>").findAll(xml).joinToString(" ") { match ->
                            android.text.Html.fromHtml(match.groupValues[1], android.text.Html.FROM_HTML_MODE_LEGACY).toString()
                        }
                    }
                }
            }
            else -> resolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: error("Не удалось прочитать выбранный файл")
        }
        require(raw.isNotBlank()) { "Файл пустой" }
        val parsedJson = if (extension == "json") runCatching { JSONObject(raw) }.getOrNull() else null
        val hasStudyStructure = parsedJson?.has("questions") == true ||
            parsedJson?.has("practice") == true || parsedJson?.has("glossary") == true
        val cleanText = when (extension) {
            "html", "htm" -> android.text.Html.fromHtml(raw, android.text.Html.FROM_HTML_MODE_COMPACT).toString()
            "json" -> if (hasStudyStructure) "" else runCatching {
                val json = JSONObject(raw)
                json.optString("title").takeIf { it.isNotBlank() }?.let { "$it\n\n" }.orEmpty() + json.toString(2)
            }.getOrElse { raw }
            else -> raw
        }.trim()
        require(hasStudyStructure || cleanText.isNotBlank()) { "В файле не найден текст" }
        val title = parsedJson?.optString("title")?.takeIf { it.isNotBlank() }
            ?: name.substringBeforeLast('.').ifBlank { "Новый материал" }
        val id = UUID.randomUUID().toString()
        val payload = if (hasStudyStructure) parsedJson!!.toString() else JSONObject().apply {
            put("questions", org.json.JSONArray())
            put("practice", org.json.JSONArray())
            put("glossary", JSONObject())
            put("format", extension)
        }.toString()
        writableDatabase.execSQL(
            "INSERT INTO materials(id,filename,title,course,created_at,content_json,source_text) VALUES(?,?,?,?,?,?,?)",
            arrayOf(id, name, title, "Мои материалы", java.time.Instant.now().toString(), payload, cleanText)
        )
        return all().size
    }

    @Synchronized
    fun importDatabase(uri: Uri): Int {
        val temp = File(app.cacheDir, "library-import-${UUID.randomUUID()}.sqlite3")
        app.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Не удалось открыть файл базы" }
            FileOutputStream(temp).use { output -> input.copyTo(output) }
        }
        return try {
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
            try {
                if (!temp.renameTo(target)) error("Не удалось заменить локальную базу")
                ensureBundledPharmacology()
                ensureBundledPharmacologyExam()
                ensureBundledChildrenHealth()
                val importedCount = all().size
                backup.delete()
                importedCount
            } catch (failure: Throwable) {
                close()
                File(target.path + "-wal").delete()
                File(target.path + "-shm").delete()
                if (target.exists() && !target.delete()) {
                    failure.addSuppressed(IllegalStateException("Не удалось удалить повреждённую импортированную базу"))
                }
                if (backup.exists() && !backup.copyTo(target, overwrite = true).exists()) {
                    failure.addSuppressed(IllegalStateException("Не удалось восстановить резервную копию базы"))
                }
                throw failure
            }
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
                        val optionsJson = item.optJSONArray("options")
                        val options = if (optionsJson == null) emptyList() else (0 until optionsJson.length()).map { optionsJson.optString(it) }
                        val visualJson = item.optJSONArray("visualSteps")
                        val visualSteps = if (visualJson == null) emptyList() else (0 until visualJson.length()).map { visualJson.optString(it) }
                        add(StudyEntry(studyEntryId(key, number, i), number, item.optString("q"), item.optString("a"), item.optString("rx"), if (key == "questions") pharmacologyIllustrations[number].orEmpty() else item.optString("illustration"), options, item.optString("correctAnswer"), visualSteps))
                    }
                }
                val glossaryJson = json.optJSONObject("glossary") ?: JSONObject()
                val glossary = buildMap {
                    val keys = glossaryJson.keys()
                    while (keys.hasNext()) { val key = keys.next(); put(key, glossaryJson.optString(key)) }
                }
                val lectures = buildList {
                    val array = json.optJSONArray("lectures") ?: return@buildList
                    for (i in 0 until array.length()) {
                        val item = array.optJSONObject(i) ?: continue
                        add(StudyLecture(item.optString("id", "lecture-$i"), item.optString("title"), item.optString("text")))
                    }
                }
                result += Material(cursor.getString(0), cursor.getString(1), cursor.getString(2), cursor.getString(3),
                    entries("questions"), entries("practice"), glossary, cursor.getString(5), lectures)
            }
        }
        return result
    }

    fun saveSession(record: StudySessionRecord) {
        val id = UUID.randomUUID().toString()
        writableDatabase.execSQL("INSERT INTO study_sessions VALUES(?,?,?,?,?,?,?,?)",
            arrayOf<Any?>(id, record.materialId, record.mode, record.total, record.correct,
                record.durationSeconds, "[]", java.time.Instant.now().toString()))
    }

    fun saveSession(materialId: String, mode: String, total: Int, correct: Int, durationSeconds: Int) {
        saveSession(createStudySessionRecord(materialId, mode, total, correct, durationSeconds))
    }
}
