package com.example.data

import com.example.model.AiEngineMode
import com.example.model.AnalysisResult
import com.example.model.ConfidenceLevel
import com.example.model.DiagnosticFocus
import com.example.model.SavedScanRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File

class ScanRepository(private val scanDao: ScanDao) {

    val allScans: Flow<List<SavedScanRecord>> = scanDao.observeAllScans().map { entities ->
        entities.map { entity ->
            SavedScanRecord(
                id = entity.id,
                timestampMillis = entity.timestampMillis,
                specimenTag = entity.specimenTag,
                focus = DiagnosticFocus.entries.firstOrNull { it.name == entity.focusMode }
                    ?: DiagnosticFocus.SCHOOL_BIOLOGY,
                aiModeUsed = AiEngineMode.entries.firstOrNull { it.name == entity.aiMode }
                    ?: AiEngineMode.FAST_CV,
                zoomFactor = entity.zoomFactor,
                effectiveMagnification = entity.effectiveMagnification,
                sharpnessPercent = entity.sharpnessPercent,
                subjectKey = entity.subjectKey,
                observationKeys = entity.observationsDelimited
                    .split("|")
                    .filter { it.isNotBlank() },
                customSubjectText = entity.customSubjectText,
                customObservations = entity.customObservationsDelimited
                    .split("||")
                    .filter { it.isNotBlank() },
                customNextActionText = entity.customNextActionText,
                confidence = ConfidenceLevel.entries.firstOrNull { it.name == entity.confidence }
                    ?: ConfidenceLevel.MODERATE,
                nextActionKey = entity.nextActionKey,
                micronsPerPixel = entity.micronsPerPixel,
                imagePath = entity.imageFilePath,
                flatFieldApplied = entity.flatFieldApplied
            )
        }
    }

    suspend fun saveAnalysis(result: AnalysisResult, customTag: String) {
        val entity = ScanEntity(
            id = result.id,
            timestampMillis = result.timestampMillis,
            specimenTag = customTag.trim().ifBlank { result.specimenTag },
            focusMode = result.focus.name,
            aiMode = result.aiModeUsed.name,
            zoomFactor = result.zoomFactor,
            effectiveMagnification = result.effectiveMagnification,
            sharpnessPercent = result.sharpnessPercent,
            subjectKey = result.subjectKey,
            observationsDelimited = result.observationKeys.joinToString("|"),
            customSubjectText = result.customSubjectText,
            customObservationsDelimited = result.customObservations.joinToString("||"),
            customNextActionText = result.customNextActionText,
            confidence = result.confidence.name,
            nextActionKey = result.nextActionKey,
            micronsPerPixel = result.micronsPerPixel,
            imageFilePath = result.imagePath,
            flatFieldApplied = result.flatFieldApplied
        )
        scanDao.insertScan(entity)
    }

    suspend fun deleteScan(record: SavedScanRecord) {
        scanDao.deleteScanById(record.id)
        try {
            val file = File(record.imagePath)
            if (file.exists()) file.delete()
        } catch (_: Exception) {
        }
    }
}
