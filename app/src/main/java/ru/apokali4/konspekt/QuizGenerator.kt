package ru.apokali4.konspekt

import kotlin.random.Random
import ru.apokali4.konspekt.data.StudyEntry

data class QuizQuestion(
    val source: StudyEntry,
    val options: List<String>,
    val correctAnswer: String
)

object QuizGenerator {
    private const val OPTION_MAX_LENGTH = 104

    private fun optionText(answer: String): String {
        val clean = answer.replace(Regex("\\s+"), " ").trim()
        if (clean.length <= OPTION_MAX_LENGTH) return clean
        val cut = clean.take(OPTION_MAX_LENGTH).substringBeforeLast(' ')
        return cut.trimEnd(',', ';', ':', ' ') + "…"
    }

    fun create(
        entries: List<StudyEntry>,
        selectedNumbers: Set<String>? = null,
        random: Random = Random.Default
    ): List<QuizQuestion> {
        val selectedEntries = entries.filter { selectedNumbers == null || it.number in selectedNumbers }
        if (selectedEntries.size < 4) return emptyList()

        return selectedEntries.mapIndexedNotNull { index, entry ->
            val correct = optionText(entry.answer)
            if (correct.isBlank()) return@mapIndexedNotNull null
            val distractors = selectedEntries.asSequence()
                .filterIndexed { otherIndex, other -> otherIndex != index && other.answer.isNotBlank() }
                .map { optionText(it.answer) }
                .filter { it != correct }
                .distinct()
                .take(3)
                .toList()
            if (distractors.size != 3) return@mapIndexedNotNull null
            QuizQuestion(entry, (distractors + correct).shuffled(random), correct)
        }.shuffled(random)
    }
}
