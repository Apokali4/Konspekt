package ru.apokali4.konspekt

import kotlin.random.Random
import ru.apokali4.konspekt.data.StudyEntry

data class QuizQuestion(
    val source: StudyEntry,
    val options: List<String>,
    val correctAnswer: String
)

object QuizGenerator {
    private const val MAX_OPTION_LENGTH = 43

    private val headingPattern = Regex(
        """^(Классификация(?:\s+.*)?|Виды доз|Показания|Характеристика|Правила выписывания|Основные эффекты|Общее|Механизм действия)[:.]?$""",
        RegexOption.IGNORE_CASE
    )

    private fun optionText(answer: String): String {
        val lines = answer.replace("\r", "").lines()
            .map { it.trim().replace(Regex("""^(?:[-•]|\d+[.)])\s*"""), "") }
            .filter { it.isNotBlank() }
        val candidates = lines.map { line ->
            line.replace(
                Regex("""^\([^)]*как в вопросе[^)]*\):\s*""", RegexOption.IGNORE_CASE),
                ""
            ).trim()
        }.filter { it.isNotBlank() && !headingPattern.matches(it) }

        val first = candidates.firstOrNull().orEmpty()
        if (first.isBlank()) return ""
        var sentence = first.split(Regex("""(?<=[.!?])\s+""")).first().trim()
        sentence = sentence
            .replace("Фармакология — наука о взаимодействии лекарственных веществ с организмом", "Фармакология изучает действие лекарств на организм")
            .replace("Фармакология — это наука о взаимодействии лекарственных веществ с организмом", "Фармакология изучает действие лекарств на организм")
            .replace("лекарственных веществ", "лекарств")
            .replace(" — это ", " — ")
            .replace("введенного в организм", "в организме")
            .replace("введённого в организм", "в организме")
            .replace("средства, которые повышают", "средства, повышающие")
            .replace("средства, которые усиливают", "средства, усиливающие")
            .replace(Regex("\\s+"), " ")
            .trim()

        if (sentence.length > MAX_OPTION_LENGTH) {
            val clause = sentence.split(Regex("""[,;:]|\s+и\s+""")).first().trim()
            sentence = if (clause.length in 18 until MAX_OPTION_LENGTH) clause else (if (clause.length >= MAX_OPTION_LENGTH) clause else sentence).take(MAX_OPTION_LENGTH - 1).substringBeforeLast(' ')
        }
        sentence = sentence.trimEnd(',', ';', ':', '—', '-', ' ')
        if (sentence.isBlank()) return ""
        if (sentence.length > MAX_OPTION_LENGTH) {
            sentence = sentence.take(MAX_OPTION_LENGTH - 1).substringBeforeLast(' ').trimEnd(',', ';', ':', '—', '-')
        }
        return sentence.removeSuffix(".") + "."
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
                .toList()
                .shuffled(random)
                .take(3)
            if (distractors.size != 3) return@mapIndexedNotNull null
            QuizQuestion(entry, (distractors + correct).shuffled(random), correct)
        }.shuffled(random)
    }
}
