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
    fun usesDifferentDistractorSetsForDifferentQuestions() {
        val quiz = QuizGenerator.create(entries, random = Random(23))

        val distractorSets = quiz.map { item ->
            item.options.filterNot { it == item.correctAnswer }.toSet()
        }

        assertTrue("Distractor sets should vary between questions", distractorSets.distinct().size > 1)
        quiz.forEach { item ->
            assertEquals(3, item.options.count { it != item.correctAnswer })
            assertTrue(item.options.none { it == item.correctAnswer && it.isBlank() })
        }
    }

    @Test
    fun keepsQuizOptionsCompactAndReadable() {
        val longAnswer = "Доза — это количество лекарственного средства, введенного в организм. Виды доз: минимальная терапевтическая, средняя терапевтическая и высшая разовая доза. Подробное описание каждой дозы занимает несколько абзацев."
        val longEntries = listOf(
            StudyEntry("long_1", "1", "Q1", longAnswer),
            StudyEntry("long_2", "2", "Q2", "Раствор — это жидкая лекарственная форма. Подробное описание растворов и растворителей."),
            StudyEntry("long_3", "3", "Q3", "Антациды нейтрализуют соляную кислоту в желудке. Дополнительные сведения о препаратах."),
            StudyEntry("long_4", "4", "Q4", "Муколитики уменьшают вязкость мокроты. Подробности о механизмах и препаратах.")
        )

        val quiz = QuizGenerator.create(longEntries, random = Random(31))

        assertTrue(quiz.any { option -> option.options.any { it.startsWith("Доза — количество") } })
        assertTrue(quiz.flatMap { it.options }.all { it.length <= 44 })
        assertTrue(quiz.flatMap { it.options }.none { '\n' in it })
        assertTrue(quiz.flatMap { it.options }.all { it.endsWith(".") })
        assertTrue(quiz.flatMap { it.options }.none { it.endsWith("…") || it.endsWith("...") })
    }

    @Test
    fun neverShowsMoreThanTwoLinesWorthOfQuizOptionText() {
        val entriesWithLongSentences = listOf(
            StudyEntry("compact_1", "1", "Q1", "Фармакология изучает взаимодействие лекарственных веществ с организмом человека и закономерности их действия."),
            StudyEntry("compact_2", "2", "Q2", "Антисептики уничтожают или подавляют рост болезнетворных микроорганизмов на коже и слизистых оболочках."),
            StudyEntry("compact_3", "3", "Q3", "Антациды нейтрализуют соляную кислоту желудочного сока и уменьшают кислотность содержимого желудка."),
            StudyEntry("compact_4", "4", "Q4", "Муколитики разжижают мокроту и облегчают ее выведение из дыхательных путей при кашле.")
        )

        val quiz = QuizGenerator.create(entriesWithLongSentences, random = Random(33))

        assertTrue(quiz.flatMap { it.options }.all { it.length <= 44 })
        assertTrue(quiz.flatMap { it.options }.none { it.contains("организм человека и закономерности") })
        assertTrue(quiz.flatMap { it.options }.none { it.contains("болезнетворных микроорганизмов на коже") })
    }

    @Test
    fun skipsCrossReferencesAndHeadingsWhenBuildingCompactOptions() {
        val entriesWithHeadings = listOf(
            StudyEntry("ref_1", "1", "Q1", "(Тема — как в вопросе 1): Фармакология изучает действие лекарств на организм. Подробности далее."),
            StudyEntry("ref_2", "2", "Q2", "Классификация:\nАнтисептики уничтожают или подавляют микроорганизмы. Дополнительное описание."),
            StudyEntry("ref_3", "3", "Q3", "Показания:\nАнтациды нейтрализуют соляную кислоту в желудке. Подробности."),
            StudyEntry("ref_4", "4", "Q4", "Существует четыре типа рецептурных бланков: для разных категорий препаратов. Подробное описание."),
            StudyEntry("ref_5", "5", "Q5", "1. Мази — это мягкая лекарственная форма для наружного применения. Подробное описание.")
        )

        val quiz = QuizGenerator.create(entriesWithHeadings, random = Random(32))

        assertTrue(quiz.any { item -> item.options.any { it.startsWith("Фармакология изучает действие лекарств") } })
        assertTrue(quiz.any { item -> item.options.any { it.startsWith("Антисептики уничтожают или подавляют") } })
        assertTrue(quiz.any { item -> item.options.any { it.startsWith("Антациды нейтрализуют соляную кислоту") } })
        assertTrue(quiz.any { item -> item.options.any { it.startsWith("Мази — мягкая лекарственная") } })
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
