package ru.apokali4.konspekt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.json.JSONObject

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

    @Test fun rejectsHtmlWithoutQuestionDatabase() {
        assertThrows(IllegalArgumentException::class.java) {
            StudyApkParser.parseHtml("<html>empty</html>")
        }
    }
}
