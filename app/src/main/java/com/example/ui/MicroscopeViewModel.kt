package com.example.ui

import android.app.Application
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.camera.view.PreviewView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.viewModelScope
import com.example.camera.MicroscopeCameraController
import com.example.camera.RearLensEnumerator
import com.example.data.AppSettings
import com.example.data.HistoryExporter
import com.example.data.ScanHistoryDatabase
import com.example.data.ScanRepository
import com.example.data.SettingsRepository
import com.example.localization.AppLanguage
import com.example.model.AiEngineMode
import com.example.model.AnalysisResult
import com.example.model.CameraLensInfo
import com.example.model.DiagnosticFocus
import com.example.model.SavedScanRecord
import com.example.model.SmolVlmState
import com.example.vision.FlatFieldCalibrator
import com.example.vision.OfflineSpecimenAnalyzer
import com.example.vision.ScaleBarRenderer
import com.example.vision.SmartPromptGenerator
import com.example.vision.SmolVlmWebViewBridge
import com.example.vision.VlmInferenceOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class SmolVlmTestUiState(
    val isRunning: Boolean = false,
    val stageLabel: String = "",
    val latencyMs: Long? = null,
    val subjectSummary: String? = null,
    val errorMessage: String? = null
)

data class MicroscopeUiState(
    val liveSharpnessPercent: Int = 0,
    val availableLenses: List<CameraLensInfo> = emptyList(),
    val lensesEnumerated: Boolean = false,
    val activeLockedLensId: String = "0",
    val exposureRangeMin: Int = -6,
    val exposureRangeMax: Int = 6,
    val exposureStep: Float = 0.33f,
    val hasFlatFieldCalibration: Boolean = false,
    val deviceRamGb: Double = 4.0,
    val isAnalyzing: Boolean = false,
    val isCalibratingBlankSlide: Boolean = false,
    val currentResult: AnalysisResult? = null,
    val inspectingSavedScan: SavedScanRecord? = null,
    val cameraError: String? = null,
    val statusMessage: String? = null,
    val vlmTestState: SmolVlmTestUiState = SmolVlmTestUiState()
)

class MicroscopeViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsRepo = SettingsRepository(application)
    private val scanDao = ScanHistoryDatabase.getInstance(application).scanDao()
    private val scanRepo = ScanRepository(scanDao)
    private val flatFieldCalibrator = FlatFieldCalibrator(application)
    private val analyzer = OfflineSpecimenAnalyzer(application)
    private val cameraController = MicroscopeCameraController(application)
    private val smolVlmBridge = SmolVlmWebViewBridge(application) { cached ->
        viewModelScope.launch {
            settingsRepo.setSmolVlmCached(cached)
        }
    }

    val settings: StateFlow<AppSettings> = settingsRepo.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AppSettings()
    )

    val savedScans: StateFlow<List<SavedScanRecord>> = scanRepo.allScans.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val smolVlmState: StateFlow<SmolVlmState> = smolVlmBridge.modelState

    private val _uiState = MutableStateFlow(
        MicroscopeUiState(
            hasFlatFieldCalibration = flatFieldCalibrator.hasCalibration(),
            deviceRamGb = analyzer.getDeviceRamGb()
        )
    )
    val uiState: StateFlow<MicroscopeUiState> = _uiState.asStateFlow()

    init {
        refreshRearLenses()
        if (smolVlmBridge.diskCache.getStats().hasCompleteModel) {
            smolVlmBridge.warmupIfCached(true)
        }
        viewModelScope.launch {
            settingsRepo.settingsFlow.collect { latest ->
                if (latest.smolVlmCached) {
                    smolVlmBridge.warmupIfCached(true)
                }
            }
        }
        viewModelScope.launch {
            smolVlmBridge.inferenceStage.collect { stage ->
                if (_uiState.value.vlmTestState.isRunning && stage.isNotBlank()) {
                    val friendly = when (stage) {
                        "loading_model" -> "Preparing offline vision..."
                        "encoding_image" -> "Reading slide image..."
                        "generating" -> "Writing specimen summary..."
                        else -> stage
                    }
                    _uiState.update {
                        it.copy(vlmTestState = it.vlmTestState.copy(stageLabel = friendly))
                    }
                }
            }
        }
    }

    fun refreshRearLenses() {
        viewModelScope.launch(Dispatchers.Default) {
            val lenses = RearLensEnumerator.enumerateRearLenses(getApplication())
            val primary = lenses.firstOrNull { it.isPrimary1x } ?: lenses.firstOrNull()
            if (settings.value.selectedLensId == null && primary != null) {
                settingsRepo.setSelectedLensId(primary.id)
            }
            _uiState.update { state ->
                state.copy(
                    availableLenses = lenses,
                    lensesEnumerated = true,
                    activeLockedLensId = settings.value.selectedLensId ?: primary?.id ?: "0",
                    exposureRangeMin = primary?.minExposureComp ?: state.exposureRangeMin,
                    exposureRangeMax = primary?.maxExposureComp ?: state.exposureRangeMax,
                    exposureStep = primary?.exposureStep ?: state.exposureStep
                )
            }
        }
    }

    fun bindCamera(lifecycleOwner: LifecycleOwner, previewView: PreviewView) {
        val currentSettings = settings.value
        val activeLens = _uiState.value.availableLenses.firstOrNull {
            it.id == currentSettings.selectedLensId
        } ?: _uiState.value.availableLenses.firstOrNull { it.isPrimary1x }
        val lensId = activeLens?.id ?: currentSettings.selectedLensId
        val supportsManualFocus = activeLens?.supportsManualFocus ?: false

        cameraController.updateDigitalZoomFactor(currentSettings.zoomFactor)
        cameraController.bindCamera(
            lifecycleOwner = lifecycleOwner,
            previewView = previewView,
            selectedLensId = lensId,
            supportsManualFocus = supportsManualFocus,
            exposureCompIndex = currentSettings.exposureComp,
            onSharpnessUpdate = { score ->
                _uiState.update { it.copy(liveSharpnessPercent = score) }
            },
            onCameraReady = { minEv, maxEv, evStep, lockedId ->
                _uiState.update {
                    it.copy(
                        exposureRangeMin = minEv,
                        exposureRangeMax = maxEv,
                        exposureStep = evStep,
                        activeLockedLensId = lockedId,
                        cameraError = null
                    )
                }
            },
            onError = { err ->
                _uiState.update { it.copy(cameraError = err) }
            }
        )
    }

    fun cycleLanguage() {
        viewModelScope.launch {
            settingsRepo.setLanguage(settings.value.language.next())
        }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch {
            settingsRepo.setLanguage(language)
        }
    }

    fun cycleDiagnosticFocus() {
        viewModelScope.launch {
            settingsRepo.setDiagnosticFocus(settings.value.diagnosticFocus.next())
        }
    }

    fun setDiagnosticFocus(focus: DiagnosticFocus) {
        viewModelScope.launch {
            settingsRepo.setDiagnosticFocus(focus)
        }
    }

    fun setZoomFactor(factor: Float) {
        val clamped = factor.coerceIn(1.0f, 10.0f)
        cameraController.updateDigitalZoomFactor(clamped)
        viewModelScope.launch {
            settingsRepo.setZoomFactor(clamped)
        }
    }

    fun dismissSafetyBanner() {
        viewModelScope.launch {
            settingsRepo.setSafetyBannerDismissed(true)
        }
    }

    fun selectLens(lensId: String) {
        viewModelScope.launch {
            settingsRepo.setSelectedLensId(lensId)
            val info = _uiState.value.availableLenses.firstOrNull { it.id == lensId }
            _uiState.update {
                it.copy(
                    activeLockedLensId = lensId,
                    exposureRangeMin = info?.minExposureComp ?: it.exposureRangeMin,
                    exposureRangeMax = info?.maxExposureComp ?: it.exposureRangeMax,
                    exposureStep = info?.exposureStep ?: it.exposureStep
                )
            }
        }
    }

    fun setExposureComp(ev: Int) {
        cameraController.updateExposureCompensation(ev)
        viewModelScope.launch {
            settingsRepo.setExposureComp(ev)
        }
    }

    fun setRulerCalibrationMm(mm: Float) {
        viewModelScope.launch {
            settingsRepo.setRulerCalibrationMm(mm)
        }
    }

    fun setAiEngineMode(mode: AiEngineMode) {
        viewModelScope.launch {
            settingsRepo.setAiEngineMode(mode)
        }
    }

    fun setCustomPrompt(focus: DiagnosticFocus, prompt: String) {
        viewModelScope.launch {
            settingsRepo.setCustomPrompt(focus, prompt)
        }
    }

    fun regenerateSmartPrompt(focus: DiagnosticFocus): String {
        val current = settings.value
        val effectiveMag = ScaleBarRenderer.computeEffectiveMagnification(
            current.rulerCalibrationMm,
            current.zoomFactor
        )
        val generated = SmartPromptGenerator.generatePrompt(
            focus = focus,
            language = current.language,
            effectiveMagnification = effectiveMag
        )
        viewModelScope.launch {
            settingsRepo.setCustomPrompt(focus, generated)
        }
        return generated
    }

    fun downloadSmolVlmModel() {
        smolVlmBridge.startManualDownload()
    }

    fun clearSmolVlmCache() {
        smolVlmBridge.clearModelCache()
        _uiState.update { it.copy(vlmTestState = SmolVlmTestUiState()) }
        viewModelScope.launch {
            settingsRepo.setSmolVlmCached(false)
        }
    }

    fun runSmolVlmTest() {
        if (_uiState.value.vlmTestState.isRunning) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    vlmTestState = SmolVlmTestUiState(
                        isRunning = true,
                        stageLabel = "Preparing sample test slide..."
                    )
                )
            }
            val startMs = System.currentTimeMillis()
            val slideBitmap = withContext(Dispatchers.Default) {
                SmartPromptGenerator.createSyntheticTestSlideBitmap()
            }
            try {
                val current = settings.value
                val effectiveMag = ScaleBarRenderer.computeEffectiveMagnification(
                    current.rulerCalibrationMm,
                    current.zoomFactor
                )
                val prompt = current.customPromptFor(current.diagnosticFocus).ifBlank {
                    SmartPromptGenerator.generatePrompt(
                        current.diagnosticFocus,
                        current.language,
                        effectiveMag
                    )
                }
                when (
                    val outcome = smolVlmBridge.analyzeSpecimenWithReason(
                        roi512 = slideBitmap,
                        focus = current.diagnosticFocus,
                        language = current.language,
                        effectiveMagnification = effectiveMag,
                        customPromptOverride = prompt
                    )
                ) {
                    is VlmInferenceOutcome.Success -> {
                        val elapsed = System.currentTimeMillis() - startMs
                        val response = outcome.response
                        _uiState.update {
                            it.copy(
                                vlmTestState = SmolVlmTestUiState(
                                    isRunning = false,
                                    latencyMs = elapsed,
                                    subjectSummary = "${response.subject} (${response.observations.firstOrNull().orEmpty()})"
                                )
                            )
                        }
                    }

                    is VlmInferenceOutcome.Failure -> {
                        _uiState.update {
                            it.copy(
                                vlmTestState = SmolVlmTestUiState(
                                    isRunning = false,
                                    errorMessage = outcome.reason
                                )
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        vlmTestState = SmolVlmTestUiState(
                            isRunning = false,
                            errorMessage = e.message ?: "Test run failed"
                        )
                    )
                }
            } finally {
                slideBitmap.recycle()
            }
        }
    }

    fun captureAndAnalyze() {
        if (_uiState.value.isAnalyzing) return
        viewModelScope.launch {
            _uiState.update { it.copy(isAnalyzing = true, statusMessage = null) }
            try {
                val rawBitmap = cameraController.captureBitmap()
                val current = settings.value
                val result = analyzer.analyzeWithSmolVlmOrFallback(
                    rawCapturedBitmap = rawBitmap,
                    focus = current.diagnosticFocus,
                    requestedAiMode = current.aiEngineMode,
                    language = current.language,
                    zoomFactor = current.zoomFactor,
                    rulerCalibrationMm = current.rulerCalibrationMm,
                    flatFieldCalibrator = flatFieldCalibrator,
                    smolVlmBridge = smolVlmBridge,
                    liveSharpnessHint = _uiState.value.liveSharpnessPercent,
                    customPromptOverride = current.customPromptFor(current.diagnosticFocus)
                )
                rawBitmap.recycle()
                _uiState.update { it.copy(isAnalyzing = false, currentResult = result) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isAnalyzing = false,
                        statusMessage = e.message ?: "Capture failed"
                    )
                }
            }
        }
    }

    fun analyzeImportedSlideUri(uri: Uri) {
        if (_uiState.value.isAnalyzing) return
        viewModelScope.launch {
            _uiState.update { it.copy(isAnalyzing = true, statusMessage = null) }
            try {
                val bitmap = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream)
                    }
                } ?: throw IllegalStateException("Could not decode image")

                val current = settings.value
                val result = analyzer.analyzeWithSmolVlmOrFallback(
                    rawCapturedBitmap = bitmap,
                    focus = current.diagnosticFocus,
                    requestedAiMode = current.aiEngineMode,
                    language = current.language,
                    zoomFactor = current.zoomFactor,
                    rulerCalibrationMm = current.rulerCalibrationMm,
                    flatFieldCalibrator = flatFieldCalibrator,
                    smolVlmBridge = smolVlmBridge,
                    liveSharpnessHint = null,
                    customPromptOverride = current.customPromptFor(current.diagnosticFocus)
                )
                bitmap.recycle()
                _uiState.update { it.copy(isAnalyzing = false, currentResult = result) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isAnalyzing = false,
                        statusMessage = e.message ?: "Slide import failed"
                    )
                }
            }
        }
    }

    fun captureBlankSlideCalibration() {
        if (_uiState.value.isCalibratingBlankSlide) return
        viewModelScope.launch {
            _uiState.update { it.copy(isCalibratingBlankSlide = true, statusMessage = null) }
            try {
                val rawBitmap = cameraController.captureBitmap()
                val saved = withContext(Dispatchers.Default) {
                    val roi = ScaleBarRenderer.cropCenteredSquareRoi512(
                        rawBitmap,
                        settings.value.zoomFactor
                    )
                    rawBitmap.recycle()
                    val ok = flatFieldCalibrator.saveBlankSlideReference(roi)
                    roi.recycle()
                    ok
                }
                _uiState.update {
                    it.copy(
                        isCalibratingBlankSlide = false,
                        hasFlatFieldCalibration = saved,
                        statusMessage = if (saved) "Lighting balance saved" else "Calibration failed"
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isCalibratingBlankSlide = false,
                        statusMessage = e.message ?: "Open the Scan tab first to start the camera"
                    )
                }
            }
        }
    }

    fun clearFlatFieldCalibration() {
        flatFieldCalibrator.clearCalibration()
        _uiState.update { it.copy(hasFlatFieldCalibration = false) }
    }

    fun saveCurrentResult(customTag: String, savedMessage: String) {
        val result = _uiState.value.currentResult ?: return
        viewModelScope.launch {
            scanRepo.saveAnalysis(result, customTag)
            _uiState.update {
                it.copy(
                    currentResult = null,
                    statusMessage = savedMessage
                )
            }
        }
    }

    fun dismissCurrentResult(deleteUnsavedImage: Boolean = true) {
        val current = _uiState.value.currentResult
        if (deleteUnsavedImage && current != null) {
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    File(current.imagePath).delete()
                } catch (_: Exception) {
                }
            }
        }
        _uiState.update { it.copy(currentResult = null) }
    }

    fun inspectSavedScan(record: SavedScanRecord?) {
        _uiState.update { it.copy(inspectingSavedScan = record) }
    }

    fun deleteSavedScan(record: SavedScanRecord) {
        viewModelScope.launch {
            scanRepo.deleteScan(record)
            if (_uiState.value.inspectingSavedScan?.id == record.id) {
                _uiState.update { it.copy(inspectingSavedScan = null) }
            }
        }
    }

    fun exportHistoryJsonToUri(uri: Uri, successMessage: String) {
        viewModelScope.launch {
            try {
                val json = withContext(Dispatchers.Default) {
                    HistoryExporter.toJsonString(savedScans.value, settings.value.language)
                }
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    }
                }
                _uiState.update { it.copy(statusMessage = successMessage) }
            } catch (e: Exception) {
                _uiState.update { it.copy(statusMessage = e.message ?: "Export failed") }
            }
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    override fun onCleared() {
        super.onCleared()
        cameraController.release()
        smolVlmBridge.destroy()
    }
}
