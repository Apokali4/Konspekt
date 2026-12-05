package ru.apokali4.konspekt.data

import org.json.JSONArray
import org.json.JSONObject

data class ImportedQuestion(val number: String, val question: String, val answer: String)

object StudyApkParser {
    fun parseHtml(html: String): List<ImportedQuestion> {
        val match = Regex("""(?:const|let|var)\\s+data\\s*=\\s*(\\[.*?\\])\\s*;""", setOf(RegexOption.DOT_MATCHES_ALL))
            .find(html) ?: throw IllegalArgumentException("В APK не найдена база учебных вопросов")
        val source = JSONArray(match.groupValues[1])
        return buildList {
            for (i in 0 until source.length()) {
                val item = source.optJSONObject(i) ?: continue
                val question = item.optString("q")
                val answer = item.optString("a")
                if (question.isNotBlank() && answer.isNotBlank()) {
                    add(ImportedQuestion(item.optString("n", (i + 1).toString()), question, answer))
                }
            }
        }.also { require(it.isNotEmpty()) { "В APK нет вопросов с ответами" } }
    }

    fun toContentJson(questions: List<ImportedQuestion>): String {
        val entries = JSONArray()
        questions.forEach { item ->
            entries.put(JSONObject().put("n", item.number).put("q", item.question).put("a", item.answer))
        }
        return JSONObject().put("questions", entries).toString()
    }
}
