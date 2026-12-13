package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldDim
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SlateBg
import com.example.ui.theme.SlateOutline
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Vertical ruler grid placed on the right side of the microscope viewfinder (1x at bottom to 10x at top).
 * Supports both tap-to-jump and smooth vertical drag scrubbing.
 */
@Composable
fun MagnificationRulerGrid(
    zoomFactor: Float,
    effectiveMagnification: Int,
    onZoomChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val minZoom = 1.0f
    val maxZoom = 10.0f
    val clampedZoom = zoomFactor.coerceIn(minZoom, maxZoom)
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    var rulerHeightPx by remember { mutableIntStateOf(1) }

    val yFraction = 1f - ((clampedZoom - minZoom) / (maxZoom - minZoom))
    val paddingPx = with(density) { 14.dp.toPx() }

    fun yToZoom(yPx: Float, totalHeightPx: Int, snapHalfStep: Boolean): Float {
        val usable = (totalHeightPx - paddingPx * 2).coerceAtLeast(1f)
        val norm = ((yPx - paddingPx) / usable).coerceIn(0f, 1f)
        val raw = maxZoom - norm * (maxZoom - minZoom)
        return if (snapHalfStep) {
            ((raw * 2f).roundToInt() / 2f).coerceIn(minZoom, maxZoom)
        } else {
            raw.coerceIn(minZoom, maxZoom)
        }
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Floating active magnification pill aligned vertically with thumb
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .padding(vertical = 4.dp)
        ) {
            val pillOffsetY = ((rulerHeightPx - paddingPx * 2) * yFraction + paddingPx - with(density) { 15.dp.toPx() })
                .roundToInt()
                .coerceIn(0, (rulerHeightPx - with(density) { 30.dp.toPx() }.roundToInt()).coerceAtLeast(0))

            Surface(
                color = EmeraldDim.copy(alpha = 0.92f),
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, EmeraldBright),
                modifier = Modifier
                    .offset { IntOffset(0, pillOffsetY) }
                    .testTag("ruler_active_mag_pill")
            ) {
                Text(
                    text = "${String.format(Locale.US, "%.1fx", clampedZoom)} • ~${effectiveMagnification}x",
                    style = MaterialTheme.typography.labelSmall,
                    color = EmeraldBright,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        // Right-side vertical ruler grid rail (1x to 10x)
        Box(
            modifier = Modifier
                .width(58.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(12.dp))
                .background(SlateBg.copy(alpha = 0.78f))
                .onSizeChanged { rulerHeightPx = it.height }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        onZoomChange(yToZoom(offset.y, size.height, snapHalfStep = true))
                    }
                }
                .pointerInput(Unit) {
                    var lastDraggedZoom = clampedZoom
                    detectVerticalDragGestures(
                        onDragEnd = {
                            val snapped = ((lastDraggedZoom * 2f).roundToInt() / 2f).coerceIn(minZoom, maxZoom)
                            onZoomChange(snapped)
                        }
                    ) { change, _ ->
                        change.consume()
                        val nextZoom = yToZoom(change.position.y, size.height, snapHalfStep = false)
                        lastDraggedZoom = nextZoom
                        onZoomChange(nextZoom)
                    }
                }
                .testTag("magnification_ruler_grid")
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val usableHeight = (size.height - paddingPx * 2).coerceAtLeast(1f)
                val borderRectStroke = 1.dp.toPx()

                // Subtle vertical grid spine
                drawLine(
                    color = SlateOutline,
                    start = Offset(size.width - 10.dp.toPx(), paddingPx),
                    end = Offset(size.width - 10.dp.toPx(), size.height - paddingPx),
                    strokeWidth = borderRectStroke
                )

                val majorLevels = setOf(10, 15, 20, 5) // 0.5x steps: 5->2.5x, 10->5x, 15->7.5x, 20->10x, 2->1x
                val labelStyle = TextStyle(
                    fontFamily = MonoFontFamily,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextSecondary
                )

                for (step in 2..20) {
                    val zoomVal = step * 0.5f
                    val frac = 1f - ((zoomVal - minZoom) / (maxZoom - minZoom))
                    val y = paddingPx + frac * usableHeight
                    val isMajor = step == 2 || step in majorLevels

                    val tickLen = if (isMajor) 14.dp.toPx() else 7.dp.toPx()
                    val tickColor = if (isMajor) TextPrimary.copy(alpha = 0.78f) else SlateOutline
                    drawLine(
                        color = tickColor,
                        start = Offset(size.width - 10.dp.toPx() - tickLen, y),
                        end = Offset(size.width - 6.dp.toPx(), y),
                        strokeWidth = if (isMajor) 1.8.dp.toPx() else 1.dp.toPx()
                    )

                    if (isMajor) {
                        val label = if (zoomVal % 1f == 0f) "${zoomVal.toInt()}x" else "${zoomVal}x"
                        val measured = textMeasurer.measure(label, style = labelStyle)
                        drawText(
                            textLayoutResult = measured,
                            topLeft = Offset(
                                x = 5.dp.toPx(),
                                y = y - measured.size.height / 2f
                            )
                        )
                    }
                }

                // Active emerald pointer across grid
                val activeY = paddingPx + yFraction * usableHeight
                drawLine(
                    color = EmeraldBright,
                    start = Offset(2.dp.toPx(), activeY),
                    end = Offset(size.width - 4.dp.toPx(), activeY),
                    strokeWidth = 2.5.dp.toPx()
                )
                drawCircle(
                    color = EmeraldBright,
                    radius = 4.5.dp.toPx(),
                    center = Offset(size.width - 10.dp.toPx(), activeY)
                )
                drawCircle(
                    color = Color.White,
                    radius = 2.dp.toPx(),
                    center = Offset(size.width - 10.dp.toPx(), activeY)
                )
            }
        }
    }
}
