package ru.apokali4.konspekt.speech

fun buildStudyEntrySpeechText(number: String, question: String, answer: String, recipe: String = ""): String =
    buildString {
        append("Вопрос ").append(number).append(". ").append(question.trim())
        if (answer.isNotBlank()) append(". Ответ. ").append(answer.trim())
        if (recipe.isNotBlank()) append(". Рецепт на латинском. ").append(recipe.trim())
    }

fun buildLectureSpeechText(title: String, text: String): String =
    listOf(title.trim(), text.trim()).filter { it.isNotBlank() }.joinToString(". ")

fun buildGlossarySpeechText(term: String, definition: String): String =
    listOf(term.trim(), definition.trim()).filter { it.isNotBlank() }.joinToString(". ")

fun buildQuizSpeechText(question: String, options: List<String>): String =
    buildString {
        append(question.trim())
        options.forEachIndexed { index, option ->
            if (option.isNotBlank()) append(". Вариант ").append(index + 1).append(". ").append(option.trim())
        }
    }
