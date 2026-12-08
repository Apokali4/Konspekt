package ru.apokali4.konspekt.speech

import java.io.File

/**
 * Removes only files created by the retired download-based speech engines.
 * The current Kat580 engine reads its model from APK assets and needs no app data.
 */
internal fun cleanupLegacySpeechData(filesDir: File, cacheDir: File): List<String> {
    val removed = mutableListOf<String>()
    listOf("tts", "espeak-ng-data").forEach { directoryName ->
        val legacyDirectory = File(filesDir, directoryName)
        if (legacyDirectory.exists()) {
            check(legacyDirectory.deleteRecursively() || !legacyDirectory.exists()) {
                "Could not remove legacy speech data directory: $directoryName"
            }
            removed += "files/$directoryName"
        }
    }

    listOf("dmitri-int8.tar.bz2", "kat580-medium.tar.bz2").forEach { name ->
        val archive = File(cacheDir, name)
        if (archive.exists()) {
            check(archive.delete() || !archive.exists()) {
                "Could not remove legacy TTS archive: $name"
            }
            removed += "cache/$name"
        }
    }
    return removed
}
