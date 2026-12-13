package com.example.vision

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

class FlatFieldCalibrator(private val context: Context) {

    private val refFile: File
        get() = File(context.filesDir, "eytatye_blank_slide_ref.png")

    fun hasCalibration(): Boolean = refFile.exists() && refFile.length() > 0L

    fun clearCalibration() {
        if (refFile.exists()) {
            refFile.delete()
        }
    }

    /**
     * Captures a 128x128 smoothed illumination reference map from a 512x512 blank slide ROI
     * so White LED vignetting is corrected without baking in tiny dust specks.
     */
    fun saveBlankSlideReference(roi512: Bitmap): Boolean {
        return try {
            val downsampled = Bitmap.createScaledBitmap(roi512, 128, 128, true)
            FileOutputStream(refFile).use { out ->
                downsampled.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            if (downsampled != roi512) {
                downsampled.recycle()
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun applyFlatFieldIfAvailable(specimen512: Bitmap): Pair<Bitmap, Boolean> {
        if (!hasCalibration()) return specimen512 to false
        val refSmall = BitmapFactory.decodeFile(refFile.absolutePath) ?: return specimen512 to false
        val refFull = Bitmap.createScaledBitmap(refSmall, specimen512.width, specimen512.height, true)
        refSmall.recycle()

        val w = specimen512.width
        val h = specimen512.height
        val srcPixels = IntArray(w * h)
        val refPixels = IntArray(w * h)
        specimen512.getPixels(srcPixels, 0, w, 0, 0, w, h)
        refFull.getPixels(refPixels, 0, w, 0, 0, w, h)
        refFull.recycle()

        var meanR = 0.0
        var meanG = 0.0
        var meanB = 0.0
        for (p in refPixels) {
            meanR += (p shr 16) and 0xFF
            meanG += (p shr 8) and 0xFF
            meanB += p and 0xFF
        }
        val count = refPixels.size.toDouble().coerceAtLeast(1.0)
        val targetR = (meanR / count).coerceIn(60.0, 225.0)
        val targetG = (meanG / count).coerceIn(60.0, 225.0)
        val targetB = (meanB / count).coerceIn(60.0, 225.0)

        val outPixels = IntArray(w * h)
        for (i in srcPixels.indices) {
            val sp = srcPixels[i]
            val rp = refPixels[i]

            val sr = (sp shr 16) and 0xFF
            val sg = (sp shr 8) and 0xFF
            val sb = sp and 0xFF

            val rr = ((rp shr 16) and 0xFF).coerceAtLeast(16)
            val rg = ((rp shr 8) and 0xFF).coerceAtLeast(16)
            val rb = (rp and 0xFF).coerceAtLeast(16)

            val nr = ((sr * targetR) / rr).roundToInt().coerceIn(0, 255)
            val ng = ((sg * targetG) / rg).roundToInt().coerceIn(0, 255)
            val nb = ((sb * targetB) / rb).roundToInt().coerceIn(0, 255)

            outPixels[i] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
        }

        val corrected = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        corrected.setPixels(outPixels, 0, w, 0, 0, w, h)
        return corrected to true
    }
}
