package ru.apokali4.konspekt

import kotlin.random.Random
import ru.apokali4.konspekt.data.StudyEntry

data class QuizQuestion(
    val source: StudyEntry,
    val options: List<String>,
    val correctAnswer: String
)

object QuizGenerator {
    /**
     * Builds one practical-skill test per practice topic.
     * The correct choice is taken from that topic's own "Запомни" summary;
     * distractors are summaries from other topics in the same source course.
     */
    fun createFromPractice(
        practice: List<StudyEntry>,
        random: Random = Random.Default
    ): List<QuizQuestion> {
        val summaries = practice.map { entry -> entry to extractKeySummary(entry.answer) }
            .filter { (_, summary) -> summary.isNotBlank() }
        if (summaries.size < 4) return emptyList()

        val generated = summaries.mapIndexed { index, (entry, correct) ->
            val distractors = (1..summaries.size)
                .asSequence()
                .map { offset -> summaries[(index + offset) % summaries.size].second }
                .filter { it != correct }
                .distinct()
                .take(3)
                .toList()
            if (distractors.size != 3) return@mapIndexed null
            val options = (listOf(correct) + distractors).shuffled(random)
            StudyEntry(
                id = "practice-test-${entry.id}",
                number = entry.number,
                question = "Выберите верное выполнение практического задания: ${entry.question}",
                answer = entry.answer,
                illustration = entry.illustration,
                options = options,
                correctAnswer = correct,
                visualSteps = entry.visualSteps
            )
        }.filterNotNull()
        return generated.map { item ->
            QuizQuestion(item, item.options, item.correctAnswer)
        }.shuffled(random)
    }

    private fun extractKeySummary(answer: String): String {
        val marker = Regex("★\\s*Запомни:\\s*", RegexOption.IGNORE_CASE)
        val match = marker.find(answer) ?: return ""
        val tail = answer.substring(match.range.last + 1).trim()
        val sectionEnd = Regex(
            "\\s+(?:УХОД И ГИГИЕНА|АНТРОПОМЕТРИЯ|МАССАЖ|ИССЛЕДОВАНИЯ И СБОР МАТЕРИАЛА|МЕНЮ)\\s*\\d*\\s*$",
            RegexOption.IGNORE_CASE
        )
        return sectionEnd.replace(tail, "").trim().trimEnd('•', ';')
    }

    fun create(
        entries: List<StudyEntry>,
        selectedNumbers: Set<String>? = null,
        random: Random = Random.Default
    ): List<QuizQuestion> {
        val selectedEntries = entries.filter { selectedNumbers == null || it.number in selectedNumbers }

        return selectedEntries.mapNotNull { entry ->
            if (entry.question.isBlank() || entry.answer.isBlank()) return@mapNotNull null
            val options = entry.options.map(String::trim)
            val correct = entry.correctAnswer.trim()
            if (options.size != 4 || options.any(String::isBlank) ||
                options.distinct().size != 4 || correct.isBlank() || correct !in options
            ) return@mapNotNull null

            QuizQuestion(entry, options.shuffled(random), correct)
        }.shuffled(random)
    }
}
