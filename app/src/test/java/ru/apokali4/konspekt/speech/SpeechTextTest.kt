package ru.apokali4.konspekt.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SpeechTextTest {
    @Test
    fun studyEntrySpeechContainsQuestionAnswerAndRecipe() {
        val spoken = buildStudyEntrySpeechText("4", "Виды рецептурных бланков", "Существует четыре типа бланков", "Rp.: Tab. Morphini")
        assertTrue(spoken.contains("Вопрос 4"))
        assertTrue(spoken.contains("Виды рецептурных бланков"))
        assertTrue(spoken.contains("Существует четыре типа бланков"))
        assertTrue(spoken.contains("Rp.: Tab. Morphini"))
    }

    @Test
    fun studyEntrySpeechDoesNotIncludeQuizOptions() {
        val spoken = buildStudyEntrySpeechText("1", "Предмет фармакологии", "Наука о лекарствах")
        assertFalse(spoken.contains("отвлекающий вариант"))
        assertFalse(spoken.contains("вариант ответа"))
    }

    @Test
    fun quizSpeechReadsQuestionAndEveryOptionInOrder() {
        val spoken = buildQuizSpeechText("Что изучает фармакология?", listOf("Лекарства", "Анатомию", "Генетику", "Микробы"))
        assertTrue(spoken.indexOf("Что изучает") < spoken.indexOf("Вариант 1"))
        assertTrue(spoken.contains("Вариант 4. Микробы"))
    }

    @Test
    fun lectureSpeechIncludesItsFullText() {
        assertTrue(buildLectureSpeechText("Лекция 1", "Полный текст лекции").contains("Полный текст лекции"))
    }

    @Test
    fun russianLocaleIsMappedToPiperEspeakVoiceId() {
        assertEquals("ru", resolvePiperLanguage("ru_RU"))
        assertEquals("ru", resolvePiperLanguage("ru-ru"))
        assertEquals("ru", resolvePiperLanguage("rus"))
        assertEquals("ru", resolvePiperLanguage("Russian"))
    }

    @Test
    fun missingModelLanguageFallsBackToRussianPiperVoice() {
        assertEquals("ru", resolvePiperLanguage(""))
        assertEquals("ru", resolvePiperLanguage("   "))
    }

    @Test
    fun longSpeechTextIsSplitWithoutDroppingWords() {
        val source = "слово ".repeat(600).trim()
        val chunks = splitForSpeech(source, maxLength = 100)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 100 })
        assertTrue(chunks.joinToString(" ") == source)
    }

    @Test
    fun blankSpeechTextProducesNoChunks() {
        assertTrue(splitForSpeech("   \n  ").isEmpty())
    }

    @Test
    fun excessiveNewlinesAreNormalizedAsActualLineBreaks() {
        assertEquals("Первая\n\nВторая", splitForSpeech("Первая\n\n\nВторая").single())
    }


    @Test
    fun legacySpeechCleanupRemovesDmitriAndKat580AndPreservesIrinaAndLibraryData() {
        val root = Files.createTempDirectory("konspekt-speech-cleanup").toFile()
        try {
            val filesDir = File(root, "files").apply { mkdirs() }
            val cacheDir = File(root, "cache").apply { mkdirs() }
            val retiredKat580 = File(filesDir, "tts/kat580/voice.onnx").apply {
                parentFile?.mkdirs()
                writeText("retired model")
            }
            val stagingKat580 = File(filesDir, "tts/.kat580-staging/partial.onnx").apply {
                parentFile?.mkdirs()
                writeText("partial model")
            }
            val retiredDmitri = File(filesDir, "tts/dmitri/voice.onnx").apply {
                parentFile?.mkdirs()
                writeText("active model")
            }
            val oldArchive = File(cacheDir, "kat580-medium.tar.bz2").apply { writeText("old archive") }
            val oldDmitriArchive = File(cacheDir, "dmitri-int8.tar.bz2").apply { writeText("old dmitri archive") }
            val activeIrina = File(filesDir, "tts/irina/voice.onnx").apply { parentFile?.mkdirs(); writeText("active irina model") }
            val unrelatedCache = File(cacheDir, "cover.jpg").apply { writeText("keep") }
            val libraryDatabase = File(filesDir, "library.sqlite3").apply { writeText("keep") }

            val removed = cleanupLegacySpeechData(filesDir, cacheDir)

            assertTrue(removed.contains("files/tts/kat580"))
            assertTrue(removed.contains("files/tts/.kat580-staging"))
            assertTrue(removed.contains("cache/kat580-medium.tar.bz2"))
            assertTrue(removed.contains("files/tts/dmitri"))
            assertTrue(removed.contains("cache/dmitri-int8.tar.bz2"))
            assertFalse(retiredKat580.exists())
            assertFalse(stagingKat580.exists())
            assertFalse(oldArchive.exists())
            assertFalse(oldDmitriArchive.exists())
            assertFalse(retiredDmitri.exists())
            assertTrue(activeIrina.exists())
            assertTrue(unrelatedCache.exists())
            assertTrue(libraryDatabase.exists())
        } finally {
            root.deleteRecursively()
        }
    }
}
