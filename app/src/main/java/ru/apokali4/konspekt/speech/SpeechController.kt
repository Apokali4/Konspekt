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
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.security.MessageDigest

/**
 * Offline Russian speech: Sherpa-ONNX VITS + Piper phonemizer.
 * The verified Dmitri voice archive is bundled in APK assets and installed
 * into app-private storage on first use. Runtime network access is not used.
 */
class SpeechController(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val engineMutex = Mutex()
    private val preparationMutex = Mutex()
    @Volatile private var runtimePrepared = false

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

    /**
     * Warm the bundled offline voice once while the app startup screen is visible.
     * The same controller and native engine are retained across study screens.
     */
    fun preload() {
        if (runtimePrepared) return
        scope.launch {
            try {
                prepareRuntime()
                readyState.value = true
                unavailableState.value = false
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Throwable) {
                unavailableState.value = true
                Log.e(TAG, "Offline speech preload failed", failure)
            }
        }
    }

    private suspend fun prepareRuntime() {
        preparationMutex.withLock {
            if (runtimePrepared) return
            withContext(Dispatchers.IO) {
                cleanupLegacySpeechData(appContext.filesDir, appContext.cacheDir)
                if (!isModelComplete()) downloadAndInstallModel()
            }
            engineMutex.withLock {
                withContext(Dispatchers.Default) { getOrCreateEngine() }
            }
            runtimePrepared = true
            readyState.value = true
            Log.i(TAG, "Offline speech runtime is ready")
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
                prepareRuntime()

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
                    Toast.makeText(appContext, "Не удалось запустить озвучку: $reason", Toast.LENGTH_LONG).show()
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
                    val sampleRate = piperPhonemizeInitialize(appContext)
                    check(sampleRate > 0) {
                        "Piper не смог инициализировать espeak-ng-data (код: $sampleRate)"
                    }
                    processPhonemizerInitialized = true
                }
            }
        }

        val modelDir = File(appContext.filesDir, MODEL_DIRECTORY)
        val model = modelDir.listFiles()
            ?.firstOrNull { it.isFile && it.extension.equals("onnx", ignoreCase = true) && !it.name.startsWith("._") }
            ?: error("Файл голосовой модели Дмитрий не найден")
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
        } == true && File(dir, "tokens.txt").let { it.isFile && it.length() > 100L }
    }

    private fun downloadAndInstallModel() {
        val archive = File(appContext.cacheDir, "dmitri-int8.tar.bz2")
        val root = File(appContext.filesDir, "tts")
        val staging = File(root, ".dmitri-staging")
        val target = File(root, "dmitri")
        root.mkdirs()
        try {
            appContext.assets.open(MODEL_ASSET).use { input ->
                archive.outputStream().buffered().use { output -> input.copyTo(output) }
            }
            Log.i(TAG, "Bundled Dmitri voice archive copied: ${archive.length()} bytes")
            check(sha256(archive) == MODEL_SHA256) { "Контрольная сумма голоса Дмитрий не совпала" }

            staging.deleteRecursively()
            staging.mkdirs()
            extractModelArchive(archive, staging)
            check(staging.listFiles()?.any {
                it.isFile && it.extension.equals("onnx", ignoreCase = true) &&
                    !it.name.startsWith("._") && it.length() > MIN_MODEL_BYTES
            } == true) { "В архиве Дмитрий нет корректной ONNX-модели" }
            check(File(staging, "tokens.txt").let { it.isFile && it.length() > 100L }) {
                "В архиве Дмитрий отсутствует tokens.txt"
            }

            val backup = File(root, ".dmitri-old")
            backup.deleteRecursively()
            if (target.exists()) check(target.renameTo(backup)) { "Не удалось сохранить прежнюю модель" }
            if (!staging.renameTo(target)) {
                if (backup.exists()) backup.renameTo(target)
                error("Не удалось установить голосовую модель")
            }
            backup.deleteRecursively()
        } finally {
            archive.delete()
            staging.deleteRecursively()
        }
    }

    private fun extractModelArchive(archive: File, target: File) {
        val canonicalTarget = target.canonicalFile
        BZip2CompressorInputStream(BufferedInputStream(archive.inputStream())).use { bzip ->
            TarArchiveInputStream(bzip).use { tar ->
                var entry = tar.nextEntry
                while (entry != null) {
                    val relative = entry.name.substringAfter('/', "")
                    if (relative.isNotBlank() && !relative.startsWith("espeak-ng-data/")) {
                        val output = File(target, relative)
                        val canonicalOutput = output.canonicalFile
                        check(
                            canonicalOutput.path == canonicalTarget.path ||
                                canonicalOutput.path.startsWith(canonicalTarget.path + File.separator)
                        ) { "Недопустимый путь в архиве голосовой модели" }

                        if (entry.isDirectory) {
                            output.mkdirs()
                        } else if (entry.isFile && !entry.isSymbolicLink && !entry.isLink) {
                            output.parentFile?.mkdirs()
                            output.outputStream().buffered().use { tar.copyTo(it) }
                        }
                    }
                    entry = tar.nextEntry
                }
            }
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
        private const val MODEL_DIRECTORY = "tts/dmitri"
        private const val MIN_MODEL_BYTES = 1_000_000L
        private val phonemizerInitializationLock = Any()
        @Volatile private var processPhonemizerInitialized = false
        private const val MODEL_ASSET = "dmitri-int8.tar.bz2"
        private const val MODEL_SHA256 =
            "29348a33ec521bb88ae466270d89223a0cd7bc57597e3c3581a5a4a40c81abd6"
    }
}
