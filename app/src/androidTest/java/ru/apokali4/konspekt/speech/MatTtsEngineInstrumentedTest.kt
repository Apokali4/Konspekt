package ru.apokali4.konspekt.speech

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MatTtsEngineInstrumentedTest {
    @Test
    fun bundledOnnxPipelineProducesFiniteAudioOnAndroid() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val modelDir = File(context.cacheDir, "mattts-instrumented-test").apply {
            deleteRecursively()
            mkdirs()
        }
        val modelFiles = listOf(
            "encoder_int8.onnx",
            "flow_int8.onnx",
            "vocos.onnx",
            "voice.json",
            "stress.tsv",
        )
        modelFiles.forEach { name ->
            context.assets.open("mattts/onnx/$name").use { input ->
                File(modelDir, name).outputStream().use(input::copyTo)
            }
        }

        val engine = MatTtsEngine(modelDir)
        try {
            var sampleCount = 0
            var peak = 0f
            engine.synthesize("Проверка русской речи на Android.") { chunk ->
                assertTrue("Audio chunk must not be empty", chunk.isNotEmpty())
                chunk.forEach { sample ->
                    assertTrue("Audio sample must be finite", sample.isFinite())
                    peak = maxOf(peak, kotlin.math.abs(sample))
                }
                sampleCount += chunk.size
            }
            assertTrue("Pipeline must return at least 0.25 seconds of audio", sampleCount >= 6_000)
            assertTrue("Pipeline output must not be silent", peak > 1e-5f)
        } finally {
            engine.close()
            modelDir.deleteRecursively()
        }
    }
}
