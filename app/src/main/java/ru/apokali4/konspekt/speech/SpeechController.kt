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
import java.io.File
import java.security.MessageDigest

/**
 * Offline Russian speech: Sherpa-ONNX VITS + Piper phonemizer.
 * The Kat580 model is bundled inside the APK and copied to app-private storage
 * on first use. Playback and synthesis never require network access.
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
    private var phonemizerInitialized = false
    private var speechJob: Job? = null
    @Volatile private var generation = 0L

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
                if (!isModelComplete()) {
                    loadingState.value = true
                    withContext(Dispatchers.IO) { downloadAndInstallModel() }
                }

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
                            } finally {
                                phonemes.close()
                            }
                            check(codepoints.isNotEmpty() && codepoints.all { it.isNotEmpty() }) {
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
        if (!phonemizerInitialized) {
            piperPhonemizeInitialize(appContext)
            phonemizerInitialized = true
        }

        val modelDir = File(appContext.filesDir, MODEL_DIRECTORY)
        val model = modelDir.listFiles()
            ?.firstOrNull { it.isFile && it.extension.equals("onnx", ignoreCase = true) && !it.name.startsWith("._") }
            ?: error("Файл голосовой модели Kat580 не найден")
        val tokens = File(modelDir, "tokens.txt")
        check(tokens.isFile) { "В архиве голоса отсутствует tokens.txt" }

        Log.i(TAG, "Initializing Sherpa-ONNX voice model: ${model.name}")
        return OfflineTts(
            config = OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    vits = OfflineTtsVitsModelConfig(
                        model = model.absolutePath,
                        tokens = tokens.absolutePath
                    ),
                    numThreads = 2,
                    provider = "cpu"
                )
            )
        ).also { tts = it }
    }

    private fun isModelComplete(): Boolean {
        val dir = File(appContext.filesDir, MODEL_DIRECTORY)
        return dir.listFiles()?.any {
            it.isFile && it.extension.equals("onnx", ignoreCase = true) &&
                !it.name.startsWith("._") && it.length() > MIN_MODEL_BYTES
        } == true && File(dir, "tokens.txt").let { it.isFile && it.length() > 100L } && File(dir, "model.sha256").isFile
    }

    private fun downloadAndInstallModel() {
        val root = File(appContext.filesDir, "tts")
        val staging = File(root, ".kat580-staging")
        val target = File(root, "kat580")
        root.mkdirs()
        staging.deleteRecursively()
        check(staging.mkdirs()) { "Не удалось создать каталог голосовой модели" }
        try {
            copyBundledAsset("tts/kat580/ru_RU-kat580-medium.onnx", File(staging, "ru_RU-kat580-medium.onnx"))
            copyBundledAsset("tts/kat580/tokens.txt", File(staging, "tokens.txt"))
            copyBundledAsset("tts/kat580/model.sha256", File(staging, "model.sha256"))
            check(File(staging, "ru_RU-kat580-medium.onnx").length() > MIN_MODEL_BYTES) {
                "В APK отсутствует полноценная модель Kat580"
            }
            val modelFile = File(staging, "ru_RU-kat580-medium.onnx")
            val expectedHash = File(staging, "model.sha256").readText().trim()
            check(expectedHash.matches(Regex("[0-9a-f]{64}")) && sha256(modelFile) == expectedHash) {
                "Контрольная сумма встроенной модели Kat580 не совпала"
            }
            check(File(staging, "tokens.txt").length() > 100L) {
                "Во встроенном пакете Kat580 отсутствует tokens.txt"
            }
            val backup = File(root, ".kat580-old")
            backup.deleteRecursively()
            if (target.exists()) check(target.renameTo(backup)) { "Не удалось сохранить прежнюю модель" }
            if (!staging.renameTo(target)) {
                if (backup.exists()) backup.renameTo(target)
                error("Не удалось установить встроенную голосовую модель")
            }
            backup.deleteRecursively()
            File(root, "dmitri").deleteRecursively()
            Log.i(TAG, "Bundled Kat580 model installed offline: ${File(target, modelFile.name).length()} bytes")
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun copyBundledAsset(assetPath: String, destination: File) {
        destination.parentFile?.mkdirs()
        appContext.assets.open(assetPath).buffered().use { input ->
            destination.outputStream().buffered().use { output -> input.copyTo(output) }
        }
        check(destination.isFile && destination.length() > 0L) {
            "Не удалось скопировать встроенный файл Kat580: $assetPath"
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

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
    }

    companion object {
        private const val TAG = "KonspektSpeech"
        private const val MODEL_DIRECTORY = "tts/kat580"
        private const val MIN_MODEL_BYTES = 1_000_000L
    }
}
