package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.localization.LocalizationProvider
import com.example.model.AnalysisResult
import com.example.model.VisionMetrics
import com.example.ui.MicroscopeViewModel
import com.example.ui.components.AnalysisResultSheet
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.ScanScreen
import com.example.ui.screens.SetupScreen
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldDim
import com.example.ui.theme.EytatyeTheme
import com.example.ui.theme.SlateBg
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.TextSecondary

enum class EytatyeTab {
    SCAN,
    HISTORY,
    SETUP
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            EytatyeTheme {
                EytatyeApp()
            }
        }
    }
}

@Composable
fun EytatyeApp(viewModel: MicroscopeViewModel = viewModel()) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val savedScans by viewModel.savedScans.collectAsStateWithLifecycle()
    val smolVlmState by viewModel.smolVlmState.collectAsStateWithLifecycle()
    val strings = remember(settings.language) { LocalizationProvider.strings(settings.language) }

    var activeTab by rememberSaveable { mutableStateOf(EytatyeTab.SCAN) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.statusMessage) {
        val msg = uiState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = SlateBg,
        contentWindowInsets = WindowInsets.statusBars,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            NavigationBar(
                containerColor = SlateSurface,
                tonalElevation = 0.dp
            ) {
                EytatyeTab.entries.forEach { tab ->
                    val selected = activeTab == tab
                    val (label, selectedIcon, unselectedIcon, tag) = when (tab) {
                        EytatyeTab.SCAN -> TabMeta(
                            strings.tabScan,
                            Icons.Filled.CenterFocusStrong,
                            Icons.Outlined.CenterFocusStrong,
                            "nav_tab_scan"
                        )
                        EytatyeTab.HISTORY -> TabMeta(
                            strings.tabHistory,
                            Icons.Filled.History,
                            Icons.Outlined.History,
                            "nav_tab_history"
                        )
                        EytatyeTab.SETUP -> TabMeta(
                            strings.tabSetup,
                            Icons.Filled.Tune,
                            Icons.Outlined.Tune,
                            "nav_tab_setup"
                        )
                    }

                    NavigationBarItem(
                        selected = selected,
                        onClick = { activeTab = tab },
                        icon = {
                            Icon(
                                imageVector = if (selected) selectedIcon else unselectedIcon,
                                contentDescription = label
                            )
                        },
                        label = { Text(label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = EmeraldBright,
                            selectedTextColor = EmeraldBright,
                            indicatorColor = EmeraldDim,
                            unselectedIconColor = TextSecondary,
                            unselectedTextColor = TextSecondary
                        ),
                        modifier = Modifier.testTag(tag)
                    )
                }
            }
        }
    ) { innerPadding ->
        val contentMod = Modifier
            .fillMaxSize()
            .padding(innerPadding)

        when (activeTab) {
            EytatyeTab.SCAN -> ScanScreen(
                settings = settings,
                uiState = uiState,
                strings = strings,
                onCycleLanguage = viewModel::cycleLanguage,
                onSelectFocusMode = viewModel::setDiagnosticFocus,
                onDismissSafetyBanner = viewModel::dismissSafetyBanner,
                onZoomFactorChange = viewModel::setZoomFactor,
                onBindCamera = viewModel::bindCamera,
                onCaptureAndAnalyze = viewModel::captureAndAnalyze,
                onImportSlideUri = viewModel::analyzeImportedSlideUri,
                modifier = contentMod
            )

            EytatyeTab.HISTORY -> HistoryScreen(
                scans = savedScans,
                strings = strings,
                language = settings.language,
                onInspectScan = viewModel::inspectSavedScan,
                onDeleteScan = viewModel::deleteSavedScan,
                onExportJsonUri = { uri ->
                    viewModel.exportHistoryJsonToUri(uri, strings.exportSuccess)
                },
                modifier = contentMod
            )

            EytatyeTab.SETUP -> SetupScreen(
                settings = settings,
                uiState = uiState,
                smolVlmState = smolVlmState,
                strings = strings,
                onSelectLanguage = viewModel::setLanguage,
                onSelectDiagnosticFocus = viewModel::setDiagnosticFocus,
                onSelectLens = viewModel::selectLens,
                onExposureChange = viewModel::setExposureComp,
                onCaptureBlankSlide = viewModel::captureBlankSlideCalibration,
                onClearFlatField = viewModel::clearFlatFieldCalibration,
                onRulerCalibrationChange = viewModel::setRulerCalibrationMm,
                onSelectAiMode = viewModel::setAiEngineMode,
                onDownloadSmolVlm = viewModel::downloadSmolVlmModel,
                onClearSmolVlmCache = viewModel::clearSmolVlmCache,
                onRunSmolVlmTest = viewModel::runSmolVlmTest,
                onCustomPromptChange = viewModel::setCustomPrompt,
                onRegenerateSmartPrompt = viewModel::regenerateSmartPrompt,
                modifier = contentMod
            )
        }
    }

    uiState.currentResult?.let { result ->
        AnalysisResultSheet(
            result = result,
            strings = strings,
            language = settings.language,
            isReadOnlyHistory = false,
            onSave = { tag -> viewModel.saveCurrentResult(tag, strings.scanSavedToast) },
            onDismiss = { viewModel.dismissCurrentResult(deleteUnsavedImage = true) }
        )
    }

    uiState.inspectingSavedScan?.let { saved ->
        val mapped = AnalysisResult(
            id = saved.id,
            timestampMillis = saved.timestampMillis,
            specimenTag = saved.specimenTag,
            focus = saved.focus,
            aiModeUsed = saved.aiModeUsed,
            fallbackToFastTriggered = false,
            zoomFactor = saved.zoomFactor,
            effectiveMagnification = saved.effectiveMagnification,
            sharpnessPercent = saved.sharpnessPercent,
            subjectKey = saved.subjectKey,
            observationKeys = saved.observationKeys,
            customSubjectText = saved.customSubjectText,
            customObservations = saved.customObservations,
            customNextActionText = saved.customNextActionText,
            confidence = saved.confidence,
            nextActionKey = saved.nextActionKey,
            micronsPerPixel = saved.micronsPerPixel,
            scaleBarPixels = 45f,
            imagePath = saved.imagePath,
            flatFieldApplied = saved.flatFieldApplied,
            metrics = VisionMetrics(0, 0, 0, 0, 0, 0, 128)
        )
        AnalysisResultSheet(
            result = mapped,
            strings = strings,
            language = settings.language,
            isReadOnlyHistory = true,
            onSave = {},
            onDismiss = { viewModel.inspectSavedScan(null) }
        )
    }
}

private data class TabMeta(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)
