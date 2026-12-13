package com.example.vision

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.min
import kotlin.math.roundToInt

object ScaleBarRenderer {

    const val ROI_SIZE = 512
    private const val REFERENCE_VIEWFINDER_MM = 72.0f

    /**
     * Computes microns per pixel on the 512x512 captured ROI for 1.0x..10.0x digital crop.
     */
    fun computeMicronsPerPixel(
        ruler1MmMeasuredOnScreenMm: Float,
        digitalZoomFactor: Float
    ): Double {
        val safeRulerMm = ruler1MmMeasuredOnScreenMm.coerceIn(5.0f, 300.0f)
        val safeZoom = digitalZoomFactor.coerceIn(1.0f, 10.0f)
        val fov1xMicrons = (REFERENCE_VIEWFINDER_MM / safeRulerMm) * 1000.0
        val fovZoomedMicrons = fov1xMicrons / safeZoom
        return fovZoomedMicrons / ROI_SIZE.toDouble()
    }

    fun computeEffectiveMagnification(
        ruler1MmMeasuredOnScreenMm: Float,
        digitalZoomFactor: Float
    ): Int {
        val safeRulerMm = ruler1MmMeasuredOnScreenMm.coerceIn(5.0f, 300.0f)
        val safeZoom = digitalZoomFactor.coerceIn(1.0f, 10.0f)
        return (safeRulerMm * safeZoom).roundToInt().coerceIn(10, 1500)
    }

    /**
     * Pure centered 1x sensor square crop up to 10x scaled cleanly to 512x512.
     * Applies mild contrast-preserving unsharp masking when digitalZoomFactor >= 4.0x.
     */
    fun cropCenteredSquareRoi512(source: Bitmap, digitalZoomFactor: Float): Bitmap {
        val minDim = min(source.width, source.height)
        val safeZoom = digitalZoomFactor.coerceIn(1.0f, 10.0f)
        val cropDim = (minDim / safeZoom).roundToInt().coerceIn(48, minDim)
        val left = ((source.width - cropDim) / 2).coerceAtLeast(0)
        val top = ((source.height - cropDim) / 2).coerceAtLeast(0)

        val cropped = Bitmap.createBitmap(source, left, top, cropDim, cropDim)
        val scaled = if (cropped.width == ROI_SIZE && cropped.height == ROI_SIZE) {
            cropped
        } else {
            val s = Bitmap.createScaledBitmap(cropped, ROI_SIZE, ROI_SIZE, true)
            if (s != cropped) cropped.recycle()
            s
        }

        return if (safeZoom >= 4.0f) {
            val sharpened = applyMildUnsharpMask(scaled)
            if (sharpened != scaled) scaled.recycle()
            sharpened
        } else {
            scaled
        }
    }

    private fun applyMildUnsharpMask(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        val out = pixels.clone()
        val amount = 0.35f

        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val idx = row + x
                val c = pixels[idx]
                val l = pixels[idx - 1]
                val r = pixels[idx + 1]
                val t = pixels[idx - w]
                val b = pixels[idx + w]

                val cr = (c shr 16) and 0xFF
                val cg = (c shr 8) and 0xFF
                val cb = c and 0xFF

                val avgR = (((l shr 16) and 0xFF) + ((r shr 16) and 0xFF) +
                    ((t shr 16) and 0xFF) + ((b shr 16) and 0xFF)) * 0.25f
                val avgG = (((l shr 8) and 0xFF) + ((r shr 8) and 0xFF) +
                    ((t shr 8) and 0xFF) + ((b shr 8) and 0xFF)) * 0.25f
                val avgB = ((l and 0xFF) + (r and 0xFF) + (t and 0xFF) + (b and 0xFF)) * 0.25f

                val nr = (cr + amount * (cr - avgR)).roundToInt().coerceIn(0, 255)
                val ng = (cg + amount * (cg - avgG)).roundToInt().coerceIn(0, 255)
                val nb = (cb + amount * (cb - avgB)).roundToInt().coerceIn(0, 255)
                out[idx] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
            }
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(out, 0, w, 0, 0, w, h)
        }
    }

    /**
     * Draws a crisp 50 µm (or 20 µm at high 6x-10x zoom) scale bar badge in the bottom-right corner.
     */
    fun overlayScaleBar(
        specimen512: Bitmap,
        micronsPerPixel: Double
    ): Pair<Bitmap, Float> {
        val mutable = specimen512.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(mutable)

        val targetMicrons = if (micronsPerPixel < 0.45) 20.0 else 50.0
        val labelText = if (targetMicrons == 20.0) "20 µm" else "50 µm"
        val rawBarPx = (targetMicrons / micronsPerPixel.coerceAtLeast(0.05)).toFloat()
        val barWidthPx = rawBarPx.coerceIn(32f, 180f)

        val margin = 18f
        val padH = 12f
        val padV = 10f
        val boxWidth = barWidthPx + padH * 2
        val boxHeight = 44f
        val boxLeft = (mutable.width - margin - boxWidth).coerceAtLeast(margin)
        val boxTop = mutable.height - margin - boxHeight

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(195, 11, 18, 26)
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(140, 74, 222, 128)
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }
        val rect = RectF(boxLeft, boxTop, boxLeft + boxWidth, boxTop + boxHeight)
        canvas.drawRoundRect(rect, 10f, 10f, bgPaint)
        canvas.drawRoundRect(rect, 10f, 10f, borderPaint)

        val lineY = boxTop + boxHeight - padV
        val lineStart = boxLeft + padH
        val lineEnd = lineStart + barWidthPx

        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(74, 222, 128)
            strokeWidth = 3.5f
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(lineStart, lineY, lineEnd, lineY, barPaint)
        canvas.drawLine(lineStart, lineY - 5f, lineStart, lineY + 3f, barPaint)
        canvas.drawLine(lineEnd, lineY - 5f, lineEnd, lineY + 3f, barPaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(241, 245, 249)
            textSize = 15f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(labelText, (lineStart + lineEnd) / 2f, lineY - 9f, textPaint)

        return mutable to barWidthPx
    }
}
