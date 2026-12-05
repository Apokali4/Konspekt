package ru.apokali4.konspekt

import org.junit.Assert.*
import org.junit.Test
import ru.apokali4.konspekt.data.StudyEntry

class QuizGeneratorTest {
    @Test fun createsFourDistinctOptionsWithOneCorrectAnswer() {
        val entries = (1..6).map { StudyEntry("q$it", "$it", "Question $it", "Correct explanation $it with enough detail.") }
        val quiz = QuizGenerator.create(entries)
        assertEquals(6, quiz.size)
        quiz.forEach { item ->
            assertEquals(4, item.options.size)
            assertEquals(4, item.options.distinct().size)
            assertEquals(1, item.options.count { it == item.correctAnswer })
        }
    }

    @Test fun handlesSingleQuestionWithoutInventingDistractors() {
        val quiz = QuizGenerator.create(listOf(StudyEntry("q1", "1", "Question", "Answer")))
        assertTrue(quiz.isEmpty())
    }
}
