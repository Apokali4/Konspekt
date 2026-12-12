package ru.apokali4.konspekt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random
import ru.apokali4.konspekt.data.StudyEntry

class QuizGeneratorTest {
    private val entries = (1..6).map { number ->
        val options = listOf(
            "Правильный вариант для вопроса $number.",
            "Первый отвлекающий вариант для вопроса $number.",
            "Второй отвлекающий вариант для вопроса $number.",
            "Третий отвлекающий вариант для вопроса $number."
        )
        StudyEntry("questions_$number", number.toString(), "Question $number", "Полный конспект ответа $number", options = options, correctAnswer = options.first())
    }


    @Test
    fun createsOneFourOptionTestFromEachPracticalTaskSummary() {
        val practice = (1..5).map { number ->
            StudyEntry(
                id = "practice_$number",
                number = number.toString(),
                question = "Практическое задание $number",
                answer = "Полный алгоритм $number. ★ Запомни: Ключевой ориентир для задания $number."
            )
        }

        val quiz = QuizGenerator.createFromPractice(practice, Random(19))

        assertEquals(practice.size, quiz.size)
        quiz.forEach { item ->
            assertTrue(item.source.question.startsWith("Выберите верное выполнение практического задания:"))
            assertEquals(4, item.options.size)
            assertEquals(4, item.options.distinct().size)
            assertEquals(1, item.options.count { it == item.correctAnswer })
            assertTrue(item.correctAnswer.contains(item.source.number))
            assertTrue(item.source.answer.startsWith("Полный алгоритм"))
        }
    }

    @Test
    fun doesNotCreatePracticeTestsWhenSourceHasNoRememberSummary() {
        val practice = (1..4).map { number ->
            StudyEntry("p$number", number.toString(), "Задание $number", "Только алгоритм без краткого итога.")
        }
        assertTrue(QuizGenerator.createFromPractice(practice, Random(3)).isEmpty())
    }

    @Test
    fun createsFourAuthoredOptionsWithExactlyOneCorrectAnswer() {
        val quiz = QuizGenerator.create(entries, random = Random(23))
        assertEquals(6, quiz.size)
        quiz.forEach { item ->
            assertEquals(4, item.options.size)
            assertEquals(4, item.options.distinct().size)
            assertEquals(1, item.options.count { it == item.correctAnswer })
            assertEquals(item.source.correctAnswer, item.correctAnswer)
            assertEquals(item.source.options.toSet(), item.options.toSet())
        }
    }

    @Test
    fun doesNotReuseAnotherQuestionsOptionsAsDistractors() {
        val quiz = QuizGenerator.create(entries, random = Random(23))
        quiz.forEach { item ->
            assertEquals(item.source.options.toSet(), item.options.toSet())
        }
    }

    @Test
    fun keepsFullAnswerSeparateFromCompactAuthoredOptions() {
        val fullAnswer = "Полный подробный ответ с несколькими предложениями и пояснениями. Он не должен обрезаться в конспекте."
        val options = listOf("Короткий верный ответ.", "Неверный вариант первый.", "Неверный вариант второй.", "Неверный вариант третий.")
        val item = StudyEntry("q1", "1", "Вопрос", fullAnswer, options = options, correctAnswer = options.first())
        val quiz = QuizGenerator.create(listOf(item, *entries.take(3).toTypedArray()), random = Random(31))
        assertEquals(fullAnswer, quiz.first { it.source.id == "q1" }.source.answer)
        assertTrue(quiz.flatMap { it.options }.none { it.endsWith("…") || it.endsWith("...") })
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
    fun supportsSingleQuestionWithFourAuthoredOptions() {
        val quiz = QuizGenerator.create(entries.take(1), random = Random(7))
        assertEquals(1, quiz.size)
        assertEquals(4, quiz.single().options.size)
        assertEquals(1, quiz.single().options.count { it == quiz.single().correctAnswer })
    }

    @Test
    fun rejectsBlankQuestionAndAnswer() {
        val candidates = listOf(
            entries[0].copy(question = "   "),
            entries[1].copy(answer = "   "),
            entries[2]
        )
        val quiz = QuizGenerator.create(candidates, random = Random(11))
        assertEquals(1, quiz.size)
        assertEquals("questions_3", quiz.single().source.id)
    }

    @Test
    fun returnsEmptyWhenNoUsableQuestionsRemain() {
        val invalid = entries.take(3).map { it.copy(options = listOf("same", "same", "third", "fourth")) }
        assertTrue(QuizGenerator.create(invalid, random = Random(7)).isEmpty())
    }

    @Test
    fun rejectsEntriesWithoutFourDistinctAuthoredOptions() {
        val invalid = entries.mapIndexed { index, entry ->
            if (index == 0) entry.copy(options = listOf("same", "same", "third", "fourth")) else entry
        }
        assertTrue(QuizGenerator.create(invalid, random = Random(9)).none { it.source.id == "questions_1" })
    }

    @Test
    fun createsCompleteFourChoiceTestFromLargePharmacologyBank() {
        val bank = (1..812).map { number ->
            val options = listOf(
                "Верный фармакологический ответ $number.",
                "Правдоподобный отвлекающий вариант A для вопроса $number.",
                "Правдоподобный отвлекающий вариант B для вопроса $number.",
                "Правдоподобный отвлекающий вариант C для вопроса $number."
            )
            StudyEntry(
                id = "pharmacology_$number",
                number = number.toString(),
                question = "Тема фармакологии $number. Какое утверждение верно?",
                answer = "Подробное объяснение ответа $number.",
                options = options,
                correctAnswer = options.first()
            )
        }
        val quiz = QuizGenerator.create(bank, random = Random(812))
        assertEquals(812, quiz.size)
        quiz.forEach { item ->
            assertEquals(4, item.options.size)
            assertEquals(4, item.options.distinct().size)
            assertEquals(1, item.options.count { it == item.correctAnswer })
            assertTrue(item.source.answer.isNotBlank())
        }
    }
}
