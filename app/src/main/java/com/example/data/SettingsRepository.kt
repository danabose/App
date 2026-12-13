package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.localization.AppLanguage
import com.example.model.AiEngineMode
import com.example.model.DiagnosticFocus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "eytatye_settings"
)

data class AppSettings(
    val language: AppLanguage = AppLanguage.ENGLISH,
    val selectedLensId: String? = null,
    val exposureComp: Int = 0,
    val zoomFactor: Float = 2.5f,
    val diagnosticFocus: DiagnosticFocus = DiagnosticFocus.SCHOOL_BIOLOGY,
    val aiEngineMode: AiEngineMode = AiEngineMode.FAST_CV,
    val smolVlmCached: Boolean = false,
    val rulerCalibrationMm: Float = 48.0f,
    val safetyBannerDismissed: Boolean = false,
    val customPromptModeA: String = "",
    val customPromptModeB: String = "",
    val customPromptModeC: String = ""
) {
    fun customPromptFor(focus: DiagnosticFocus): String = when (focus) {
        DiagnosticFocus.SCHOOL_BIOLOGY -> customPromptModeA
        DiagnosticFocus.CROP_LEAF_HEALTH -> customPromptModeB
        DiagnosticFocus.BASIC_SCREENING -> customPromptModeC
    }
}

class SettingsRepository(private val context: Context) {

    private object Keys {
        val LANGUAGE = stringPreferencesKey("language")
        val SELECTED_LENS_ID = stringPreferencesKey("selected_lens_id")
        val EXPOSURE_COMP = intPreferencesKey("exposure_comp")
        val ZOOM_FACTOR = floatPreferencesKey("zoom_factor")
        val DIAGNOSTIC_FOCUS = stringPreferencesKey("diagnostic_focus")
        val AI_ENGINE_MODE = stringPreferencesKey("ai_engine_mode")
        val SMOLVLM_CACHED = booleanPreferencesKey("smolvlm_cached")
        val RULER_CALIBRATION_MM = floatPreferencesKey("ruler_calibration_mm")
        val SAFETY_BANNER_DISMISSED = booleanPreferencesKey("safety_banner_dismissed")
        val PROMPT_MODE_A = stringPreferencesKey("prompt_mode_a")
        val PROMPT_MODE_B = stringPreferencesKey("prompt_mode_b")
        val PROMPT_MODE_C = stringPreferencesKey("prompt_mode_c")
    }

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        AppSettings(
            language = AppLanguage.fromCode(prefs[Keys.LANGUAGE]),
            selectedLensId = prefs[Keys.SELECTED_LENS_ID],
            exposureComp = prefs[Keys.EXPOSURE_COMP] ?: 0,
            zoomFactor = (prefs[Keys.ZOOM_FACTOR] ?: 2.5f).coerceIn(1.0f, 10.0f),
            diagnosticFocus = prefs[Keys.DIAGNOSTIC_FOCUS]?.let { name ->
                DiagnosticFocus.entries.firstOrNull { it.name == name }
            } ?: DiagnosticFocus.SCHOOL_BIOLOGY,
            aiEngineMode = prefs[Keys.AI_ENGINE_MODE]?.let { name ->
                AiEngineMode.entries.firstOrNull { it.name == name }
            } ?: AiEngineMode.FAST_CV,
            smolVlmCached = prefs[Keys.SMOLVLM_CACHED] ?: false,
            rulerCalibrationMm = prefs[Keys.RULER_CALIBRATION_MM] ?: 48.0f,
            safetyBannerDismissed = prefs[Keys.SAFETY_BANNER_DISMISSED] ?: false,
            customPromptModeA = prefs[Keys.PROMPT_MODE_A] ?: "",
            customPromptModeB = prefs[Keys.PROMPT_MODE_B] ?: "",
            customPromptModeC = prefs[Keys.PROMPT_MODE_C] ?: ""
        )
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.settingsDataStore.edit { it[Keys.LANGUAGE] = language.code }
    }

    suspend fun setSelectedLensId(lensId: String) {
        context.settingsDataStore.edit { it[Keys.SELECTED_LENS_ID] = lensId }
    }

    suspend fun setExposureComp(ev: Int) {
        context.settingsDataStore.edit { it[Keys.EXPOSURE_COMP] = ev }
    }

    suspend fun setZoomFactor(factor: Float) {
        context.settingsDataStore.edit {
            it[Keys.ZOOM_FACTOR] = factor.coerceIn(1.0f, 10.0f)
        }
    }

    suspend fun setDiagnosticFocus(focus: DiagnosticFocus) {
        context.settingsDataStore.edit { it[Keys.DIAGNOSTIC_FOCUS] = focus.name }
    }

    suspend fun setAiEngineMode(mode: AiEngineMode) {
        context.settingsDataStore.edit { it[Keys.AI_ENGINE_MODE] = mode.name }
    }

    suspend fun setSmolVlmCached(cached: Boolean) {
        context.settingsDataStore.edit { it[Keys.SMOLVLM_CACHED] = cached }
    }

    suspend fun setRulerCalibrationMm(mm: Float) {
        context.settingsDataStore.edit {
            it[Keys.RULER_CALIBRATION_MM] = mm.coerceIn(5.0f, 300.0f)
        }
    }

    suspend fun setSafetyBannerDismissed(dismissed: Boolean) {
        context.settingsDataStore.edit { it[Keys.SAFETY_BANNER_DISMISSED] = dismissed }
    }

    suspend fun setCustomPrompt(focus: DiagnosticFocus, prompt: String) {
        val key = when (focus) {
            DiagnosticFocus.SCHOOL_BIOLOGY -> Keys.PROMPT_MODE_A
            DiagnosticFocus.CROP_LEAF_HEALTH -> Keys.PROMPT_MODE_B
            DiagnosticFocus.BASIC_SCREENING -> Keys.PROMPT_MODE_C
        }
        context.settingsDataStore.edit { it[key] = prompt }
    }
}
