package ru.apokali4.konspekt.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class StudyApkParserTest {
    @Test fun importsQuestionAndAnswerWithoutChangingText() {
        val html = """<script>const data=[{"n":7,"kind":"Вопрос","q":"Точный вопрос?","a":"Точный ответ."}];</script>"""
        val result = StudyApkParser.parseHtml(html)
        assertEquals(1, result.size)
        assertEquals("7", result[0].number)
        assertEquals("Точный вопрос?", result[0].question)
        assertEquals("Точный ответ.", result[0].answer)
        val json = JSONObject(StudyApkParser.toContentJson(result))
        assertEquals("Точный ответ.", json.getJSONArray("questions").getJSONObject(0).getString("a"))
    }

    @Test fun bracketsQuotesAndEscapedCharactersInsideTextDoNotEndArray() {
        val answer = "Первая строка [тест]. Вторая: \"цитата\" и\\путь.\\nФинал."
        val html = """<script>const data=[{"n":12,"q":"Что внутри [скобок]?","a":"Первая строка [тест]. Вторая: \"цитата\" и\\путь.\\nФинал."}];</script>"""
        val item = StudyApkParser.parseHtml(html).single()
        assertEquals("Что внутри [скобок]?", item.question)
        assertEquals(answer, item.answer)
    }

    @Test fun preservesOriginalGapsInQuestionNumbers() {
        val html = """const data=[{"n":45,"q":"Q1","a":"A1"},{"n":47,"q":"Q2","a":"A2"},{"n":54,"q":"Q3","a":"A3"}];"""
        assertEquals(listOf("45", "47", "54"), StudyApkParser.parseHtml(html).map { it.number })
    }

    @Test fun rejectsHtmlWithoutQuestionDatabase() {
        assertThrows(IllegalArgumentException::class.java) { StudyApkParser.parseHtml("<html>empty</html>") }
    }

    @Test fun rejectsUnclosedQuestionArray() {
        assertThrows(IllegalArgumentException::class.java) { StudyApkParser.parseHtml("""const data=[{"q":"x","a":"y"}""") }
    }
}
