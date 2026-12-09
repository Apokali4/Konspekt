package ru.apokali4.konspekt.speech

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.lang.reflect.Array as ReflectArray
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/** Fully offline Mat-TTS v1 runtime. */
class SpeechController(context: Context) {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val readyState = mutableStateOf(false)
    private val activeIdState = mutableStateOf<String?>(null)
    private val loadingState = mutableStateOf(false)
    private val unavailableState = mutableStateOf(false)
    val ready: Boolean get() = readyState.value
    val activeId: String? get() = activeIdState.value
    val loading: Boolean get() = loadingState.value
    val unavailable: Boolean get() = unavailableState.value

    private var engine: MatTtsEngine? = null
    private var loadJob: Job? = null
    private var speechJob: Job? = null
    private var playback: AudioTrack? = null
    private var generation = 0

    fun preload() {
        SpeechDiagnostics.mark("preload_requested ready=$ready loading=$loading")
        if (ready || loading) return
        loadingState.value = true
        unavailableState.value = false
        loadJob = scope.launch {
            try {
                engine = withContext(Dispatchers.IO) {
                    val dir = File(app.filesDir, "mattts/onnx").apply { mkdirs() }
                    listOf("encoder_int8.onnx", "flow_int8.onnx", "vocos.onnx", "voice.json", "stress.tsv")
                        .forEach { name ->
                            val target = File(dir, name)
                            if (!target.exists() || target.length() == 0L) {
                                app.assets.open("mattts/onnx/$name").use { input ->
                                    target.outputStream().use { output -> input.copyTo(output) }
                                }
                            }
                        }
                    SpeechDiagnostics.mark("models_copied creating_onnx_sessions")
                    MatTtsEngine(dir)
                }
                SpeechDiagnostics.mark("engine_ready")
                readyState.value = true
            } catch (failure: Exception) {
                SpeechDiagnostics.recordFailure("preload", failure)
                unavailableState.value = true
                readyState.value = false
            } finally {
                loadingState.value = false
            }
        }
    }

    fun toggle(id: String, text: String) {
        if (activeId == id) { stop(); return }
        if (text.isBlank()) return
        stop()
        val token = generation
        activeIdState.value = id
        loadingState.value = true
        speechJob = scope.launch {
            try {
                SpeechDiagnostics.mark("speech_tap id=$id chars=${text.length}")
                // Keep the first tap: wait for the one-time local model initialization.
                if (!ready) {
                    preload()
                    loadJob?.join()
                }
                if (token != generation) return@launch
                check(ready && engine != null) { "Не удалось подготовить локальный голос" }
                SpeechDiagnostics.mark("synthesis_start")
                withContext(Dispatchers.Default) { play(text) }
                SpeechDiagnostics.mark("playback_finished")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                SpeechDiagnostics.recordFailure("toggle_or_playback", failure)
                unavailableState.value = true
            } finally {
                if (token == generation) {
                    activeIdState.value = null
                    loadingState.value = false
                    releasePlayback()
                }
            }
        }
    }

