package com.example.vision

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import com.example.localization.AppLanguage
import com.example.model.AiEngineMode
import com.example.model.AnalysisResult
import com.example.model.ConfidenceLevel
import com.example.model.DiagnosticFocus
import com.example.model.VisionMetrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

class OfflineSpecimenAnalyzer(private val context: Context) {

    fun getDeviceRamGb(): Double {
        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            am?.getMemoryInfo(memInfo)
            memInfo.totalMem / (1024.0 * 1024.0 * 1024.0)
        } catch (_: Exception) {
            4.0
        }
    }

    /**
     * Prepares the 512x512 calibrated ROI bitmap (pure 1x sensor crop up to 10x, optional
     * flat-field illumination correction, and scale bar annotated output file).
     */
    suspend fun prepareCalibratedRoi(
        rawCapturedBitmap: Bitmap,
        zoomFactor: Float,
        rulerCalibrationMm: Float,
        flatFieldCalibrator: FlatFieldCalibrator,
        liveSharpnessHint: Int? = null
    ): PreparedRoi = withContext(Dispatchers.Default) {
        val roi512 = ScaleBarRenderer.cropCenteredSquareRoi512(rawCapturedBitmap, zoomFactor)
        val (normalized512, flatFieldApplied) = flatFieldCalibrator.applyFlatFieldIfAvailable(roi512)
        if (normalized512 != roi512) {
            roi512.recycle()
        }

        val roiSharpness = SharpnessMeter.computeLaplacianSharpnessFromBitmap(normalized512)
        val sharpness = if (liveSharpnessHint != null && liveSharpnessHint > 0) {
            ((roiSharpness * 0.65f) + (liveSharpnessHint * 0.35f)).roundToInt().coerceIn(0, 100)
        } else {
            roiSharpness
        }

        val micronsPerPixel = ScaleBarRenderer.computeMicronsPerPixel(
            ruler1MmMeasuredOnScreenMm = rulerCalibrationMm,
            digitalZoomFactor = zoomFactor
        )
        val effectiveMag = ScaleBarRenderer.computeEffectiveMagnification(
            ruler1MmMeasuredOnScreenMm = rulerCalibrationMm,
            digitalZoomFactor = zoomFactor
        )

        val (annotatedBitmap, scaleBarPx) = ScaleBarRenderer.overlayScaleBar(
            specimen512 = normalized512,
            micronsPerPixel = micronsPerPixel
        )

        val scanId = UUID.randomUUID().toString()
        val scansDir = File(context.filesDir, "scans").apply { mkdirs() }
        val outFile = File(scansDir, "scan_${scanId}.png")
        FileOutputStream(outFile).use { out ->
            annotatedBitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
        }
        annotatedBitmap.recycle()

        PreparedRoi(
            scanId = scanId,
            cleanRoi512 = normalized512,
            annotatedImagePath = outFile.absolutePath,
            sharpnessPercent = sharpness,
            micronsPerPixel = micronsPerPixel,
            effectiveMagnification = effectiveMag,
            scaleBarPixels = scaleBarPx,
            flatFieldApplied = flatFieldApplied
        )
    }

    suspend fun analyzeWithFastCv(
        prepared: PreparedRoi,
        focus: DiagnosticFocus,
        zoomFactor: Float,
        fallbackTriggered: Boolean,
        fallbackReason: String? = null
    ): AnalysisResult = withContext(Dispatchers.Default) {
        val metrics = computeCvMetrics(prepared.cleanRoi512, stride = 2)
        val interpretation = interpretMetrics(
            focus = focus,
            sharpness = prepared.sharpnessPercent,
            metrics = metrics
        )

        AnalysisResult(
            id = prepared.scanId,
            timestampMillis = System.currentTimeMillis(),
            specimenTag = "${focus.name.lowercase().replace('_', '-')}-${prepared.scanId.take(4)}",
            focus = focus,
            aiModeUsed = AiEngineMode.FAST_CV,
            fallbackToFastTriggered = fallbackTriggered,
            fallbackReason = fallbackReason,
            zoomFactor = zoomFactor,
            effectiveMagnification = prepared.effectiveMagnification,
            sharpnessPercent = prepared.sharpnessPercent,
            subjectKey = interpretation.subjectKey,
            observationKeys = interpretation.observationKeys,
            confidence = interpretation.confidence,
            nextActionKey = interpretation.nextActionKey,
            micronsPerPixel = prepared.micronsPerPixel,
            scaleBarPixels = prepared.scaleBarPixels,
            imagePath = prepared.annotatedImagePath,
            flatFieldApplied = prepared.flatFieldApplied,
            metrics = metrics
        )
    }

    suspend fun analyzeWithSmolVlmOrFallback(
        rawCapturedBitmap: Bitmap,
        focus: DiagnosticFocus,
        requestedAiMode: AiEngineMode,
        language: AppLanguage,
        zoomFactor: Float,
        rulerCalibrationMm: Float,
        flatFieldCalibrator: FlatFieldCalibrator,
        smolVlmBridge: SmolVlmWebViewBridge,
        liveSharpnessHint: Int? = null,
        customPromptOverride: String? = null
    ): AnalysisResult {
        val prepared = prepareCalibratedRoi(
            rawCapturedBitmap = rawCapturedBitmap,
            zoomFactor = zoomFactor,
            rulerCalibrationMm = rulerCalibrationMm,
            flatFieldCalibrator = flatFieldCalibrator,
            liveSharpnessHint = liveSharpnessHint
        )

        try {
            if (requestedAiMode == AiEngineMode.SMOLVLM_Q4) {
                when (
                    val outcome = smolVlmBridge.analyzeSpecimenWithReason(
                        roi512 = prepared.cleanRoi512,
                        focus = focus,
                        language = language,
                        effectiveMagnification = prepared.effectiveMagnification,
                        customPromptOverride = customPromptOverride
                    )
                ) {
                    is VlmInferenceOutcome.Success -> {
                        val vlmResult = outcome.response
                        val cvMetrics = computeCvMetrics(prepared.cleanRoi512, stride = 2)
                        val confidence = when (vlmResult.confidence.lowercase()) {
                            "high" -> ConfidenceLevel.HIGH
                            "low" -> ConfidenceLevel.LOW_REFOCUS
                            else -> if (prepared.sharpnessPercent >= SharpnessMeter.FOCUSED_THRESHOLD) {
                                ConfidenceLevel.MODERATE
                            } else {
                                ConfidenceLevel.LOW_REFOCUS
                            }
                        }
                        return AnalysisResult(
                            id = prepared.scanId,
                            timestampMillis = System.currentTimeMillis(),
                            specimenTag = "vlm-${focus.code.lowercase()}-${prepared.scanId.take(4)}",
                            focus = focus,
                            aiModeUsed = AiEngineMode.SMOLVLM_Q4,
                            fallbackToFastTriggered = false,
                            zoomFactor = zoomFactor,
                            effectiveMagnification = prepared.effectiveMagnification,
                            sharpnessPercent = prepared.sharpnessPercent,
                            subjectKey = "vlm_custom",
                            observationKeys = emptyList(),
                            customSubjectText = vlmResult.subject,
                            customObservations = vlmResult.observations,
                            customNextActionText = vlmResult.nextAction,
                            confidence = confidence,
                            nextActionKey = "vlm_custom",
                            micronsPerPixel = prepared.micronsPerPixel,
                            scaleBarPixels = prepared.scaleBarPixels,
                            imagePath = prepared.annotatedImagePath,
                            flatFieldApplied = prepared.flatFieldApplied,
                            metrics = cvMetrics
                        )
                    }

                    is VlmInferenceOutcome.Failure -> {
                        return analyzeWithFastCv(
                            prepared = prepared,
                            focus = focus,
                            zoomFactor = zoomFactor,
                            fallbackTriggered = true,
                            fallbackReason = outcome.reason
                        )
                    }
                }
            }

            return analyzeWithFastCv(
                prepared = prepared,
                focus = focus,
                zoomFactor = zoomFactor,
                fallbackTriggered = false
            )
        } finally {
            prepared.cleanRoi512.recycle()
        }
    }

    data class PreparedRoi(
        val scanId: String,
        val cleanRoi512: Bitmap,
        val annotatedImagePath: String,
        val sharpnessPercent: Int,
        val micronsPerPixel: Double,
        val effectiveMagnification: Int,
        val scaleBarPixels: Float,
        val flatFieldApplied: Boolean
    )

    internal fun computeCvMetrics(
        bitmap: Bitmap,
        stride: Int
    ): VisionMetrics {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val luma = IntArray(w * h)
        var totalSamples = 0
        var greenCount = 0
        var necroticCount = 0
        var rustCount = 0
        var darkCount = 0
        var brightnessSum = 0L

        val hsv = FloatArray(3)
        for (y in 0 until h) {
            val rowOff = y * w
            for (x in 0 until w) {
                val p = pixels[rowOff + x]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                val yVal = (r * 77 + g * 150 + b * 29) shr 8
                luma[rowOff + x] = yVal

                if (x % stride == 0 && y % stride == 0) {
                    totalSamples++
                    brightnessSum += yVal
                    Color.RGBToHSV(r, g, b, hsv)
                    val hue = hsv[0]
                    val sat = hsv[1]
                    val valNorm = hsv[2]

                    if (valNorm < 0.24f) {
                        darkCount++
                    } else if (sat > 0.16f) {
                        when {
                            hue in 68f..165f && g > r + 6 -> greenCount++
                            hue in 8f..36f && r > b + 15 -> rustCount++
                            hue in 37f..67f -> necroticCount++
                        }
                    }
                }
            }
        }

        var edgeHits = 0
        var edgeSamples = 0
        var y = 2
        while (y < h - 2) {
            var x = 2
            while (x < w - 2) {
                val idx = y * w + x
                val gx = abs(
                    -luma[idx - w - 1] + luma[idx - w + 1] -
                        2 * luma[idx - 1] + 2 * luma[idx + 1] -
                        luma[idx + w - 1] + luma[idx + w + 1]
                )
                val gy = abs(
                    -luma[idx - w - 1] - 2 * luma[idx - w] - luma[idx - w + 1] +
                        luma[idx + w - 1] + 2 * luma[idx + w] + luma[idx + w + 1]
                )
                if (gx + gy > 75) edgeHits++
                edgeSamples++
                x += 2
            }
            y += 2
        }

        val safeSamples = totalSamples.coerceAtLeast(1)
        val safeEdgeSamples = edgeSamples.coerceAtLeast(1)
        val structureCount = (edgeHits / 140).coerceIn(0, 64)

        return VisionMetrics(
            edgeDensityPercent = ((edgeHits * 100.0) / safeEdgeSamples).roundToInt().coerceIn(0, 100),
            chlorophyllRatioPercent = ((greenCount * 100.0) / safeSamples).roundToInt().coerceIn(0, 100),
            necroticRatioPercent = ((necroticCount * 100.0) / safeSamples).roundToInt().coerceIn(0, 100),
            rustRatioPercent = ((rustCount * 100.0) / safeSamples).roundToInt().coerceIn(0, 100),
            darkInclusionPercent = ((darkCount * 100.0) / safeSamples).roundToInt().coerceIn(0, 100),
            structureCount = structureCount,
            meanBrightness = (brightnessSum / safeSamples).toInt().coerceIn(0, 255)
        )
    }

    internal data class Interpretation(
        val subjectKey: String,
        val observationKeys: List<String>,
        val confidence: ConfidenceLevel,
        val nextActionKey: String
    )

    internal fun interpretMetrics(
        focus: DiagnosticFocus,
        sharpness: Int,
        metrics: VisionMetrics
    ): Interpretation {
        val observations = mutableListOf<String>()

        when {
            metrics.edgeDensityPercent >= 16 -> observations.add("obs_edge_high")
            metrics.edgeDensityPercent >= 7 -> observations.add("obs_edge_mod")
            else -> observations.add("obs_edge_low")
        }

        when {
            metrics.meanBrightness < 65 -> observations.add("obs_lighting_dim")
            metrics.meanBrightness > 225 -> observations.add("obs_lighting_bright")
            else -> observations.add("obs_lighting_ok")
        }

        val lowFocus = sharpness < 38 && metrics.edgeDensityPercent < 7
        if (lowFocus) {
            return Interpretation(
                subjectKey = "subj_low_focus",
                observationKeys = observations.take(3),
                confidence = ConfidenceLevel.LOW_REFOCUS,
                nextActionKey = "act_refocus"
            )
        }

        return when (focus) {
            DiagnosticFocus.SCHOOL_BIOLOGY -> {
                when {
                    metrics.chlorophyllRatioPercent >= 22 -> {
                        observations.add(1, "obs_chl_high")
                        Interpretation(
                            subjectKey = "subj_plant_chloroplast",
                            observationKeys = observations.take(3),
                            confidence = if (sharpness >= SharpnessMeter.FOCUSED_THRESHOLD) {
                                ConfidenceLevel.HIGH
                            } else {
                                ConfidenceLevel.MODERATE
                            },
                            nextActionKey = "act_bio_record"
                        )
                    }
                    metrics.edgeDensityPercent >= 14 -> {
                        observations.add(1, "obs_chl_low")
                        Interpretation(
                            subjectKey = "subj_plant_cells_clear",
                            observationKeys = observations.take(3),
                            confidence = if (sharpness >= SharpnessMeter.FOCUSED_THRESHOLD) {
                                ConfidenceLevel.HIGH
                            } else {
                                ConfidenceLevel.MODERATE
                            },
                            nextActionKey = "act_bio_record"
                        )
                    }
                    else -> {
                        observations.add(1, "obs_chl_low")
                        Interpretation(
                            subjectKey = "subj_plant_low_contrast",
                            observationKeys = observations.take(3),
                            confidence = ConfidenceLevel.MODERATE,
                            nextActionKey = "act_bio_stain"
                        )
                    }
                }
            }

            DiagnosticFocus.CROP_LEAF_HEALTH -> {
                when {
                    metrics.rustRatioPercent >= 10 || (metrics.rustRatioPercent >= 6 && metrics.darkInclusionPercent >= 14) -> {
                        observations.add(1, "obs_rust_detected")
                        Interpretation(
                            subjectKey = "subj_crop_rust",
                            observationKeys = observations.take(3),
                            confidence = if (sharpness >= SharpnessMeter.FOCUSED_THRESHOLD) {
                                ConfidenceLevel.HIGH
                            } else {
                                ConfidenceLevel.MODERATE
                            },
                            nextActionKey = "act_crop_rust"
                        )
                    }
                    metrics.necroticRatioPercent >= 14 || metrics.darkInclusionPercent >= 25 -> {
                        observations.add(1, "obs_necrosis_detected")
                        Interpretation(
                            subjectKey = "subj_crop_necrosis",
                            observationKeys = observations.take(3),
                            confidence = ConfidenceLevel.MODERATE,
                            nextActionKey = "act_crop_necrosis"
                        )
                    }
                    else -> {
                        observations.add(1, "obs_chl_high")
                        Interpretation(
                            subjectKey = "subj_crop_healthy",
                            observationKeys = observations.take(3),
                            confidence = if (sharpness >= SharpnessMeter.FOCUSED_THRESHOLD) {
                                ConfidenceLevel.HIGH
                            } else {
                                ConfidenceLevel.MODERATE
                            },
                            nextActionKey = "act_crop_healthy"
                        )
                    }
                }
            }

            DiagnosticFocus.BASIC_SCREENING -> {
                val hasOvoidClusters = metrics.structureCount >= 3 &&
                    metrics.edgeDensityPercent >= 10 &&
                    metrics.darkInclusionPercent in 4..45
                if (hasOvoidClusters) {
                    observations.add(1, "obs_ovoid_clusters")
                    Interpretation(
                        subjectKey = "subj_screen_ovoid",
                        observationKeys = observations.take(3),
                        confidence = if (sharpness >= SharpnessMeter.FOCUSED_THRESHOLD) {
                            ConfidenceLevel.MODERATE
                        } else {
                            ConfidenceLevel.LOW_REFOCUS
                        },
                        nextActionKey = "act_screen_refer"
                    )
                } else {
                    observations.add(1, "obs_debris_dominant")
                    Interpretation(
                        subjectKey = "subj_screen_debris",
                        observationKeys = observations.take(3),
                        confidence = ConfidenceLevel.MODERATE,
                        nextActionKey = "act_screen_reprep"
                    )
                }
            }
        }
    }
}
