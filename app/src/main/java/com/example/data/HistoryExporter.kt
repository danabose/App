package com.example.data

import com.example.localization.AppLanguage
import com.example.localization.LocalizationProvider
import com.example.model.SavedScanRecord
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object HistoryExporter {

    fun toJsonString(scans: List<SavedScanRecord>, language: AppLanguage): String {
        val isoFormatter = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        val root = JSONObject()
        root.put("app", "Eytatye - Hakim AI")
        root.put("exportedAt", isoFormatter.format(Date()))
        root.put("language", language.code)
        root.put("totalScans", scans.size)

        val array = JSONArray()
        for (scan in scans) {
            val item = JSONObject()
            item.put("id", scan.id)
            item.put("timestampMillis", scan.timestampMillis)
            item.put("timestampIso", isoFormatter.format(Date(scan.timestampMillis)))
            item.put("specimenTag", scan.specimenTag)
            item.put("diagnosticFocus", scan.focus.name)
            item.put("aiMode", scan.aiModeUsed.name)
            item.put("zoomFactor", String.format(Locale.US, "%.1fx", scan.zoomFactor))
            item.put("effectiveMagnification", "~${scan.effectiveMagnification}x")
            item.put("sharpnessPercent", scan.sharpnessPercent)
            item.put("micronsPerPixel", scan.micronsPerPixel)
            item.put("flatFieldApplied", scan.flatFieldApplied)
            item.put(
                "subject",
                scan.customSubjectText ?: LocalizationProvider.resolveFinding(scan.subjectKey, language)
            )
            item.put("confidence", scan.confidence.name)
            item.put(
                "nextAction",
                scan.customNextActionText ?: LocalizationProvider.resolveFinding(scan.nextActionKey, language)
            )

            val obsArr = JSONArray()
            if (scan.customObservations.isNotEmpty()) {
                scan.customObservations.forEach { obsArr.put(it) }
            } else {
                for (obsKey in scan.observationKeys) {
                    obsArr.put(LocalizationProvider.resolveFinding(obsKey, language))
                }
            }
            item.put("observations", obsArr)
            array.put(item)
        }
        root.put("scans", array)
        return root.toString(2)
    }
}
