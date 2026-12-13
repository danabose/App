package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Biotech
import androidx.compose.material.icons.outlined.BrightnessMedium
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.AppSettings
import com.example.localization.AppLanguage
import com.example.localization.UiStrings
import com.example.model.AiEngineMode
import com.example.model.DiagnosticFocus
import com.example.model.SmolVlmState
import com.example.ui.MicroscopeUiState
import com.example.ui.theme.AlertRed
import com.example.ui.theme.AlertRedDim
import com.example.ui.theme.AmberFocus
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldDim
import com.example.ui.theme.EmeraldOnPrimary
import com.example.ui.theme.EmeraldPrimary
import com.example.ui.theme.SlateOutline
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SlateSurfaceElevated
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.vision.ScaleBarRenderer
import com.example.vision.SmartPromptGenerator
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupScreen(
    settings: AppSettings,
    uiState: MicroscopeUiState,
    smolVlmState: SmolVlmState,
    strings: UiStrings,
    onSelectLanguage: (AppLanguage) -> Unit,
    onSelectDiagnosticFocus: (DiagnosticFocus) -> Unit,
    onSelectLens: (String) -> Unit,
    onExposureChange: (Int) -> Unit,
    onCaptureBlankSlide: () -> Unit,
    onClearFlatField: () -> Unit,
    onRulerCalibrationChange: (Float) -> Unit,
    onSelectAiMode: (AiEngineMode) -> Unit,
    onDownloadSmolVlm: () -> Unit,
    onClearSmolVlmCache: () -> Unit,
    onRunSmolVlmTest: () -> Unit,
    onCustomPromptChange: (DiagnosticFocus, String) -> Unit,
    onRegenerateSmartPrompt: (DiagnosticFocus) -> String,
    modifier: Modifier = Modifier
) {
    var lensMenuExpanded by remember { mutableStateOf(false) }
    var advancedExpanded by remember { mutableStateOf(false) }
    var promptStudioFocus by remember(settings.diagnosticFocus) {
        mutableStateOf(settings.diagnosticFocus)
    }

    val effectiveMag = ScaleBarRenderer.computeEffectiveMagnification(
        ruler1MmMeasuredOnScreenMm = settings.rulerCalibrationMm,
        digitalZoomFactor = settings.zoomFactor
    )
    val umPerPx = ScaleBarRenderer.computeMicronsPerPixel(
        ruler1MmMeasuredOnScreenMm = settings.rulerCalibrationMm,
        digitalZoomFactor = settings.zoomFactor
    )

    val savedOrAutoPrompt = settings.customPromptFor(promptStudioFocus).ifBlank {
        SmartPromptGenerator.generatePrompt(
            focus = promptStudioFocus,
            language = settings.language,
            effectiveMagnification = effectiveMag
        )
    }
    var promptDraft by remember(promptStudioFocus, settings.language, effectiveMag) {
        mutableStateOf(savedOrAutoPrompt)
    }

    var rulerInputText by remember(settings.rulerCalibrationMm) {
        mutableStateOf(
            if (settings.rulerCalibrationMm % 1f == 0f) {
                settings.rulerCalibrationMm.toInt().toString()
            } else {
                String.format(Locale.US, "%.1f", settings.rulerCalibrationMm)
            }
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x2016A34A), Color.Transparent),
                        center = Offset(size.width * 0.5f, 0f),
                        radius = size.width * 0.9f
                    )
                )
            },
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = strings.setupTitle,
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary,
                fontWeight = FontWeight.Bold
            )

            // 1. App Language
            SetupCard(
                icon = Icons.Outlined.Translate,
                title = strings.languageSection
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppLanguage.entries.forEach { lang ->
                        val selected = settings.language == lang
                        Surface(
                            color = if (selected) EmeraldDim else SlateSurfaceElevated,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                1.dp,
                                if (selected) EmeraldBright else SlateOutline
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onSelectLanguage(lang) }
                                .testTag("lang_option_${lang.code}")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = lang.displayName,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) EmeraldBright else TextPrimary
                                )
                            }
                        }
                    }
                }
            }

            // 2. Default What You Scan
            SetupCard(
                icon = Icons.Outlined.Biotech,
                title = strings.focusFocusSection
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DiagnosticFocus.entries.forEach { focus ->
                        val selected = settings.diagnosticFocus == focus
                        Surface(
                            color = if (selected) EmeraldDim else SlateSurfaceElevated,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                1.dp,
                                if (selected) EmeraldBright else SlateOutline
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onSelectDiagnosticFocus(focus) }
                                .testTag("focus_option_${focus.code}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = strings.focusTitle(focus),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (selected) EmeraldBright else TextPrimary,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    modifier = Modifier.weight(1f)
                                )
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        tint = EmeraldBright,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3. Scan Mode & Offline Smart Pack (Simple, consumer-friendly controls)
            SetupCard(
                icon = Icons.Outlined.Psychology,
                title = strings.aiModeSection
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AiModeOptionCard(
                        title = strings.aiFastTitle,
                        description = strings.aiFastDesc,
                        selected = settings.aiEngineMode == AiEngineMode.FAST_CV,
                        onClick = { onSelectAiMode(AiEngineMode.FAST_CV) },
                        testTag = "ai_mode_fast"
                    )
                    AiModeOptionCard(
                        title = strings.aiSmolVlmTitle,
                        description = strings.aiSmolVlmDesc,
                        selected = settings.aiEngineMode == AiEngineMode.SMOLVLM_Q4,
                        onClick = { onSelectAiMode(AiEngineMode.SMOLVLM_Q4) },
                        testTag = "ai_mode_smolvlm"
                    )
                }

                HorizontalDivider(
                    color = SlateOutline.copy(alpha = 0.6f),
                    modifier = Modifier.padding(vertical = 4.dp)
                )

                Text(
                    text = strings.modelStudioTitle,
                    style = MaterialTheme.typography.labelLarge,
                    color = TextPrimary
                )

                when (smolVlmState) {
                    is SmolVlmState.NotDownloaded -> {
                        Text(
                            text = strings.modelStatusNotDownloaded,
                            style = MaterialTheme.typography.bodyMedium,
                            color = AmberFocus
                        )
                        Button(
                            onClick = onDownloadSmolVlm,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = EmeraldPrimary,
                                contentColor = EmeraldOnPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("download_smolvlm_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.CloudDownload,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(strings.downloadModelButton, fontWeight = FontWeight.Bold)
                        }
                    }

                    is SmolVlmState.Downloading -> {
                        Text(
                            text = "${strings.modelStatusDownloading}: ${smolVlmState.progressPercent}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = EmeraldBright
                        )
                        LinearProgressIndicator(
                            progress = { smolVlmState.progressPercent / 100f },
                            color = EmeraldBright,
                            trackColor = SlateSurfaceElevated,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )
                    }

                    is SmolVlmState.Ready -> {
                        val sizeSuffix = if (smolVlmState.cachedSizeMb > 0) {
                            " (${smolVlmState.cachedSizeMb} MB)"
                        } else {
                            ""
                        }
                        Surface(
                            color = EmeraldDim.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, EmeraldBright.copy(alpha = 0.5f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${strings.modelStatusCached}$sizeSuffix",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = EmeraldBright,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = EmeraldBright,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onRunSmolVlmTest,
                                enabled = !uiState.vlmTestState.isRunning,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = EmeraldPrimary,
                                    contentColor = EmeraldOnPrimary
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("test_run_smolvlm_button")
                            ) {
                                if (uiState.vlmTestState.isRunning) {
                                    CircularProgressIndicator(
                                        color = EmeraldOnPrimary,
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(strings.testingModelLabel, maxLines = 1)
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(strings.testRunButton, fontWeight = FontWeight.SemiBold)
                                }
                            }

                            OutlinedButton(
                                onClick = onClearSmolVlmCache,
                                border = BorderStroke(1.dp, SlateOutline),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("clear_smolvlm_cache_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = null,
                                    tint = AlertRed,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(strings.clearModelCacheButton, color = TextPrimary)
                            }
                        }
                    }

                    is SmolVlmState.Error -> {
                        Surface(
                            color = AlertRedDim,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = smolVlmState.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = AlertRed,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                        Button(
                            onClick = onDownloadSmolVlm,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = EmeraldPrimary,
                                contentColor = EmeraldOnPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("retry_download_smolvlm_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.CloudDownload,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(strings.downloadModelButton, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                val testState = uiState.vlmTestState
                if (testState.isRunning && testState.stageLabel.isNotBlank()) {
                    Text(
                        text = testState.stageLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = EmeraldBright
                    )
                }
                if (testState.subjectSummary != null || testState.errorMessage != null) {
                    Surface(
                        color = SlateSurfaceElevated,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(
                            1.dp,
                            if (testState.errorMessage == null) EmeraldBright.copy(alpha = 0.5f) else AlertRed
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (testState.subjectSummary != null) {
                                Text(
                                    text = "${strings.testPassedLabel} • ${(testState.latencyMs ?: 0) / 1000.0}s",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = EmeraldBright
                                )
                                Text(
                                    text = testState.subjectSummary,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary
                                )
                            } else if (testState.errorMessage != null) {
                                Text(
                                    text = testState.errorMessage,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = AlertRed
                                )
                            }
                        }
                    }
                }
            }

            // 4. Collapsible Advanced Optics & Tools Drawer (Collapsed by Default)
            Card(
                colors = CardDefaults.cardColors(containerColor = SlateSurface),
                border = BorderStroke(1.dp, SlateOutline),
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clickable { advancedExpanded = !advancedExpanded }
                        .padding(14.dp)
                        .testTag("advanced_tools_toggle"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Tune,
                            contentDescription = null,
                            tint = EmeraldBright,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = strings.advancedToolsTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                            Text(
                                text = strings.advancedToolsSubtitle,
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                        }
                    }
                    Icon(
                        imageVector = if (advancedExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = strings.advancedToolsTitle,
                        tint = TextSecondary
                    )
                }
            }

            AnimatedVisibility(visible = advancedExpanded) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    // Camera Lens Picker
                    SetupCard(
                        icon = Icons.Outlined.CenterFocusStrong,
                        title = strings.lensPickerSection
                    ) {
                        val activeLens = uiState.availableLenses.firstOrNull {
                            it.id == (settings.selectedLensId ?: uiState.activeLockedLensId)
                        }
                        val lensLabel = if (activeLens != null) {
                            val primaryTag = if (activeLens.isPrimary1x) " (${strings.lensPrimaryTag})" else ""
                            "Camera ${activeLens.id} • ${String.format(Locale.US, "%.1f", activeLens.focalLengthMm)}mm$primaryTag"
                        } else {
                            "Camera ${uiState.activeLockedLensId} (${strings.lensPrimaryTag})"
                        }

                        ExposedDropdownMenuBox(
                            expanded = lensMenuExpanded,
                            onExpandedChange = { lensMenuExpanded = !lensMenuExpanded }
                        ) {
                            OutlinedTextField(
                                value = lensLabel,
                                onValueChange = {},
                                readOnly = true,
                                trailingIcon = {
                                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = lensMenuExpanded)
                                },
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = EmeraldBright,
                                    unfocusedBorderColor = SlateOutline,
                                    focusedTextColor = TextPrimary,
                                    unfocusedTextColor = TextPrimary
                                ),
                                modifier = Modifier
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                    .fillMaxWidth()
                                    .testTag("lens_picker_dropdown")
                            )

                            ExposedDropdownMenu(
                                expanded = lensMenuExpanded,
                                onDismissRequest = { lensMenuExpanded = false },
                                containerColor = SlateSurfaceElevated
                            ) {
                                uiState.availableLenses.forEach { lens ->
                                    val itemTag = if (lens.isPrimary1x) " (${strings.lensPrimaryTag})" else ""
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = "Camera ${lens.id} • ${String.format(Locale.US, "%.1f", lens.focalLengthMm)}mm$itemTag",
                                                color = TextPrimary
                                            )
                                        },
                                        onClick = {
                                            onSelectLens(lens.id)
                                            lensMenuExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Lighting Brightness Slider
                    SetupCard(
                        icon = Icons.Outlined.BrightnessMedium,
                        title = strings.exposureSection
                    ) {
                        val minEv = uiState.exposureRangeMin.toFloat()
                        val maxEv = uiState.exposureRangeMax.toFloat().coerceAtLeast(minEv + 1f)
                        val evValue = settings.exposureComp.toFloat().coerceIn(minEv, maxEv)
                        val evStops = settings.exposureComp * uiState.exposureStep

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = strings.exposureHint,
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = String.format(Locale.US, "%+.1f", evStops),
                                style = MaterialTheme.typography.labelMedium,
                                color = EmeraldBright
                            )
                        }

                        Slider(
                            value = evValue,
                            onValueChange = { onExposureChange(it.roundToInt()) },
                            valueRange = minEv..maxEv,
                            colors = SliderDefaults.colors(
                                thumbColor = EmeraldBright,
                                activeTrackColor = EmeraldPrimary,
                                inactiveTrackColor = SlateSurfaceElevated
                            ),
                            modifier = Modifier.testTag("exposure_slider")
                        )
                    }

                    // Blank-Slide Lighting Balance
                    SetupCard(
                        icon = Icons.Default.CameraAlt,
                        title = strings.flatFieldSection
                    ) {
                        Text(
                            text = if (uiState.hasFlatFieldCalibration) {
                                strings.flatFieldActive
                            } else {
                                strings.flatFieldInactive
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (uiState.hasFlatFieldCalibration) EmeraldBright else TextSecondary
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = onCaptureBlankSlide,
                                enabled = !uiState.isCalibratingBlankSlide,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = EmeraldPrimary,
                                    contentColor = EmeraldOnPrimary
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("capture_blank_slide_button")
                            ) {
                                if (uiState.isCalibratingBlankSlide) {
                                    CircularProgressIndicator(
                                        color = EmeraldOnPrimary,
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Text(strings.captureBlankSlide, fontWeight = FontWeight.SemiBold)
                                }
                            }

                            if (uiState.hasFlatFieldCalibration) {
                                OutlinedButton(
                                    onClick = onClearFlatField,
                                    border = BorderStroke(1.dp, SlateOutline),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("clear_calibration_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Clear,
                                        contentDescription = null,
                                        tint = TextPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(strings.clearCalibration, color = TextPrimary)
                                }
                            }
                        }
                    }

                    // 1 mm Ruler Scale
                    SetupCard(
                        icon = Icons.Outlined.Straighten,
                        title = strings.rulerCalibrationSection
                    ) {
                        Text(
                            text = strings.rulerHelper,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )

                        OutlinedTextField(
                            value = rulerInputText,
                            onValueChange = { raw ->
                                rulerInputText = raw
                                raw.toFloatOrNull()?.let { parsed ->
                                    if (parsed in 5f..300f) {
                                        onRulerCalibrationChange(parsed)
                                    }
                                }
                            },
                            label = { Text(strings.rulerInputLabel) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = EmeraldBright,
                                unfocusedBorderColor = SlateOutline,
                                focusedLabelColor = EmeraldBright,
                                unfocusedLabelColor = TextSecondary,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("ruler_calibration_input")
                        )

                        Surface(
                            color = SlateSurfaceElevated,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, SlateOutline)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${strings.magnificationReadout} (${String.format(Locale.US, "%.1fx", settings.zoomFactor)})",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary
                                )
                                Text(
                                    text = "~${effectiveMag}x • ${String.format(Locale.US, "%.2f", umPerPx)} µm/px",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = EmeraldBright
                                )
                            }
                        }
                    }

                    // Custom Vision Instructions + Memory Info
                    SetupCard(
                        icon = Icons.Default.AutoAwesome,
                        title = strings.promptStudioTitle
                    ) {
                        Text(
                            text = strings.promptHelper,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DiagnosticFocus.entries.forEach { focus ->
                                val selected = promptStudioFocus == focus
                                Surface(
                                    color = if (selected) EmeraldDim else SlateSurfaceElevated,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) EmeraldBright else SlateOutline
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { promptStudioFocus = focus }
                                        .testTag("prompt_mode_tab_${focus.code}")
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = 4.dp)
                                    ) {
                                        Text(
                                            text = strings.focusPill(focus),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (selected) EmeraldBright else TextPrimary,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }

                        OutlinedTextField(
                            value = promptDraft,
                            onValueChange = { updated ->
                                promptDraft = updated
                                onCustomPromptChange(promptStudioFocus, updated)
                            },
                            label = { Text(strings.promptEditorLabel) },
                            minLines = 3,
                            maxLines = 6,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = EmeraldBright,
                                unfocusedBorderColor = SlateOutline,
                                focusedLabelColor = EmeraldBright,
                                unfocusedLabelColor = TextSecondary,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("smolvlm_prompt_editor")
                        )

                        OutlinedButton(
                            onClick = {
                                promptDraft = onRegenerateSmartPrompt(promptStudioFocus)
                            },
                            border = BorderStroke(1.dp, EmeraldBright.copy(alpha = 0.65f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("generate_smart_prompt_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = EmeraldBright,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(strings.generatePromptButton, color = EmeraldBright, fontWeight = FontWeight.SemiBold)
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Memory,
                                    contentDescription = null,
                                    tint = TextSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = strings.deviceRamLabel,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary
                                )
                            }
                            Text(
                                text = "${String.format(Locale.US, "%.1f", uiState.deviceRamGb)} GB",
                                style = MaterialTheme.typography.labelMedium,
                                color = EmeraldBright
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SetupCard(
    icon: ImageVector,
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(1.dp, SlateOutline),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = EmeraldBright,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
            }
            content()
        }
    }
}

@Composable
private fun AiModeOptionCard(
    title: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        color = if (selected) EmeraldDim else SlateSurfaceElevated,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (selected) EmeraldBright else SlateOutline),
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (selected) EmeraldBright else TextPrimary
                )
                if (selected) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = EmeraldBright,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
        }
    }
}
