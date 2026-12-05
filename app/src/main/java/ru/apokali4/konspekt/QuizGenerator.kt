package ru.apokali4.konspekt

import ru.apokali4.konspekt.data.StudyEntry

data class QuizQuestion(
    val source: StudyEntry,
    val options: List<String>,
    val correctAnswer: String
)

object QuizGenerator {
    fun create(entries: List<StudyEntry>): List<QuizQuestion> {
        if (entries.size < 4) return emptyList()
        return entries.mapIndexed { index, entry ->
            val distractors = entries.asSequence()
                .filterIndexed { otherIndex, other -> otherIndex != index && other.answer.isNotBlank() }
                .map { it.answer.trim() }
                .filter { it != entry.answer.trim() }
                .distinct()
                .take(3)
                .toList()
            if (distractors.size != 3 || entry.answer.isBlank()) return@mapIndexed null
            val options = (distractors + entry.answer.trim()).sortedBy { it.hashCode() }
            QuizQuestion(entry, options, entry.answer.trim())
        }.filterNotNull()
    }
}
