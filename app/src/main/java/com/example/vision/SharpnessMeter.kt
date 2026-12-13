package com.example.vision

import android.graphics.Bitmap
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.roundToInt

object SharpnessMeter {

    const val FOCUSED_THRESHOLD = 55

    /**
     * Computes a 0..100 sharpness score using a 3x3 discrete Laplacian variance
     * over a centered ROI patch (adapts patch size when high digital crop 4x-10x is active).
     */
    fun computeLaplacianSharpness(
        luma: ByteArray,
        width: Int,
        height: Int,
        rowStride: Int,
        digitalZoomFactor: Float = 1.0f
    ): Int {
        if (width < 12 || height < 12 || luma.isEmpty()) return 0

        val basePatch = min(180, min(width, height) - 4)
        val zoomScale = digitalZoomFactor.coerceIn(1.0f, 3.5f)
        val patchSize = (basePatch / zoomScale).roundToInt().coerceIn(48, basePatch)
        if (patchSize < 8) return 0

        val startX = (width - patchSize) / 2
        val startY = (height - patchSize) / 2
        val endX = startX + patchSize - 1
        val endY = startY + patchSize - 1

        var sum = 0.0
        var sumSq = 0.0
        var count = 0

        val step = if (patchSize <= 80) 1 else 2
        var y = startY + 1
        while (y < endY) {
            val rowOffset = y * rowStride
            val prevRowOffset = (y - 1) * rowStride
            val nextRowOffset = (y + 1) * rowStride

            var x = startX + 1
            while (x < endX) {
                val centerIdx = rowOffset + x
                if (centerIdx + 1 >= luma.size || nextRowOffset + x >= luma.size) break

                val c = luma[centerIdx].toInt() and 0xFF
                val l = luma[rowOffset + x - 1].toInt() and 0xFF
                val r = luma[rowOffset + x + 1].toInt() and 0xFF
                val t = luma[prevRowOffset + x].toInt() and 0xFF
                val b = luma[nextRowOffset + x].toInt() and 0xFF

                val lap = (l + r + t + b - 4 * c).toDouble()
                sum += lap
                sumSq += lap * lap
                count++
                x += step
            }
            y += step
        }

        if (count == 0) return 0
        val mean = sum / count
        val variance = (sumSq / count) - (mean * mean)
        return varianceToScore(variance)
    }

    fun computeLaplacianSharpnessFromBitmap(bitmap: Bitmap): Int {
        val w = bitmap.width
        val h = bitmap.height
        val patch = min(180, min(w, h))
        val startX = (w - patch) / 2
        val startY = (h - patch) / 2
        val pixels = IntArray(patch * patch)
        bitmap.getPixels(pixels, 0, patch, startX, startY, patch, patch)
        val luma = ByteArray(pixels.size)
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            luma[i] = ((r * 77 + g * 150 + b * 29) shr 8).toByte()
        }
        return computeLaplacianSharpness(luma, patch, patch, patch, 1.0f)
    }

    internal fun varianceToScore(variance: Double): Int {
        if (variance <= 1.0) return 0
        val normalized = (ln(variance) / ln(650.0)) * 100.0
        return normalized.toInt().coerceIn(0, 100)
    }
}
