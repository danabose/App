package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.outlined.Biotech
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.localization.AppLanguage
import com.example.localization.LocalizationProvider
import com.example.localization.UiStrings
import com.example.model.AiEngineMode
import com.example.model.AnalysisResult
import com.example.model.ConfidenceLevel
import com.example.model.DiagnosticFocus
import com.example.ui.theme.AlertRed
import com.example.ui.theme.AlertRedDim
import com.example.ui.theme.AmberDim
import com.example.ui.theme.AmberFocus
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldDim
import com.example.ui.theme.EmeraldPrimary
import com.example.ui.theme.SlateOutline
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SlateSurfaceElevated
import com.example.ui.theme.SlateSurfaceHigh
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalysisResultSheet(
    result: AnalysisResult,
    strings: UiStrings,
    language: AppLanguage,
    isReadOnlyHistory: Boolean = false,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler { onDismiss() }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var specimenTag by remember(result.id) { mutableStateOf(result.specimenTag) }
    var labDetailsExpanded by remember(result.id) { mutableStateOf(false) }

    val bitmap by produceState<Bitmap?>(initialValue = null, result.imagePath) {
        value = withContext(Dispatchers.IO) {
            BitmapFactory.decodeFile(result.imagePath)
        }
    }

    val resolvedSubject = result.customSubjectText
        ?: LocalizationProvider.resolveFinding(result.subjectKey, language)
    val resolvedObservations = if (result.customObservations.isNotEmpty()) {
        result.customObservations
    } else {
        result.observationKeys.map { LocalizationProvider.resolveFinding(it, language) }
    }
    val resolvedNextAction = result.customNextActionText
        ?: LocalizationProvider.resolveFinding(result.nextActionKey, language)

    val hasLabDetails = !isReadOnlyHistory ||
        result.fallbackToFastTriggered ||
        result.flatFieldApplied ||
        result.micronsPerPixel > 0.0

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SlateSurface,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Science,
                        contentDescription = null,
                        tint = EmeraldBright
                    )
                    Text(
                        text = strings.resultTitle,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("close_result_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = strings.closeLabel,
                        tint = TextSecondary
                    )
                }
            }

            // Specimen Image with Simple Zoom & Focus Badges
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(SlateSurfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                val bmp = bitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = resolvedSubject,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.Biotech,
                        contentDescription = null,
                        tint = EmeraldBright.copy(alpha = 0.5f),
                        modifier = Modifier.size(56.dp)
                    )
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ResultBadge(
                        text = "${String.format(Locale.US, "%.1fx", result.zoomFactor)} (~${result.effectiveMagnification}x)",
                        bg = SlateSurface.copy(alpha = 0.88f),
                        fg = TextPrimary
                    )
                    ResultBadge(
                        text = "${strings.sharpnessLabel} ${result.sharpnessPercent}%",
                        bg = if (result.sharpnessPercent >= 55) EmeraldDim else AmberDim,
                        fg = if (result.sharpnessPercent >= 55) EmeraldBright else AmberFocus
                    )
                    if (result.aiModeUsed == AiEngineMode.SMOLVLM_Q4) {
                        ResultBadge(
                            text = strings.vlmPoweredBadge,
                            bg = EmeraldDim,
                            fg = EmeraldBright
                        )
                    }
                }
            }

            // Main Finding Summary Card
            Card(
                colors = CardDefaults.cardColors(containerColor = SlateSurfaceElevated),
                border = BorderStroke(1.dp, SlateOutline),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = strings.identifiedSubjectLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary
                        )
                        val (confBg, confFg) = when (result.confidence) {
                            ConfidenceLevel.HIGH -> EmeraldDim to EmeraldBright
                            ConfidenceLevel.MODERATE -> AmberDim to AmberFocus
                            ConfidenceLevel.LOW_REFOCUS -> AlertRedDim to AlertRed
                        }
                        ResultBadge(
                            text = strings.confidenceText(result.confidence),
                            bg = confBg,
                            fg = confFg
                        )
                    }

                    Text(
                        text = resolvedSubject,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Mode C Visual Screen Reminder
            if (result.focus == DiagnosticFocus.BASIC_SCREENING) {
                Surface(
                    color = AmberDim,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, AmberFocus.copy(alpha = 0.6f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            tint = AmberFocus
                        )
                        Text(
                            text = strings.screeningDisclaimer,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary
                        )
                    }
                }
            }

            // What We Found
            Card(
                colors = CardDefaults.cardColors(containerColor = SlateSurfaceElevated),
                border = BorderStroke(1.dp, SlateOutline),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = strings.observationsLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = EmeraldBright
                    )
                    resolvedObservations.forEach { obsText ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = EmeraldPrimary,
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .size(16.dp)
                            )
                            Text(
                                text = obsText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary
                            )
                        }
                    }
                }
            }

            // What To Do Next
            Card(
                colors = CardDefaults.cardColors(containerColor = EmeraldDim.copy(alpha = 0.55f)),
                border = BorderStroke(1.dp, EmeraldPrimary.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = strings.nextActionLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = EmeraldBright
                    )
                    Text(
                        text = resolvedNextAction,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary
                    )
                }
            }

            // Expandable Lab Details & Measurements (Collapsed by Default)
            if (hasLabDetails) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SlateSurfaceElevated),
                    border = BorderStroke(1.dp, SlateOutline),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .clickable { labDetailsExpanded = !labDetailsExpanded }
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                                .testTag("lab_details_toggle"),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = strings.labDetailsTitle,
                                style = MaterialTheme.typography.labelLarge,
                                color = TextSecondary
                            )
                            Icon(
                                imageVector = if (labDetailsExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = strings.labDetailsTitle,
                                tint = TextSecondary
                            )
                        }

                        AnimatedVisibility(visible = labDetailsExpanded) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (result.fallbackToFastTriggered) {
                                    Surface(
                                        color = AmberDim,
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, AmberFocus.copy(alpha = 0.45f))
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Info,
                                                contentDescription = null,
                                                tint = AmberFocus,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(
                                                text = strings.vlmFallbackNotice,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = AmberFocus
                                            )
                                        }
                                    }
                                }

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${strings.scaleLabel}: ${String.format(Locale.US, "%.2f", result.micronsPerPixel)} µm/px",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary
                                    )
                                    if (result.flatFieldApplied) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.VerifiedUser,
                                                contentDescription = null,
                                                tint = EmeraldBright,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                text = strings.flatFieldAppliedLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = EmeraldBright
                                            )
                                        }
                                    }
                                }

                                if (!isReadOnlyHistory) {
                                    val stressPct = (result.metrics.rustRatioPercent + result.metrics.necroticRatioPercent)
                                        .coerceIn(0, 100)
                                    Text(
                                        text = strings.metricsLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = TextSecondary
                                    )
                                    MetricBarRow(
                                        label = strings.metricEdgeLabel,
                                        percent = result.metrics.edgeDensityPercent,
                                        color = EmeraldBright
                                    )
                                    MetricBarRow(
                                        label = strings.metricChlorophyllLabel,
                                        percent = result.metrics.chlorophyllRatioPercent,
                                        color = EmeraldPrimary
                                    )
                                    MetricBarRow(
                                        label = strings.metricStressLabel,
                                        percent = stressPct,
                                        color = AmberFocus
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (!isReadOnlyHistory) {
                OutlinedTextField(
                    value = specimenTag,
                    onValueChange = { specimenTag = it },
                    label = { Text(strings.specimenTagLabel) },
                    singleLine = true,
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
                        .testTag("specimen_tag_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        border = BorderStroke(1.dp, SlateOutline),
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("scan_again_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            tint = TextPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.scanAgain, color = TextPrimary)
                    }

                    Button(
                        onClick = { onSave(specimenTag) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = EmeraldPrimary,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("save_scan_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.BookmarkAdd,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(strings.saveScan, fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(containerColor = SlateSurfaceHigh),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                ) {
                    Text(strings.closeLabel, color = TextPrimary)
                }
            }
        }
    }
}

@Composable
private fun MetricBarRow(label: String, percent: Int, color: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary
            )
            Text(
                text = "${percent.coerceIn(0, 100)}%",
                style = MaterialTheme.typography.labelMedium,
                color = color
            )
        }
        LinearProgressIndicator(
            progress = { (percent.coerceIn(0, 100)) / 100f },
            color = color,
            trackColor = SlateSurface,
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
        )
    }
}

@Composable
private fun ResultBadge(text: String, bg: Color, fg: Color) {
    Surface(
        color = bg,
        shape = RoundedCornerShape(999.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}
