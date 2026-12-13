package com.example.model

enum class DiagnosticFocus(val code: String) {
    SCHOOL_BIOLOGY("A"),
    CROP_LEAF_HEALTH("B"),
    BASIC_SCREENING("C");

    fun next(): DiagnosticFocus {
        val entries = entries
        return entries[(ordinal + 1) % entries.size]
    }
}

enum class AiEngineMode {
    FAST_CV,
    SMOLVLM_Q4
}

sealed class SmolVlmState {
    data object NotDownloaded : SmolVlmState()
    data class Downloading(val progressPercent: Int, val fileLabel: String = "") : SmolVlmState()
    data class Ready(val backend: String, val cachedSizeMb: Int = 0) : SmolVlmState()
    data class Error(val message: String) : SmolVlmState()
}

enum class ZoomAnchor(
    val factor: Float,
    val label: String
) {
    X1(1.0f, "1x"),
    X2_5(2.5f, "2.5x"),
    X5(5.0f, "5x"),
    X10(10.0f, "10x")
}

enum class ConfidenceLevel {
    HIGH,
    MODERATE,
    LOW_REFOCUS
}

data class CameraLensInfo(
    val id: String,
    val focalLengthMm: Float,
    val sensorWidthMm: Float,
    val isPrimary1x: Boolean,
    val minExposureComp: Int,
    val maxExposureComp: Int,
    val exposureStep: Float,
    val supportsManualFocus: Boolean
)

data class VisionMetrics(
    val edgeDensityPercent: Int,
    val chlorophyllRatioPercent: Int,
    val necroticRatioPercent: Int,
    val rustRatioPercent: Int,
    val darkInclusionPercent: Int,
    val structureCount: Int,
    val meanBrightness: Int
)

data class AnalysisResult(
    val id: String,
    val timestampMillis: Long,
    val specimenTag: String,
    val focus: DiagnosticFocus,
    val aiModeUsed: AiEngineMode,
    val fallbackToFastTriggered: Boolean,
    val fallbackReason: String? = null,
    val zoomFactor: Float,
    val effectiveMagnification: Int,
    val sharpnessPercent: Int,
    val subjectKey: String,
    val observationKeys: List<String>,
    val customSubjectText: String? = null,
    val customObservations: List<String> = emptyList(),
    val customNextActionText: String? = null,
    val confidence: ConfidenceLevel,
    val nextActionKey: String,
    val micronsPerPixel: Double,
    val scaleBarPixels: Float,
    val imagePath: String,
    val flatFieldApplied: Boolean,
    val metrics: VisionMetrics
)

data class SavedScanRecord(
    val id: String,
    val timestampMillis: Long,
    val specimenTag: String,
    val focus: DiagnosticFocus,
    val aiModeUsed: AiEngineMode,
    val zoomFactor: Float,
    val effectiveMagnification: Int,
    val sharpnessPercent: Int,
    val subjectKey: String,
    val observationKeys: List<String>,
    val customSubjectText: String? = null,
    val customObservations: List<String> = emptyList(),
    val customNextActionText: String? = null,
    val confidence: ConfidenceLevel,
    val nextActionKey: String,
    val micronsPerPixel: Double,
    val imagePath: String,
    val flatFieldApplied: Boolean
)
