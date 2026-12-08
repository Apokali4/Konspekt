package ru.apokali4.konspekt.speech

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import android.widget.Toast
import com.github.csukuangfj.piper.phonemize.piperPhonemizeInitialize
import com.github.csukuangfj.piper.phonemize.piperPhonemizeText
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Offline Russian speech: Sherpa-ONNX VITS + Piper phonemizer.
 * The Kat580 model is loaded directly from APK assets through Sherpa-ONNX AssetManager.
 * No model extraction, persistent copy, or network access is required.
 */
class SpeechController(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val engineMutex = Mutex()

    private val readyState = androidx.compose.runtime.mutableStateOf(false)
    private val activeIdState = androidx.compose.runtime.mutableStateOf<String?>(null)
    private val loadingState = androidx.compose.runtime.mutableStateOf(false)
    private val unavailableState = androidx.compose.runtime.mutableStateOf(false)

    val ready: Boolean get() = readyState.value
    val activeId: String? get() = activeIdState.value
    val loading: Boolean get() = loadingState.value
    val unavailable: Boolean get() = unavailableState.value

    @Volatile private var tts: OfflineTts? = null
    @Volatile private var activeTrack: AudioTrack? = null
    private var speechJob: Job? = null
    @Volatile private var generation = 0L

    init {
        synchronized(legacyCleanupLock) {
            if (!legacySpeechDataCleaned) {
                runCatching {
                    cleanupLegacySpeechData(appContext.filesDir, appContext.cacheDir)
                }.onSuccess { removed ->
                    legacySpeechDataCleaned = true
                    if (removed.isNotEmpty()) {
                        Log.i(TAG, "Removed legacy speech data: " + removed.joinToString())
                    }
                }.onFailure { failure ->
                    Log.w(TAG, "Could not remove legacy speech data", failure)
                }
            }
        }
    }

    fun toggle(id: String, text: String) {
        if (text.isBlank()) return
        if (activeIdState.value == id) {
            stop()
            return
        }

        stop()
        val requestGeneration = generation
        activeIdState.value = id
        unavailableState.value = false
        loadingState.value = true
        Log.i(TAG, "Speech requested: id=$id, chars=${text.length}")

        speechJob = scope.launch {
            try {
                val chunks = splitForSpeech(text)
                check(chunks.isNotEmpty()) { "Нет текста для озвучки" }
                Log.i(TAG, "Speech text prepared: ${chunks.size} chunk(s)")
                for (chunk in chunks) {
                    if (requestGeneration != generation) break
                    val audio = engineMutex.withLock {
                        withContext(Dispatchers.Default) {
                            val engine = getOrCreateEngine()
                            val modelLanguage = engine.lang()
                            val language = resolvePiperLanguage(modelLanguage)
                            Log.i(TAG, "Piper language: model='$modelLanguage', selected='$language'")
                            val phonemes = piperPhonemizeText(chunk, language)
                                ?: error("Piper не смог преобразовать русский текст в фонемы (язык: $language)")
                            val codepoints = try {
                                Array(phonemes.numSentences) { index -> phonemes.getPhonemes(index) }
                                    .filter { it.isNotEmpty() }
                                    .toTypedArray()
                            } finally {
                                phonemes.close()
                            }
                            check(codepoints.isNotEmpty()) {
                                "Piper вернул пустую последовательность фонем"
                            }
                            engine.generateWithConfig(
                                text = "",
                                config = GenerationConfig(phonemeCodepoints = codepoints)
                            ).also { generated ->
                                check(generated.samples.isNotEmpty()) { "Sherpa-ONNX не сгенерировал аудиосэмплы" }
                                check(generated.sampleRate > 0) { "Sherpa-ONNX вернул неверную частоту аудио" }
                            }
                        }
                    }
                    readyState.value = true
                    loadingState.value = false
                    if (requestGeneration != generation) break
                    withContext(Dispatchers.IO) { playSamples(audio.samples, audio.sampleRate, requestGeneration) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                if (requestGeneration == generation) {
                    unavailableState.value = true
                    Log.e(TAG, "Offline speech failed", failure)
                    val reason = failure.message?.takeIf { it.isNotBlank() } ?: failure.javaClass.simpleName
                    Log.e(TAG, "Kat580 diagnostic: $reason", failure)
                    Toast.makeText(appContext, "Озвучка Kat580: $reason", Toast.LENGTH_LONG).show()
                }
            } finally {
                if (requestGeneration == generation) {
                    activeIdState.value = null
                    loadingState.value = false
                }
            }
        }
    }

    fun stop() {
        generation += 1
        speechJob?.cancel()
        speechJob = null
        activeIdState.value = null
        loadingState.value = false
        val track = activeTrack
        activeTrack = null
        if (track != null) {
            runCatching { track.pause() }
            runCatching { track.flush() }
            runCatching { track.release() }
        }
    }

    fun shutdown() {
        stop()
        scope.cancel()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            engineMutex.withLock {
                runCatching { tts?.release() }
                tts = null
            }
        }
    }

    private fun getOrCreateEngine(): OfflineTts {
        tts?.let { return it }
        if (!processPhonemizerInitialized) {
            synchronized(phonemizerInitializationLock) {
                if (!processPhonemizerInitialized) {
                    Log.i(TAG, "Initializing Piper phonemizer")
                    val sampleRate = piperPhonemizeInitialize(appContext)
                    check(sampleRate > 0) {
                        "Piper не смог инициализировать espeak-ng-data (код: $sampleRate)"
                    }
                    processPhonemizerInitialized = true
                    Log.i(TAG, "Piper phonemizer initialized: sampleRate=$sampleRate")
                }
            }
        }

        val modelAsset = "$MODEL_ASSET_DIRECTORY/ru_RU-kat580-medium.onnx"
        val tokensAsset = "$MODEL_ASSET_DIRECTORY/tokens.txt"

        Log.i(TAG, "Initializing Sherpa-ONNX Kat580 directly from APK assets")
        return OfflineTts(
            assetManager = appContext.assets,
            config = OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    vits = OfflineTtsVitsModelConfig(
                        model = modelAsset,
                        tokens = tokensAsset
                    ),
                    numThreads = 2,
                    provider = "cpu"
                )
            )
        ).also {
            tts = it
            Log.i(TAG, "Sherpa-ONNX Kat580 engine initialized")
        }
    }

    private fun playSamples(samples: FloatArray, sampleRate: Int, requestGeneration: Long) {
        if (samples.isEmpty() || requestGeneration != generation) return
        val minimumBuffer = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_FLOAT
        ).coerceAtLeast(8_192)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .build()
            )
            .setBufferSizeInBytes(minimumBuffer)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        check(track.state == AudioTrack.STATE_INITIALIZED) { "Не удалось открыть аудиовыход" }
        activeTrack = track
        try {
            track.play()
            var offset = 0
            while (offset < samples.size && requestGeneration == generation) {
                val count = minOf(4_096, samples.size - offset)
                val written = track.write(samples, offset, count, AudioTrack.WRITE_BLOCKING)
                check(written > 0) { "Аудиовыход вернул ошибку: $written" }
                offset += written
            }
            while (requestGeneration == generation && track.playbackHeadPosition.toLong() < offset.toLong()) {
                Thread.sleep(20)
            }
        } finally {
            if (activeTrack === track) activeTrack = null
            runCatching { track.pause() }
            runCatching { track.flush() }
            runCatching { track.release() }
        }
    }

    companion object {
        private const val TAG = "KonspektSpeech"
        private const val MODEL_ASSET_DIRECTORY = "tts/kat580"
        private val phonemizerInitializationLock = Any()
        private val legacyCleanupLock = Any()

        @Volatile
        private var processPhonemizerInitialized = false

        @Volatile
        private var legacySpeechDataCleaned = false
    }
}
