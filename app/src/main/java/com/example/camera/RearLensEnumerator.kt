package com.example.camera

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import com.example.model.CameraLensInfo
import kotlin.math.abs

object RearLensEnumerator {

    /**
     * Enumerates rear-facing camera lenses and identifies the primary 1x sensor
     * (standard ~24-28mm full-frame equivalent focal length) so multi-camera phones
     * never silently switch to ultrawide or telephoto lenses.
     */
    fun enumerateRearLenses(context: Context): List<CameraLensInfo> {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return emptyList()

        val result = mutableListOf<CameraLensInfo>()
        val seenIds = mutableSetOf<String>()

        try {
            for (cameraId in manager.cameraIdList) {
                val chars = manager.getCameraCharacteristics(cameraId)
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                if (facing != CameraCharacteristics.LENS_FACING_BACK) continue

                addLensFromCharacteristics(cameraId, chars, result, seenIds)

                // On Android 9+, inspect physical rear sensors behind logical multi-cameras if exposed
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val physicalIds = chars.physicalCameraIds
                    for (physId in physicalIds) {
                        if (seenIds.contains(physId)) continue
                        try {
                            val physChars = manager.getCameraCharacteristics(physId)
                            if (physChars.get(CameraCharacteristics.LENS_FACING) ==
                                CameraCharacteristics.LENS_FACING_BACK
                            ) {
                                addLensFromCharacteristics(physId, physChars, result, seenIds)
                            }
                        } catch (_: Exception) {
                            // Some OEMs hide direct physical camera open access; ignore safely
                        }
                    }
                }
            }
        } catch (_: Exception) {
            // Ignore hardware enumeration issues on restricted devices
        }

        if (result.isEmpty()) return emptyList()

        // Mark primary 1x lens: typically ID "0" or closest to 26mm equivalent (~4.2-6.0mm focal length)
        val primaryIndex = result.indices.minByOrNull { idx ->
            val lens = result[idx]
            val equiv = if (lens.sensorWidthMm > 0.5f) {
                lens.focalLengthMm * (36.0f / lens.sensorWidthMm)
            } else {
                lens.focalLengthMm * 5.8f
            }
            val idPenalty = if (lens.id == "0") 0f else 2f
            abs(equiv - 26.0f) + idPenalty
        } ?: 0

        return result.mapIndexed { idx, lens ->
            lens.copy(isPrimary1x = idx == primaryIndex)
        }.sortedByDescending { it.isPrimary1x }
    }

    private fun addLensFromCharacteristics(
        id: String,
        chars: CameraCharacteristics,
        out: MutableList<CameraLensInfo>,
        seenIds: MutableSet<String>
    ) {
        if (!seenIds.add(id)) return

        val focalLengths = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
        val focalMm = focalLengths?.firstOrNull() ?: 4.5f
        val sensorSize = chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val sensorW = sensorSize?.width ?: 5.6f
        val aeRange = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
        val aeStep = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toFloat() ?: 0.33f
        val minFocusDist = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
        val afModes = chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: intArrayOf()
        val supportsManual = afModes.contains(CameraCharacteristics.CONTROL_AF_MODE_OFF) &&
            minFocusDist > 0f

        out.add(
            CameraLensInfo(
                id = id,
                focalLengthMm = focalMm,
                sensorWidthMm = sensorW,
                isPrimary1x = false,
                minExposureComp = aeRange?.lower ?: -6,
                maxExposureComp = aeRange?.upper ?: 6,
                exposureStep = aeStep,
                supportsManualFocus = supportsManual
            )
        )
    }
}
