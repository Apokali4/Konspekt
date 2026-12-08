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
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Offline Russian speech: Sherpa-ONNX VITS + Piper phonemizer.
 * The voice archive is downloaded once into app-private storage; no cloud TTS
 * service and no Android system voice pack are used.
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
        val archive = File(appContext.cacheDir, "kat580-medium.tar.bz2")
        val root = File(appContext.filesDir, "tts")
        val staging = File(root, ".kat580-staging")
        val target = File(root, "kat580")
        root.mkdirs()
        try {
            val apiFailure = runCatching {
                val assetId = resolveVoiceAssetId()
                downloadArchive(
                    url = "$GITHUB_API/releases/assets/$assetId",
                    archive = archive,
                    accept = "application/octet-stream"
                )
            }.exceptionOrNull()
            if (apiFailure != null) {
                Log.w(TAG, "Kat580 asset API failed; trying the public release URL", apiFailure)
                runCatching {
                    downloadArchive(
                        url = "$GITHUB_RELEASES/$RELEASE_TAG/$MODEL_ASSET_NAME",
                        archive = archive,
                        accept = null
                    )
                }.getOrElse { directFailure ->
                    throw IllegalStateException(
                        "Kat580: API ${apiFailure.message}; прямое скачивание ${directFailure.message}",
                        directFailure
                    )
                }
            }
            Log.i(TAG, "Voice archive downloaded: ${archive.length()} bytes")
            staging.deleteRecursively()
            staging.mkdirs()
            extractModelArchive(archive, staging)
            check(staging.listFiles()?.any {
                it.isFile && it.extension.equals("onnx", ignoreCase = true) &&
                    !it.name.startsWith("._") && it.length() > MIN_MODEL_BYTES
            } == true) { "В архиве Kat580 нет корректной ONNX-модели" }
            check(File(staging, "tokens.txt").let { it.isFile && it.length() > 100L }) {
                "В архиве Kat580 отсутствует tokens.txt"
            }

            val modelFile = staging.listFiles()?.firstOrNull {
                it.isFile && it.extension.equals("onnx", ignoreCase = true) && !it.name.startsWith("._")
            } ?: error("В архиве Kat580 отсутствует ONNX-модель")
            val expectedHash = File(staging, "model.sha256").readText().trim()
            check(expectedHash.matches(Regex("[0-9a-f]{64}")) && sha256(modelFile) == expectedHash) {
                "Контрольная сумма модели Kat580 не совпала"
            }

            val backup = File(root, ".kat580-old")
            backup.deleteRecursively()
            if (target.exists()) check(target.renameTo(backup)) { "Не удалось сохранить прежнюю модель" }
            if (!staging.renameTo(target)) {
                if (backup.exists()) backup.renameTo(target)
                error("Не удалось установить голосовую модель")
            }
            backup.deleteRecursively()
            File(root, "dmitri").deleteRecursively()
        } finally {
            archive.delete()
            staging.deleteRecursively()
        }
    }

    private fun downloadArchive(url: String, archive: File, accept: String?) {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 300_000
            instanceFollowRedirects = true
            requestMethod = "GET"
            setRequestProperty("User-Agent", "Konspekt-Android")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            if (accept != null) setRequestProperty("Accept", accept)
        }
        try {
            connection.connect()
            val status = connection.responseCode
            if (status !in 200..299) {
                val body = runCatching {
                    connection.errorStream?.bufferedReader()?.use { it.readText() }
                }.getOrNull()
                error(formatVoiceHttpFailure("Загрузка Kat580", status, body))
            }
            connection.inputStream.use { input ->
                archive.outputStream().buffered().use { output -> input.copyTo(output) }
            }
            check(archive.length() > MIN_MODEL_BYTES) {
                "Сервер вернул пустой или неполный архив Kat580 (${archive.length()} байт)"
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun resolveVoiceAssetId(): Long {
        val metadataConnection = (URL("$GITHUB_API/releases/tags/$RELEASE_TAG").openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            requestMethod = "GET"
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "Konspekt-Android")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
        try {
            metadataConnection.connect()
            val status = metadataConnection.responseCode
            if (status !in 200..299) {
                val body = runCatching {
                    metadataConnection.errorStream?.bufferedReader()?.use { it.readText() }
                }.getOrNull()
                error(formatVoiceHttpFailure("Поиск голоса Kat580", status, body))
            }
            val release = metadataConnection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
            val assets = release.getJSONArray("assets")
            for (index in 0 until assets.length()) {
                val asset = assets.getJSONObject(index)
                if (asset.optString("name") == MODEL_ASSET_NAME) {
                    return asset.getLong("id")
                }
            }
            error("В релизе отсутствует архив голоса Kat580")
        } finally {
            metadataConnection.disconnect()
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
        private const val MODEL_DIRECTORY = "tts/kat580"
        private const val MIN_MODEL_BYTES = 1_000_000L
        private const val GITHUB_API = "https://api.github.com/repos/Apokali4/Konspekt"
        private const val GITHUB_RELEASES = "https://github.com/Apokali4/Konspekt/releases/download"
        private const val RELEASE_TAG = "latest-apk"
        private const val MODEL_ASSET_NAME = "kat580-medium.tar.bz2"
    }
}