    /** Synthesizes and plays one bounded text fragment at a time. */
    private fun play(text: String) {
        val sampleRate = 24_000
        val minimum = AudioTrack.getMinBufferSize(
            sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(sampleRate)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(minimum * 2)
            .setTransferMode(AudioTrack.MODE_STREAM).build()
        playback = track
        SpeechDiagnostics.mark("audio_track_created state=${track.state}")
        track.play()
        SpeechDiagnostics.mark("audio_track_playing")
        checkNotNull(engine).synthesize(text) { samples ->
            val pcm = ShortArray(samples.size) { i ->
                (samples[i].coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
            }
            var offset = 0
            while (offset < pcm.size) {
                val written = track.write(pcm, offset, min(4096, pcm.size - offset))
                check(written > 0) { "Не удалось передать звук в AudioTrack" }
                offset += written
            }
        }
        track.stop()
    }

    private fun releasePlayback() {
        runCatching { playback?.pause() }
        runCatching { playback?.flush() }
        runCatching { playback?.release() }
        playback = null
    }

    fun stop() {
        generation++
        speechJob?.cancel()
        speechJob = null
        releasePlayback()
        activeIdState.value = null
        loadingState.value = false
    }

    fun shutdown() {
        stop()
        loadJob?.cancel()
        engine?.close()
        engine = null
        scope.cancel()
    }
}

internal class MatTtsEngine(private val dir: File) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val options = OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(2)
        setInterOpNumThreads(1)
        setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
        // Avoid aggressive graph rewrites on mobile CPU for the INT8 encoder.
        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
    }
    private val encoder = env.createSession(File(dir, "encoder_int8.onnx").absolutePath, options)
    private val flow = env.createSession(File(dir, "flow_int8.onnx").absolutePath, options)
    private val vocos = env.createSession(File(dir, "vocos.onnx").absolutePath, options)
    private val meta = JSONObject(File(dir, "voice.json").readText(Charsets.UTF_8))
    private val tokens = meta.getJSONObject("tokens")
    private val sampleRate = meta.optInt("sample_rate", 24_000)
    private val melCount = meta.optInt("n_mels", 100)
    private val melMean = meta.getDouble("mel_mean").toFloat()
    private val melStd = meta.getDouble("mel_std").toFloat()
    private val speaker = meta.getJSONArray("speaker_embeddings").getJSONArray(2).toFloatArray()
    private val style = meta.getJSONArray("style_embeddings").getJSONArray(0).toFloatArray()
    private val stress = HashMap<String, String>(220_000)

    init {
        File(dir, "stress.tsv").useLines { lines ->
            lines.forEach { line ->
                val pair = line.split('\t', limit = 2)
                if (pair.size == 2) stress[pair[0]] = pair[1]
            }
        }
    }

    fun synthesize(input: String, onAudioChunk: (FloatArray) -> Unit) {
        val normalized = normalize(input)
        require(normalized.any { it in 'а'..'я' || it == 'ё' }) { "Для русской озвучки нужен русский текст" }
        val stressed = Regex("[а-яё+]+").replace(normalized) { match ->
            if ('+' in match.value) match.value else stress[match.value] ?: match.value
        }
        val chunks = splitForSpeech(stressed, maxLength = 170)
        require(chunks.isNotEmpty()) { "Нет текста для синтеза" }
        val condition = FloatArray(192) { speaker[it] + style[it] }
        val random = Random(42)
        chunks.forEachIndexed { index, chunk ->
            if (index > 0) onAudioChunk(FloatArray((sampleRate * 0.22f).toInt()))
            SpeechDiagnostics.mark("synthesize_chunk index=${index + 1}/${chunks.size} chars=${chunk.length}")
            val audio = synthesizeChunk(chunk, condition, random)
            SpeechDiagnostics.mark("chunk_ready index=${index + 1} samples=${audio.size}")
            val peak = audio.maxOfOrNull { kotlin.math.abs(it) } ?: 0f
            if (peak > 1f) for (i in audio.indices) audio[i] /= peak
            onAudioChunk(audio)
        }
    }

