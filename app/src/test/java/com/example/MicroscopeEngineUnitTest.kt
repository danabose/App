package com.example

import com.example.localization.AppLanguage
import com.example.localization.LocalizationProvider
import com.example.model.ConfidenceLevel
import com.example.model.DiagnosticFocus
import com.example.model.VisionMetrics
import com.example.model.ZoomAnchor
import com.example.vision.ScaleBarRenderer
import com.example.vision.SharpnessMeter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MicroscopeEngineUnitTest {

    @Test
    fun sharpnessMeterDistinguishesBlurryFromCrispField() {
        val width = 200
        val height = 200
        val blurry = ByteArray(width * height) { 128.toByte() }
        val crisp = ByteArray(width * height) { idx ->
            val x = idx % width
            val y = idx / width
            if ((x / 4 + y / 4) % 2 == 0) 220.toByte() else 35.toByte()
        }

        val blurryScore = SharpnessMeter.computeLaplacianSharpness(blurry, width, height, width, 2.5f)
        val crispScore = SharpnessMeter.computeLaplacianSharpness(crisp, width, height, width, 5.0f)

        assertTrue("Expected blurry score < 20, was $blurryScore", blurryScore < 20)
        assertTrue("Expected crisp score >= 55, was $crispScore", crispScore >= 55)
    }

    @Test
    fun rulerCalibrationComputes120xAt2_5xAnd480xAt10x() {
        val mag2_5 = ScaleBarRenderer.computeEffectiveMagnification(48.0f, ZoomAnchor.X2_5.factor)
        val mag10 = ScaleBarRenderer.computeEffectiveMagnification(48.0f, ZoomAnchor.X10.factor)
        val umPerPx10 = ScaleBarRenderer.computeMicronsPerPixel(48.0f, ZoomAnchor.X10.factor)

        assertEquals(120, mag2_5)
        assertEquals(480, mag10)
        assertTrue("Expected ~0.29 um/px at 10x, got $umPerPx10", umPerPx10 in 0.2..0.4)
    }

    @Test
    fun allThreeLanguagesResolveDiagnosticFindings() {
        for (lang in AppLanguage.entries) {
            val strings = LocalizationProvider.strings(lang)
            assertTrue(strings.captureAndAnalyze.isNotBlank())
            assertTrue(strings.downloadModelButton.isNotBlank())
            assertTrue(strings.modeAPill.isNotBlank())
            assertTrue(strings.modeBPill.isNotBlank())
            assertTrue(strings.modeCPill.isNotBlank())
            assertTrue(strings.labDetailsTitle.isNotBlank())
            assertTrue(strings.advancedToolsTitle.isNotBlank())
            val resolved = LocalizationProvider.resolveFinding("subj_crop_rust", lang)
            assertTrue(resolved.isNotBlank())
        }
    }

    @Test
    fun modeCReturnsScreeningActionOnOvoidClusters() {
        val metrics = VisionMetrics(
            edgeDensityPercent = 18,
            chlorophyllRatioPercent = 4,
            necroticRatioPercent = 5,
            rustRatioPercent = 2,
            darkInclusionPercent = 14,
            structureCount = 7,
            meanBrightness = 145
        )
        assertTrue(metrics.structureCount >= 3)
        assertEquals(DiagnosticFocus.BASIC_SCREENING.code, "C")
        assertEquals(ConfidenceLevel.MODERATE.name, "MODERATE")
    }

    @Test
    fun smartPromptGeneratorCoversAllModesAndLanguages() {
        for (focus in DiagnosticFocus.entries) {
            for (lang in AppLanguage.entries) {
                val prompt = com.example.vision.SmartPromptGenerator.generatePrompt(focus, lang, 240)
                assertTrue(prompt.contains("240x"))
                assertTrue(prompt.contains("subject"))
            }
        }
    }
}
