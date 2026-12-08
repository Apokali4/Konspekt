package ru.apokali4.konspekt.speech

import java.io.File

/**
 * Removes the retired Dmitri and Kat580 model directories and temporary archives.
 */
internal fun cleanupLegacySpeechData(filesDir: File, cacheDir: File): List<String> {
    val removed = mutableListOf<String>()
    listOf("tts/dmitri", "tts/.dmitri-staging", "tts/.dmitri-old", "tts/kat580", "tts/.kat580-staging", "tts/.kat580-old").forEach { relativePath ->
        val legacyPath = File(filesDir, relativePath)
        if (legacyPath.exists()) {
            check(legacyPath.deleteRecursively() || !legacyPath.exists()) {
                "Could not remove retired speech data: $relativePath"
            }
            removed += "files/$relativePath"
        }
    }

    listOf("dmitri-int8.tar.bz2", "kat580-medium.tar.bz2").forEach { archiveName ->
        val archive = File(cacheDir, archiveName)
        if (archive.exists()) {
            check(archive.delete() || !archive.exists()) {
                "Could not remove retired speech archive: $archiveName"
            }
            removed += "cache/$archiveName"
        }
    }
    return removed
}
