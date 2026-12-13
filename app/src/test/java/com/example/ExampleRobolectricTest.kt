package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.localization.AppLanguage
import com.example.model.AiEngineMode
import com.example.model.DiagnosticFocus
import com.example.vision.FlatFieldCalibrator
import com.example.vision.OfflineSpecimenAnalyzer
import com.example.vision.ScaleBarRenderer
import com.example.vision.SmolVlmWebViewBridge
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Eytatye", appName)
    }

    @Test
    fun `10x centered crop produces 512x512 sharpened ROI`() {
        val source = Bitmap.createBitmap(1000, 1000, Bitmap.Config.ARGB_8888)
        for (y in 0 until 1000) {
            for (x in 0 until 1000) {
                source.setPixel(x, y, Color.rgb(40, 140, 70))
            }
        }
        val roi = ScaleBarRenderer.cropCenteredSquareRoi512(source, 10.0f)
        assertEquals(512, roi.width)
        assertEquals(512, roi.height)
        roi.recycle()
        source.recycle()
    }

    @Test
    fun `smolvlm json parser extracts structured fields`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val bridge = SmolVlmWebViewBridge(context) {}
        val parsed = bridge.parseStructuredVlmText(
            """Sure, here is the result: {"subject":"Epidermal Cells","observations":["Clear polygonal walls","Green chloroplasts"],"confidence":"high","nextAction":"Record 50 um width"}"""
        )
        assertEquals("Epidermal Cells", parsed.subject)
        assertEquals(2, parsed.observations.size)
        assertEquals("high", parsed.confidence)
        assertEquals("Record 50 um width", parsed.nextAction)
        bridge.destroy()
    }

    @Test
    fun `smolvlm mode gracefully falls back to fast cv when uncached`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val calibrator = FlatFieldCalibrator(context)
        calibrator.clearCalibration()
        val bridge = SmolVlmWebViewBridge(context) {}

        val source = Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888)
        for (y in 0 until 600) {
            for (x in 0 until 600) {
                val cellWall = (x % 8 == 0 || y % 8 == 0)
                val chloroplast = ((x + y) % 5 == 0)
                val color = when {
                    cellWall -> Color.rgb(14, 58, 20)
                    chloroplast -> Color.rgb(26, 130, 52)
                    else -> Color.rgb(46, 175, 78)
                }
                source.setPixel(x, y, color)
            }
        }

        val analyzer = OfflineSpecimenAnalyzer(context)
        val result = analyzer.analyzeWithSmolVlmOrFallback(
            rawCapturedBitmap = source,
            focus = DiagnosticFocus.CROP_LEAF_HEALTH,
            requestedAiMode = AiEngineMode.SMOLVLM_Q4,
            language = AppLanguage.ENGLISH,
            zoomFactor = 10.0f,
            rulerCalibrationMm = 48.0f,
            flatFieldCalibrator = calibrator,
            smolVlmBridge = bridge
        )

        assertTrue(result.fallbackToFastTriggered)
        assertEquals(AiEngineMode.FAST_CV, result.aiModeUsed)
        assertEquals("subj_crop_healthy", result.subjectKey)
        assertEquals(480, result.effectiveMagnification)
        assertTrue(File(result.imagePath).exists())
        File(result.imagePath).delete()
        source.recycle()
        bridge.destroy()
    }

    @Test
    fun `synthetic test slide generates 512x512 crisp plant cell bitmap`() {
        val slide = com.example.vision.SmartPromptGenerator.createSyntheticTestSlideBitmap()
        assertEquals(512, slide.width)
        assertEquals(512, slide.height)
        slide.recycle()
    }

    @Test
    fun `smolvlm json parser ignores template ellipsis placeholders`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val bridge = SmolVlmWebViewBridge(context) {}
        val parsed = bridge.parseStructuredVlmText(
            """{"subject":"...","observations":["...","Polygonal walls visible"],"confidence":"unknown","nextAction":"..."}"""
        )
        assertEquals("Specimen Observation", parsed.subject)
        assertEquals(listOf("Polygonal walls visible"), parsed.observations)
        assertEquals("moderate", parsed.confidence)
        bridge.destroy()
    }

    @Test
    fun `smolvlm disk cache matches model hosts and guesses mime types`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cache = com.example.vision.SmolVlmDiskCache(context)
        cache.clearAll()

        assertTrue(cache.shouldCacheUrl("https://huggingface.co/HuggingFaceTB/SmolVLM-256M-Instruct/resolve/main/config.json"))
        assertTrue(cache.shouldCacheUrl("https://cdn-lfs.hf.co/repos/abc/model_q4.onnx"))
        assertTrue(cache.shouldCacheUrl("https://cdn.jsdelivr.net/npm/@huggingface/transformers@3/+esm"))
        assertTrue(!cache.shouldCacheUrl("https://example.com/model.onnx"))

        assertEquals("application/wasm", cache.guessMimeType("https://cdn.jsdelivr.net/npm/onnxruntime-web/dist/ort-wasm.wasm?v=1"))
        assertEquals("application/javascript", cache.guessMimeType("https://cdn.jsdelivr.net/npm/@huggingface/transformers@3/+esm"))
        assertEquals("application/json", cache.guessMimeType("https://huggingface.co/repo/tokenizer.json"))
        assertEquals("application/octet-stream", cache.guessMimeType("https://huggingface.co/repo/model_q4.onnx"))

        val emptyStats = cache.getStats()
        assertEquals(0, emptyStats.fileCount)
        assertEquals(0L, emptyStats.totalBytes)
        assertTrue(!emptyStats.hasCompleteModel)
    }

    @Test
    fun `smolvlm disk cache marks model complete only with onnx, tokenizer or config, and 40mb`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cache = com.example.vision.SmolVlmDiskCache(context)
        cache.clearAll()

        val cacheDir = File(context.filesDir, "smolvlm_cache").apply { mkdirs() }
        // Create partial files (only config.json, < 40 MB)
        File(cacheDir, "part1.bin").writeBytes(ByteArray(1024) { 1 })
        File(cacheDir, "part1.meta").writeText("application/json\nhttps://huggingface.co/HuggingFaceTB/SmolVLM-256M-Instruct/resolve/main/config.json\n")
        assertTrue(!cache.getStats().hasCompleteModel)

        // Add large >40MB .onnx weight file
        val bigOnnx = File(cacheDir, "part2.bin")
        java.io.RandomAccessFile(bigOnnx, "rw").use { raf ->
            raf.setLength(41_000_000L)
        }
        File(cacheDir, "part2.meta").writeText("application/octet-stream\nhttps://huggingface.co/HuggingFaceTB/SmolVLM-256M-Instruct/resolve/main/onnx/decoder_model_merged_q4.onnx\n")

        val readyStats = cache.getStats()
        assertTrue(readyStats.hasCompleteModel)
        assertEquals(2, readyStats.fileCount)
        assertTrue(readyStats.totalMegabytes >= 39)

        cache.clearAll()
        assertTrue(!cache.getStats().hasCompleteModel)
    }

    @Test
    fun `uncached smolvlm failure reason propagates to fast cv fallback result`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val calibrator = FlatFieldCalibrator(context)
        calibrator.clearCalibration()
        val bridge = SmolVlmWebViewBridge(context) {}
        bridge.clearModelCache()

        val source = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.rgb(40, 140, 60))

        val analyzer = OfflineSpecimenAnalyzer(context)
        val result = analyzer.analyzeWithSmolVlmOrFallback(
            rawCapturedBitmap = source,
            focus = DiagnosticFocus.SCHOOL_BIOLOGY,
            requestedAiMode = AiEngineMode.SMOLVLM_Q4,
            language = AppLanguage.ENGLISH,
            zoomFactor = 2.5f,
            rulerCalibrationMm = 48.0f,
            flatFieldCalibrator = calibrator,
            smolVlmBridge = bridge
        )

        assertTrue(result.fallbackToFastTriggered)
        assertEquals("Offline Smart Pack is not downloaded yet", result.fallbackReason)
        File(result.imagePath).delete()
        source.recycle()
        bridge.destroy()
    }
}
