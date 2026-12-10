package ru.apokali4.konspekt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BundledPediatricsTest {
    private fun validCourse(): String {
        val topics = (1..38).joinToString(",") { n ->
            val illustration = "pediatrics-%02d.webp".format(n)
            """{"n":"$n","q":"Тема $n","a":"Полный текст темы $n","illustration":"$illustration","visualSteps":["Этап 1","Этап 2","Этап 3"]}"""
        }
        return """{"title":"Сестринское дело в педиатрии","questions":[],"practice":[$topics],"glossary":{},"sourceText":"Материал по исходному конспекту"}"""
    }

    @Test
    fun bundledPediatricsCourseContainsAllThirtyEightTopicsAndIllustrations() {
        val parsed = validateBundledPediatricsContent(validCourse())
        assertEquals("Сестринское дело в педиатрии", parsed.getString("title"))
        assertEquals(38, parsed.getJSONArray("practice").length())
        assertTrue(parsed.getString("sourceText").isNotBlank())
        for (i in 0 until 38) {
            assertEquals("pediatrics-%02d.webp".format(i + 1),
                parsed.getJSONArray("practice").getJSONObject(i).getString("illustration"))
        }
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
            val illustration = "pediatrics-%02d.webp".format(n)
            """{"n":"$n","q":"Тема $n","a":"","illustration":"$illustration","visualSteps":["Этап 1","Этап 2","Этап 3"]}"""
        }
        validateBundledPediatricsContent(
            """{"title":"Сестринское дело в педиатрии","questions":[],"practice":[$topics],"glossary":{},"sourceText":"Текст"}"""
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun bundledPediatricsCourseRejectsMissingVisualSteps() {
        val topics = (1..38).joinToString(",") { n ->
            val illustration = "pediatrics-%02d.webp".format(n)
            """{"n":"$n","q":"Тема $n","a":"Текст","illustration":"$illustration","visualSteps":[]}"""
        }
        validateBundledPediatricsContent(
            """{"title":"Сестринское дело в педиатрии","questions":[],"practice":[$topics],"glossary":{},"sourceText":"Текст"}"""
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun bundledPediatricsCourseRejectsMissingIllustration() {
        val topics = (1..38).joinToString(",") { n ->
            val illustration = if (n == 7) "" else "pediatrics-%02d.webp".format(n)
            """{"n":"$n","q":"Тема $n","a":"Текст","illustration":"$illustration","visualSteps":["Этап 1","Этап 2","Этап 3"]}"""
        }
        validateBundledPediatricsContent(
            """{"title":"Сестринское дело в педиатрии","questions":[],"practice":[$topics],"glossary":{},"sourceText":"Текст"}"""
        )
    }

}