    private fun synthesizeChunk(text: String, cond: FloatArray, random: Random): FloatArray {
        val ids = ArrayList<Long>()
        ids += 1L
        text.forEach { char ->
            if (tokens.has(char.toString())) {
                ids += tokens.getInt(char.toString()).toLong()
                ids += 1L
            }
        }
        val tokenIds = ids.toLongArray()
        SpeechDiagnostics.mark("onnx_encoder_start ids=[1,${tokenIds.size}] lengths=[1] cond=[1,${cond.size}]")
        // ONNX Runtime's ByteBuffer overload requires native-order direct buffers.
        // Heap-backed LongBuffer/FloatBuffer inputs can crash native execution on Android.
        // Pass typed DIRECT buffers to the typed ONNX Runtime overloads. Heap buffers
        // (LongBuffer.wrap / FloatBuffer.wrap) are unsafe for native Android execution.
        val idsBytes = ByteBuffer.allocateDirect(tokenIds.size * Long.SIZE_BYTES).order(ByteOrder.nativeOrder())
        val lengthsBytes = ByteBuffer.allocateDirect(Long.SIZE_BYTES).order(ByteOrder.nativeOrder())
        val condBytes = ByteBuffer.allocateDirect(cond.size * Float.SIZE_BYTES).order(ByteOrder.nativeOrder())
        val idsBuffer = idsBytes.asLongBuffer().apply { put(tokenIds); flip() }
        val lengthsBuffer = lengthsBytes.asLongBuffer().apply { put(tokenIds.size.toLong()); flip() }
        val condBuffer = condBytes.asFloatBuffer().apply { put(cond); flip() }
        check(idsBuffer.isDirect && lengthsBuffer.isDirect && condBuffer.isDirect)
        check(idsBuffer.remaining() == tokenIds.size)
        check(lengthsBuffer.remaining() == 1)
        check(condBuffer.remaining() == cond.size)
        SpeechDiagnostics.mark("onnx_encoder_buffers_ready ids=" + idsBuffer.capacity() + " cond=" + condBuffer.capacity())
        val inputTensors = mapOf(
            "ids" to OnnxTensor.createTensor(env, idsBuffer, longArrayOf(1L, tokenIds.size.toLong())),
            "lengths" to OnnxTensor.createTensor(env, lengthsBuffer, longArrayOf(1L)),
            "cond" to OnnxTensor.createTensor(env, condBuffer, longArrayOf(1L, cond.size.toLong()))
        )
        SpeechDiagnostics.mark("onnx_encoder_tensors_ready")
        SpeechDiagnostics.mark("onnx_encoder_run_start")
        val encoded = run(encoder, inputTensors, listOf("mu", "duration"))
        SpeechDiagnostics.mark("onnx_encoder_done")
        val muX = encoded[0]
        val logDuration = encoded[1]
        val counts = IntArray(tokenIds.size) { index ->
            max(1, ceil(exp(logDuration[index].toDouble())).toInt())
        }
        val frames = counts.sum()
        val padded = ((frames + 3) / 4) * 4
        val mu = Array(1) { Array(melCount) { FloatArray(padded) } }
        var frame = 0
        for (token in counts.indices) {
            repeat(counts[token]) {
                for (mel in 0 until melCount) mu[0][mel][frame] = muX[mel * tokenIds.size + token]
                frame++
            }
        }
        val mask = Array(1) { Array(1) { FloatArray(padded).apply { fill(1f, 0, frames) } } }
        val maskBatch = Array(2) { Array(1) { mask[0][0].copyOf() } }
        val muBatch = Array(2) { batch ->
            Array(melCount) { mel -> if (batch == 0) mu[0][mel].copyOf() else FloatArray(padded) }
        }
        val condBatch = arrayOf(cond, FloatArray(cond.size))
        val x = Array(melCount) { mel -> FloatArray(padded) { gaussian(random) * 0.8f } }
        repeat(8) { step ->
            val t = step / 8f
            val dt = 0.125f
            val v0 = velocity(x, t, maskBatch, muBatch, condBatch)
            val midpoint = Array(melCount) { mel ->
                FloatArray(padded) { i -> x[mel][i] + 0.5f * dt * v0[mel][i] }
            }
            val vm = velocity(midpoint, t + 0.5f * dt, maskBatch, muBatch, condBatch)
            for (mel in 0 until melCount) for (i in 0 until padded) x[mel][i] += dt * vm[mel][i]
        }
        val mel = Array(1) { Array(melCount) { index ->
            FloatArray(frames) { i -> x[index][i] * melStd + melMean }
        } }
        SpeechDiagnostics.mark("onnx_vocos_start frames=$frames")
        val wave = run(vocos, mapOf("mel" to tensor(mel)), listOf("wave")).single()
        SpeechDiagnostics.mark("onnx_vocos_done samples=${wave.size}")
        return wave
    }

