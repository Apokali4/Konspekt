package ru.apokali4.konspekt.speech

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

class SpeechController(context: Context) : TextToSpeech.OnInitListener {
    private val engine = TextToSpeech(context.applicationContext, this)
    var ready by androidx.compose.runtime.mutableStateOf(false)
        private set
    var activeId by androidx.compose.runtime.mutableStateOf<String?>(null)
        private set
    var unavailable by androidx.compose.runtime.mutableStateOf(false)
        private set

    init {
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) {
                if (utteranceId?.endsWith(":last") == true && activeId != null) activeId = null
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { activeId = null }
            override fun onError(utteranceId: String?, errorCode: Int) { activeId = null }
        })
    }

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            unavailable = true
            return
        }
        val languageStatus = engine.setLanguage(Locale.forLanguageTag("ru-RU"))
        ready = languageStatus != TextToSpeech.LANG_MISSING_DATA &&
            languageStatus != TextToSpeech.LANG_NOT_SUPPORTED
        unavailable = !ready
        engine.setSpeechRate(0.94f)
        engine.setPitch(1.0f)
    }

    fun toggle(id: String, text: String) {
        if (!ready || text.isBlank()) return
        if (activeId == id) { stop(); return }
        engine.stop()
        activeId = id
        val chunks = splitForSpeech(text)
        chunks.forEachIndexed { index, chunk ->
            val utteranceId = if (index == chunks.lastIndex) "$id:last" else "$id:$index"
            val queueMode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            if (engine.speak(chunk, queueMode, null, utteranceId) == TextToSpeech.ERROR) activeId = null
        }
    }

    fun stop() { engine.stop(); activeId = null }
    fun shutdown() { stop(); engine.shutdown() }

    private fun splitForSpeech(text: String, maxLength: Int = 3000): List<String> {
        val normalized = text.replace(Regex("[\\t ]+"), " ")
            .replace(Regex("\\n{3,}"), "\\n\\n").trim()
        if (normalized.length <= maxLength) return listOf(normalized)
        val sentences = normalized.split(Regex("(?<=[.!?;])\\s+"))
        val chunks = mutableListOf<String>()
        var current = StringBuilder()
        for (sentence in sentences) {
            var remaining = sentence
            while (remaining.length > maxLength) {
                if (current.isNotEmpty()) { chunks += current.toString(); current = StringBuilder() }
                val splitAt = remaining.lastIndexOf(' ', maxLength).takeIf { it > 0 } ?: maxLength
                chunks += remaining.substring(0, splitAt).trim()
                remaining = remaining.substring(splitAt).trim()
            }
            if (current.isNotEmpty() && current.length + remaining.length + 1 > maxLength) {
                chunks += current.toString(); current = StringBuilder()
            }
            if (remaining.isNotBlank()) {
                if (current.isNotEmpty()) current.append(' ')
                current.append(remaining)
            }
        }
        if (current.isNotEmpty()) chunks += current.toString()
        return chunks
    }
}
