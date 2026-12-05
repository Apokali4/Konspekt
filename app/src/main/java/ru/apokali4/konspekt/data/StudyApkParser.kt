package ru.apokali4.konspekt.data

import org.json.JSONArray
import org.json.JSONObject

data class ImportedQuestion(val number: String, val question: String, val answer: String)

object StudyApkParser {
    fun parseHtml(html: String): List<ImportedQuestion> {
        val assignment = Regex("""\b(?:const|let|var)\s+data\s*=""").find(html)
            ?: throw IllegalArgumentException("В APK не найдена база учебных вопросов")
        val start = html.indexOf('[', assignment.range.last + 1)
        require(start >= 0) { "В APK не найден массив вопросов" }

        val end = findJsonArrayEnd(html, start)
        val source = JSONArray(html.substring(start, end + 1))
        val result = buildList {
            for (i in 0 until source.length()) {
                val item = source.optJSONObject(i) ?: continue
                val question = item.optString("q")
                val answer = item.optString("a")
                if (question.isNotBlank() && answer.isNotBlank()) {
                    add(ImportedQuestion(item.optString("n", (i + 1).toString()), question, answer))
                }
            }
        }
        require(result.isNotEmpty()) { "В APK нет вопросов с ответами" }
        return result
    }

    private fun findJsonArrayEnd(source: String, start: Int): Int {
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until source.length) {
            val ch = source[i]
            if (inString) {
                if (escaped) escaped = false
                else if (ch == '\\') escaped = true
                else if (ch == '"') inString = false
                continue
            }
            when (ch) {
                '"' -> inString = true
                '[' -> depth++
                ']' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        throw IllegalArgumentException("Массив вопросов в APK повреждён или не закрыт")
    }

    fun toContentJson(questions: List<ImportedQuestion>): String {
        require(questions.isNotEmpty()) { "Нельзя сохранить пустой набор вопросов" }
        val entries = JSONArray()
        questions.forEach { item ->
            entries.put(JSONObject().put("n", item.number).put("q", item.question).put("a", item.answer))
        }
        return JSONObject().put("questions", entries).toString()
    }
}