    private fun velocity(
        x: Array<FloatArray>, time: Float,
        mask: Array<Array<FloatArray>>, mu: Array<Array<FloatArray>>, cond: Array<FloatArray>
    ): Array<FloatArray> {
        val noise = Array(2) { x.map { it.copyOf() }.toTypedArray() }
        val values = run(flow, mapOf(
            "noise" to tensor(noise),
            "mask" to tensor(mask),
            "mu" to tensor(mu),
            "time" to tensor(floatArrayOf(time, time)),
            "cond" to tensor(cond)
        ), listOf("velocity")).single()
        val padded = x[0].size
        return Array(melCount) { mel ->
            FloatArray(padded) { i ->
                val conditional = values[mel * padded + i]
                val unconditional = values[(melCount + mel) * padded + i]
                unconditional + 1.5f * (conditional - unconditional)
            }
        }
    }

    private fun tensor(value: Any): OnnxTensor = OnnxTensor.createTensor(env, value)

    private fun run(session: OrtSession, inputs: Map<String, OnnxTensor>, outputs: List<String>): List<FloatArray> {
        try {
            session.run(inputs, outputs.toSet()).use { result ->
                return outputs.map { name -> flatten((result.get(name).get() as OnnxTensor).value) }
            }
        } finally {
            inputs.values.forEach { runCatching { it.close() } }
        }
    }

    private fun flatten(value: Any): FloatArray {
        val output = ArrayList<Float>()
        fun visit(item: Any) {
            if (item is Number) output += item.toFloat()
            else if (item.javaClass.isArray) {
                for (index in 0 until ReflectArray.getLength(item)) visit(ReflectArray.get(item, index))
            }
        }
        visit(value)
        return output.toFloatArray()
    }

    private fun gaussian(random: Random): Float {
        val u1 = random.nextFloat().coerceAtLeast(1e-7f)
        val u2 = random.nextFloat()
        return kotlin.math.sqrt(-2f * kotlin.math.ln(u1)) * kotlin.math.cos(2f * Math.PI.toFloat() * u2)
    }

    private fun normalize(raw: String): String {
        var text = java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFC)
        text = Regex("([аеёиоуыэюяАЕЁИОУЫЭЮЯ])\\u0301").replace(text, "+$1")
        text = text.replace(Regex("\\.{2,}|…"), ".")
            .replace(Regex("(?<=[а-яё+])-(?=[а-яё+])", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("[^а-яёА-ЯЁ+ .,!?—:;\\s-]"), " ")
            .replace(Regex("\\s+"), " ")
            .replace(Regex("\\s+([.,!?:;])"), "$1")
            .lowercase().trim()
        return text
    }

    private fun org.json.JSONArray.toFloatArray() = FloatArray(length()) { getDouble(it).toFloat() }

    override fun close() {
        runCatching { encoder.close() }
        runCatching { flow.close() }
        runCatching { vocos.close() }
        runCatching { options.close() }
    }
}

/** Local-only crash breadcrumbs for offline speech diagnostics. */
object SpeechDiagnostics {
    @Volatile private var logFile: File? = null
    fun initialize(context: Context) { logFile = File(context.applicationContext.filesDir, "speech-crash.log"); mark("app_started") }
    @Synchronized fun mark(stage: String) { runCatching { val f = logFile ?: return; f.appendText("${System.currentTimeMillis()} | ${stage.replace('|', '/')}\n", Charsets.UTF_8) } }
    @Synchronized fun recordFailure(stage: String, error: Throwable) { runCatching { val f = logFile ?: return; f.appendText("${System.currentTimeMillis()} | FAILURE: $stage | ${error.javaClass.name}: ${error.message}\n${error.stackTraceToString().take(12000)}\n", Charsets.UTF_8) } }
    fun report(): String = runCatching { val f = logFile; if (f == null || !f.exists()) "Журнал пока пуст." else f.readText(Charsets.UTF_8).takeLast(16000) }.getOrDefault("Не удалось прочитать журнал.")
}