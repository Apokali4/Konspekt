package ru.apokali4.konspekt

import kotlin.random.Random
import ru.apokali4.konspekt.data.StudyEntry

data class QuizQuestion(
    val source: StudyEntry,
    val options: List<String>,
    val correctAnswer: String
)

object QuizGenerator {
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
