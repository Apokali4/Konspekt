package ru.apokali4.konspekt.speech

import java.io.File

/**
 * Removes only the retired Kat580 model and its temporary download files.
 * The original Dmitri model directory is deliberately preserved.
 */
internal fun cleanupLegacySpeechData(filesDir: File, cacheDir: File): List<String> {
    val removed = mutableListOf<String>()
    listOf("tts/kat580", "tts/.kat580-staging", "tts/.kat580-old").forEach { relativePath ->
        val legacyPath = File(filesDir, relativePath)
        if (legacyPath.exists()) {
            check(legacyPath.deleteRecursively() || !legacyPath.exists()) {
                "Could not remove retired speech data: $relativePath"
            }
            removed += "files/$relativePath"
        }
    }

    val archive = File(cacheDir, "kat580-medium.tar.bz2")
    if (archive.exists()) {
        check(archive.delete() || !archive.exists()) {
            "Could not remove retired Kat580 archive"
        }
        removed += "cache/kat580-medium.tar.bz2"
    }
    return removed
}
