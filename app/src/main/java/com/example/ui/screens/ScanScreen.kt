package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.AppSettings
import com.example.localization.UiStrings
import com.example.model.DiagnosticFocus
import com.example.model.ZoomAnchor
import com.example.ui.MicroscopeUiState
import com.example.ui.components.MagnificationRulerGrid
import com.example.ui.theme.AmberDim
import com.example.ui.theme.AmberFocus
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldDim
import com.example.ui.theme.EmeraldOnPrimary
import com.example.ui.theme.EmeraldPrimary
import com.example.ui.theme.SlateBg
import com.example.ui.theme.SlateOutline
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SlateSurfaceElevated
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.vision.ScaleBarRenderer
import com.example.vision.SharpnessMeter
import java.util.Locale
import kotlin.math.abs

@Composable
fun ScanScreen(
    settings: AppSettings,
    uiState: MicroscopeUiState,
    strings: UiStrings,
    onCycleLanguage: () -> Unit,
    onSelectFocusMode: (DiagnosticFocus) -> Unit,
    onDismissSafetyBanner: () -> Unit,
    onZoomFactorChange: (Float) -> Unit,
    onBindCamera: (androidx.lifecycle.LifecycleOwner, PreviewView) -> Unit,
    onCaptureAndAnalyze: () -> Unit,
    onImportSlideUri: (Uri) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        uri?.let(onImportSlideUri)
    }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    LaunchedEffect(
        hasCameraPermission,
        uiState.lensesEnumerated,
        settings.selectedLensId
    ) {
        if (hasCameraPermission && uiState.lensesEnumerated) {
            onBindCamera(lifecycleOwner, previewView)
        }
    }

    val effectiveMag = ScaleBarRenderer.computeEffectiveMagnification(
        ruler1MmMeasuredOnScreenMm = settings.rulerCalibrationMm,
        digitalZoomFactor = settings.zoomFactor
    )

    val isFocused = uiState.liveSharpnessPercent >= SharpnessMeter.FOCUSED_THRESHOLD
    val animatedSharpnessSweep by animateFloatAsState(
        targetValue = (uiState.liveSharpnessPercent.coerceIn(0, 100) / 100f) * 360f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "sharpness_arc_sweep"
    )
    val animatedRingColor by animateColorAsState(
        targetValue = if (isFocused) EmeraldBright else AmberFocus,
        label = "sharpness_ring_color"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0x2616A34A),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.5f, 0f),
                        radius = size.width * 0.95f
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
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Clean 1-Row Consumer Header: App Title + Gallery Import + Language Toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.appTitle,
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = SlateSurfaceElevated,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SlateOutline),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = !uiState.isAnalyzing) {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }
                            .testTag("header_import_slide_button")
                    ) {
                        Box(
                            modifier = Modifier.padding(10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.PhotoLibrary,
                                contentDescription = strings.importPhotoLabel,
                                tint = EmeraldBright,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Surface(
                        color = SlateSurfaceElevated,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SlateOutline),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onCycleLanguage)
                            .testTag("quick_language_toggle")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Translate,
                                contentDescription = strings.languageSection,
                                tint = EmeraldBright,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = settings.language.shortBadge,
                                style = MaterialTheme.typography.labelLarge,
                                color = TextPrimary
                            )
                        }
                    }
                }
            }

            // Dismissible 1-line UV lid safety reminder
            AnimatedVisibility(visible = !settings.safetyBannerDismissed) {
                Surface(
                    color = EmeraldDim.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, EmeraldPrimary.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Shield,
                            contentDescription = null,
                            tint = EmeraldBright,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = strings.uvcSafetyPrompt,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = onDismissSafetyBanner,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("confirm_uvc_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = EmeraldBright,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = strings.uvcConfirmAction,
                                color = EmeraldBright,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }

            // Square Microscope Viewfinder (luminous emerald ring, animated sharpness arc & 1x-10x right ruler)
            Surface(
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.5.dp, animatedRingColor.copy(alpha = 0.45f)),
                color = Color.Black,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clipToBounds(),
                    contentAlignment = Alignment.Center
                ) {
                    if (hasCameraPermission && uiState.cameraError == null) {
                        AndroidView(
                            factory = { previewView },
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = settings.zoomFactor
                                    scaleY = settings.zoomFactor
                                }
                        )

                        // Luminous Emerald Dual-Ring Aperture + Animated Sharpness Arc
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val center = Offset(size.width / 2f, size.height / 2f)
                            val radius = size.minDimension * 0.40f
                            val arcRadius = radius + 6.dp.toPx()

                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        animatedRingColor.copy(alpha = if (isFocused) 0.16f else 0.08f),
                                        Color.Transparent
                                    ),
                                    center = center,
                                    radius = arcRadius + 16.dp.toPx()
                                ),
                                radius = arcRadius + 16.dp.toPx(),
                                center = center
                            )

                            drawCircle(
                                color = animatedRingColor.copy(alpha = 0.38f),
                                radius = radius,
                                center = center,
                                style = Stroke(width = 1.5.dp.toPx())
                            )

                            drawCircle(
                                color = Color.White.copy(alpha = 0.12f),
                                radius = arcRadius,
                                center = center,
                                style = Stroke(width = 3.dp.toPx())
                            )

                            drawArc(
                                color = animatedRingColor,
                                startAngle = -90f,
                                sweepAngle = animatedSharpnessSweep,
                                useCenter = false,
                                topLeft = Offset(center.x - arcRadius, center.y - arcRadius),
                                size = Size(arcRadius * 2f, arcRadius * 2f),
                                style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round)
                            )

                            if (settings.zoomFactor >= 3.0f) {
                                val gridColor = Color(0x2AF1F5F9)
                                val thirdW = size.width / 3f
                                val thirdH = size.height / 3f
                                drawLine(gridColor, Offset(thirdW, 0f), Offset(thirdW, size.height), 1.dp.toPx())
                                drawLine(gridColor, Offset(thirdW * 2f, 0f), Offset(thirdW * 2f, size.height), 1.dp.toPx())
                                drawLine(gridColor, Offset(0f, thirdH), Offset(size.width, thirdH), 1.dp.toPx())
                                drawLine(gridColor, Offset(0f, thirdH * 2f), Offset(size.width, thirdH * 2f), 1.dp.toPx())
                            }

                            val tick = 14.dp.toPx()
                            drawLine(
                                color = Color(0x66F1F5F9),
                                start = Offset(center.x - tick, center.y),
                                end = Offset(center.x + tick, center.y),
                                strokeWidth = 1.5.dp.toPx()
                            )
                            drawLine(
                                color = Color(0x66F1F5F9),
                                start = Offset(center.x, center.y - tick),
                                end = Offset(center.x, center.y + tick),
                                strokeWidth = 1.5.dp.toPx()
                            )
                        }

                        // Frosted Live Focus Status Pill
                        Surface(
                            color = if (isFocused) EmeraldDim.copy(alpha = 0.88f) else AmberDim.copy(alpha = 0.88f),
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, animatedRingColor),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(12.dp)
                                .testTag("live_sharpness_badge")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(animatedRingColor)
                                )
                                Text(
                                    text = "${uiState.liveSharpnessPercent}% • " +
                                        if (isFocused) strings.sharpnessFocused else strings.sharpnessAdjust,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = animatedRingColor,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        // Right-Side Vertical Magnification Ruler Grid (1x to 10x)
                        MagnificationRulerGrid(
                            zoomFactor = settings.zoomFactor,
                            effectiveMagnification = effectiveMag,
                            onZoomChange = onZoomFactorChange,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .fillMaxHeight()
                                .padding(top = 12.dp, bottom = 12.dp, end = 8.dp)
                        )

                        // Frosted Zoom Readout Pill (bottom-left)
                        Surface(
                            color = SlateBg.copy(alpha = 0.82f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, SlateOutline),
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(12.dp)
                        ) {
                            Text(
                                text = "${strings.magnificationLabel} ${String.format(Locale.US, "%.1fx", settings.zoomFactor)} (~${effectiveMag}x)",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    } else {
                        // Camera Permission or Hardware Fallback Card
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(SlateSurface)
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.CameraAlt,
                                contentDescription = null,
                                tint = EmeraldBright,
                                modifier = Modifier.size(44.dp)
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = strings.cameraPermissionTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = uiState.cameraError ?: strings.cameraPermissionBody,
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            if (!hasCameraPermission) {
                                Button(
                                    onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("grant_camera_button")
                                ) {
                                    Text(strings.grantCameraPermission, color = EmeraldOnPrimary)
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                            }
                            OutlinedButton(
                                onClick = {
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                border = BorderStroke(1.dp, SlateOutline),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("import_slide_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PhotoLibrary,
                                    contentDescription = null,
                                    tint = EmeraldBright,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(strings.loadSampleSlide, color = TextPrimary)
                            }
                        }
                    }

                    if (uiState.isAnalyzing) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(SlateBg.copy(alpha = 0.8f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(color = EmeraldBright)
                                Text(
                                    text = strings.analyzingSpecimen,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary
                                )
                            }
                        }
                    }
                }
            }

            // Quick Digital Zoom Presets (1x, 2.5x, 5x, 10x)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ZoomAnchor.entries.forEach { anchor ->
                    val selected = abs(settings.zoomFactor - anchor.factor) < 0.25f
                    val anchorMag = ScaleBarRenderer.computeEffectiveMagnification(
                        settings.rulerCalibrationMm,
                        anchor.factor
                    )
                    Surface(
                        color = if (selected) EmeraldDim else SlateSurfaceElevated,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(
                            1.dp,
                            if (selected) EmeraldBright else SlateOutline
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onZoomFactorChange(anchor.factor) }
                            .testTag("zoom_preset_${anchor.name}")
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = anchor.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) EmeraldBright else TextPrimary
                            )
                            Text(
                                text = "~${anchorMag}x",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) EmeraldBright else TextSecondary
                            )
                        }
                    }
                }
            }

            // Clear 3-Pill Scan Mode Bar Directly Above Shutter
            Surface(
                color = SlateSurface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, SlateOutline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    DiagnosticFocus.entries.forEach { focus ->
                        val selected = settings.diagnosticFocus == focus
                        Surface(
                            color = if (selected) EmeraldDim else Color.Transparent,
                            shape = RoundedCornerShape(10.dp),
                            border = if (selected) BorderStroke(1.dp, EmeraldBright.copy(alpha = 0.7f)) else null,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onSelectFocusMode(focus) }
                                .testTag("scan_mode_pill_${focus.code}")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            ) {
                                Text(
                                    text = strings.focusPill(focus),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) EmeraldBright else TextSecondary,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }

            // Primary Emerald CTA Button: "Scan Specimen"
            Button(
                onClick = onCaptureAndAnalyze,
                enabled = hasCameraPermission && uiState.cameraError == null && !uiState.isAnalyzing,
                colors = ButtonDefaults.buttonColors(
                    containerColor = EmeraldPrimary,
                    contentColor = Color.White,
                    disabledContainerColor = SlateSurfaceElevated,
                    disabledContentColor = TextSecondary
                ),
                border = BorderStroke(
                    1.dp,
                    if (hasCameraPermission && uiState.cameraError == null) {
                        EmeraldBright.copy(alpha = 0.6f)
                    } else {
                        SlateOutline
                    }
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .testTag("capture_analyze_button")
            ) {
                Icon(
                    imageVector = Icons.Default.CameraAlt,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = strings.captureAndAnalyze,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
