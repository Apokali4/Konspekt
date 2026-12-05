package ru.apokali4.konspekt

import ru.apokali4.konspekt.data.StudyEntry

data class QuizQuestion(
    val source: StudyEntry,
    val options: List<String>,
    val correctAnswer: String
)

object QuizGenerator {
    private fun optionText(answer: String): String {
        val clean = answer.replace(Regex("\\s+"), " ").trim()
        if (clean.length <= 220) return clean
        val cut = clean.substring(0, 220).substringBeforeLast(' ')
        return cut.trimEnd(',', ';', ':', ' ') + "…"
    }

    fun create(entries: List<StudyEntry>): List<QuizQuestion> {
        if (entries.size < 4) return emptyList()
        return entries.mapIndexedNotNull { index, entry ->
            val correct = optionText(entry.answer)
            if (correct.isBlank()) return@mapIndexedNotNull null
            val distractors = entries.asSequence()
                .filterIndexed { otherIndex, other -> otherIndex != index && other.answer.isNotBlank() }
                .map { optionText(it.answer) }
                .filter { it != correct }
                .distinct()
                .take(3)
                .toList()
            if (distractors.size != 3) return@mapIndexedNotNull null
            QuizQuestion(entry, (distractors + correct).sortedBy { it.hashCode() }, correct)
        }
    }
}
