package com.example.vision

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.example.localization.AppLanguage
import com.example.model.DiagnosticFocus

object SmartPromptGenerator {

    fun generatePrompt(
        focus: DiagnosticFocus,
        language: AppLanguage,
        effectiveMagnification: Int
    ): String {
        val langLabel = when (language) {
            AppLanguage.ENGLISH -> "English"
            AppLanguage.AMHARIC -> "Amharic"
            AppLanguage.AFAAN_OROMO -> "Afaan Oromo"
        }

        val focusInstruction = when (focus) {
            DiagnosticFocus.SCHOOL_BIOLOGY ->
                "Identify plant epidermal cell walls, chloroplasts, stomata, or nuclei visible under white-LED illumination. Compare feature scale against the calibrated field."
            DiagnosticFocus.CROP_LEAF_HEALTH ->
                "Assess crop leaf health: distinguish intact green chlorophyll tissue from orange-brown fungal rust pustules, chlorotic yellowing, or dark necrotic lesions."
            DiagnosticFocus.BASIC_SCREENING ->
                "Perform a non-clinical preliminary morphology check: note symmetric ovoid/spherical micro-structures versus irregular fibers or debris, and advise lab confirmation."
        }

        return "You are analyzing a ~${effectiveMagnification}x smartphone microscope specimen image. " +
            "$focusInstruction " +
            "Respond strictly as compact JSON in $langLabel (keep values brief, under 10 words each): " +
            "{\"subject\":\"...\",\"observations\":[\"...\",\"...\"],\"confidence\":\"high|moderate|low\",\"nextAction\":\"...\"}."
    }

    /**
     * Generates an in-memory 512x512 synthetic plant-cell slide bitmap for verifying
     * SmolVLM 4-bit inference directly from the Setup tab.
     */
    fun createSyntheticTestSlideBitmap(): Bitmap {
        val size = 512
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.rgb(214, 232, 218))

        val wallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(28, 94, 48)
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        val chloroplastPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(34, 150, 68)
            style = Paint.Style.FILL
        }

        val step = 64
        for (y in 0 until size step step) {
            for (x in 0 until size step step) {
                canvas.drawRect(
                    x.toFloat(),
                    y.toFloat(),
                    (x + step).toFloat(),
                    (y + step).toFloat(),
                    wallPaint
                )
                canvas.drawCircle(x + 20f, y + 24f, 7f, chloroplastPaint)
                canvas.drawCircle(x + 42f, y + 40f, 6f, chloroplastPaint)
                canvas.drawCircle(x + 44f, y + 18f, 5f, chloroplastPaint)
            }
        }
        return bmp
    }
}
