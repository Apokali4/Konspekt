package ru.apokali4.konspekt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random
import ru.apokali4.konspekt.data.StudyEntry

class QuizGeneratorTest {
    private val entries = (1..6).map { number ->
        StudyEntry("questions_$number", number.toString(), "Question $number", "Correct explanation for question $number")
    }

    @Test
    fun createsFourDistinctOptionsWithOneCorrectAnswer() {
        val quiz = QuizGenerator.create(entries, random = Random(23))
        assertEquals(6, quiz.size)
        quiz.forEach { item ->
            assertEquals(4, item.options.size)
            assertEquals(4, item.options.distinct().size)
            assertEquals(1, item.options.count { it == item.correctAnswer })
        }
    }

    @Test
    fun keepsCompleteLongAnswersInOptionsWithoutEllipsis() {
        val longAnswer = "Полный ответ содержит больше семидесяти восьми символов и должен отображаться целиком без сокращения или многоточия."
        val longEntries = listOf(
            StudyEntry("long_1", "1", "Q1", longAnswer),
            StudyEntry("long_2", "2", "Q2", "Другой полный ответ номер два"),
            StudyEntry("long_3", "3", "Q3", "Другой полный ответ номер три"),
            StudyEntry("long_4", "4", "Q4", "Другой полный ответ номер четыре")
        )

        val quiz = QuizGenerator.create(longEntries, random = Random(31))

        assertTrue(quiz.any { longAnswer in it.options })
        assertTrue(quiz.flatMap { it.options }.none { it.endsWith("…") })
    }

    @Test
    fun usesOnlySelectedQuestions() {
        val selected = setOf("2", "3", "4", "6")
        val quiz = QuizGenerator.create(entries, selected, Random(17))
        assertEquals(4, quiz.size)
        assertEquals(selected, quiz.map { it.source.number }.toSet())
    }

    @Test
    fun sameSeedProducesRepeatableQuestionAndOptionShuffle() {
        val first = QuizGenerator.create(entries, random = Random(41))
        val second = QuizGenerator.create(entries, random = Random(41))
        assertEquals(first.map { it.source.id }, second.map { it.source.id })
        assertEquals(first.map { it.options }, second.map { it.options })
    }

    @Test
    fun returnsEmptyWhenFewerThanFourUsableQuestionsAreSelected() {
        val quiz = QuizGenerator.create(entries, setOf("1", "2", "3"), Random(7))
        assertTrue(quiz.isEmpty())
    }
}
