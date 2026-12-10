package ru.apokali4.konspekt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject

class BundledPediatricsTest {
    @Test
    fun bundledPediatricsCourseContainsAllThirtyEightTopics() {
        val content = """{"title":"Сестринское дело в педиатрии","questions":[],"practice":[
            {"n":"1","q":"Критерии оценки","a":"Полный текст критериев"},
            {"n":"2","q":"Первый этап обработки пуповины","a":"Полный алгоритм"}
        ],"glossary":{},"sourceText":"Полный конспект"}"""

        val parsed = validateBundledPediatricsContent(content)

        assertEquals("Сестринское дело в педиатрии", parsed.getString("title"))
        assertEquals(38, parsed.getJSONArray("practice").length())
        assertTrue(parsed.getString("sourceText").isNotBlank())
    }

    @Test(expected = IllegalArgumentException::class)
    fun bundledPediatricsCourseRejectsMissingTopics() {
        validateBundledPediatricsContent(
            """{"title":"Сестринское дело в педиатрии","questions":[],"practice":[],"glossary":{},"sourceText":"Текст"}"""
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun bundledPediatricsCourseRejectsEmptyTopicBody() {
        val topics = (1..38).joinToString(",") { n ->
            """{"n":"$n","q":"Тема $n","a":""}"""
        }
        validateBundledPediatricsContent(
            """{"title":"Сестринское дело в педиатрии","questions":[],"practice":[$topics],"glossary":{},"sourceText":"Текст"}"""
        )
    }
}
