package ru.apokali4.konspekt.speech

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.mutableStateOf

/**
 * Temporary UI-compatible controller. The retired Piper/Irina/Sherpa engine
 * has been removed; Mat-TTS Android inference must replace this shell.
 */
class SpeechController(context: Context) {
    private val appContext = context.applicationContext
    private val readyState = mutableStateOf(false)
    private val activeIdState = mutableStateOf<String?>(null)
    private val loadingState = mutableStateOf(false)
    private val unavailableState = mutableStateOf(true)

    val ready: Boolean get() = readyState.value
    val activeId: String? get() = activeIdState.value
    val loading: Boolean get() = loadingState.value
    val unavailable: Boolean get() = unavailableState.value

    fun preload() { unavailableState.value = true }

    fun toggle(id: String, text: String) {
        if (text.isNotBlank()) Toast.makeText(appContext, "Mat-TTS ещё не подключён", Toast.LENGTH_LONG).show()
    }

    fun stop() {
        activeIdState.value = null
        loadingState.value = false
    }

    fun shutdown() { stop() }
}
