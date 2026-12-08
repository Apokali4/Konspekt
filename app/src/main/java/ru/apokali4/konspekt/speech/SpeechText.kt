package ru.apokali4.konspekt.speech

fun buildStudyEntrySpeechText(number: String, question: String, answer: String, recipe: String = ""): String =
    buildString {
        append("Вопрос ").append(number).append(". ").append(question.trim())
        if (answer.isNotBlank()) append(". Ответ. ").append(answer.trim())
        if (recipe.isNotBlank()) append(". Рецепт на латинском. ").append(recipe.trim())
    }

fun buildLectureSpeechText(title: String, text: String): String =
    listOf(title.trim(), text.trim()).filter { it.isNotBlank() }.joinToString(". ")

fun buildQuizSpeechText(question: String, options: List<String>): String =
    buildString {
        append(question.trim())
        options.forEachIndexed { index, option ->
            if (option.isNotBlank()) append(". Вариант ").append(index + 1).append(". ").append(option.trim())
        }
    }

/** Piper eSpeak expects the short voice id ("ru"), not locale tags ("ru_RU"). */
internal fun resolvePiperLanguage(modelLanguage: String, fallback: String = "ru"): String {
    val normalized = modelLanguage.trim().lowercase().replace('_', '-')
    return when {
        normalized.isBlank() -> fallback
        normalized == "rus" || normalized == "russian" || normalized == "ru" || normalized.startsWith("ru-") -> "ru"
        else -> normalized
    }
}

/** Splits long passages into bounded synthesis requests without dropping words. */
internal fun splitForSpeech(text: String, maxLength: Int = 1_200): List<String> {
    require(maxLength > 0) { "maxLength must be positive" }
    val normalized = text.replace(Regex("[\\t ]+"), " ")
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()
    if (normalized.isBlank()) return emptyList()
    if (normalized.length <= maxLength) return listOf(normalized)

    val chunks = mutableListOf<String>()
    var current = StringBuilder()

    fun flushCurrent() {
        if (current.isNotEmpty()) {
            chunks += current.toString()
            current = StringBuilder()
        }
    }

    val sentences = normalized.split(Regex("(?<=[.!?;:])\\s+"))
    for (sentence in sentences) {
        var remaining = sentence
        while (remaining.length > maxLength) {
            flushCurrent()
            val splitAt = remaining.lastIndexOf(' ', maxLength).takeIf { it > 0 } ?: maxLength
            chunks += remaining.substring(0, splitAt).trim()
            remaining = remaining.substring(splitAt).trim()
        }
        if (remaining.isNotBlank()) {
            if (current.isNotEmpty() && current.length + remaining.length + 1 > maxLength) {
                flushCurrent()
            }
            if (current.isNotEmpty()) current.append(' ')
            current.append(remaining)
        }
    }
    flushCurrent()
    return chunks
}

/** Keeps HTTP diagnostics short enough for an Android toast without losing the server reason. */
internal fun formatVoiceHttpFailure(operation: String, status: Int, responseBody: String?): String {
    val detail = responseBody.orEmpty().replace(Regex("\\s+"), " ").trim().take(180)
    return if (detail.isBlank()) "$operation: HTTP $status" else "$operation: HTTP $status ($detail)"
}
