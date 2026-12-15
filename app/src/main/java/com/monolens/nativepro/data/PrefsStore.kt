package com.monolens.nativepro.data

import android.content.Context
import com.monolens.nativepro.i18n.AppLang
import com.monolens.nativepro.model.AspectRatioMode
import com.monolens.nativepro.model.BwColorFilterId
import com.monolens.nativepro.model.CaptureMode
import com.monolens.nativepro.model.CurvePoint
import com.monolens.nativepro.model.ExposureMode
import com.monolens.nativepro.model.FilmRecipe
import com.monolens.nativepro.model.FilterSettings
import com.monolens.nativepro.model.FocusMode
import com.monolens.nativepro.model.GridMode
import com.monolens.nativepro.model.LevelMode
import com.monolens.nativepro.model.LevelThickness
import com.monolens.nativepro.model.MfsrScale
import com.monolens.nativepro.model.PeakingColorId
import com.monolens.nativepro.model.ScopeMode
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

class PrefsStore(context: Context) {

    private val prefs = context.getSharedPreferences("monolens_native_prefs_v1", Context.MODE_PRIVATE)

    fun loadLang(): AppLang {
        val saved = prefs.getString("lang", null)
        if (saved != null) return AppLang.fromCode(saved)
        return if (Locale.getDefault().language.lowercase().startsWith("pt")) AppLang.PT else AppLang.EN
    }

    fun saveLang(lang: AppLang) {
        prefs.edit().putString("lang", lang.code).apply()
    }

    fun loadCaptureMode(): CaptureMode =
        CaptureMode.fromId(prefs.getString("capture_mode", CaptureMode.SENSOR_MAX.id))

    fun saveCaptureMode(mode: CaptureMode) {
        prefs.edit().putString("capture_mode", mode.id).apply()
    }

    fun loadCaptureDng(): Boolean = prefs.getBoolean("capture_dng", false)
    fun saveCaptureDng(enabled: Boolean) {
        prefs.edit().putBoolean("capture_dng", enabled).apply()
    }

    fun loadFocusMode(): FocusMode =
        FocusMode.fromId(prefs.getString("focus_mode", FocusMode.CONTINUOUS.id))

    fun saveFocusMode(mode: FocusMode) {
        prefs.edit().putString("focus_mode", mode.id).apply()
    }

    fun loadExposureMode(): ExposureMode =
        ExposureMode.fromId(prefs.getString("exp_mode", ExposureMode.AUTO.id))

    fun loadManualExposureTimeNs(): Long =
        prefs.getLong("exp_time_ns", 12_500_000L) // 1/80s

    fun loadManualIso(): Int =
        prefs.getInt("exp_iso", 200)

    fun loadEv(): Float =
        prefs.getFloat("exp_ev", 0f)

    fun saveExposure(mode: ExposureMode, exposureTimeNs: Long, iso: Int, ev: Float) {
        prefs.edit()
            .putString("exp_mode", mode.id)
            .putLong("exp_time_ns", exposureTimeNs)
            .putInt("exp_iso", iso)
            .putFloat("exp_ev", ev)
            .apply()
    }

    fun loadLevelMode(): LevelMode {
        val saved = prefs.getString("level_mode", null)
        if (saved != null) return LevelMode.fromId(saved)
        return if (prefs.getBoolean("level_enabled", true)) LevelMode.CLASSIC else LevelMode.OFF
    }

    fun saveLevelMode(mode: LevelMode) {
        prefs.edit()
            .putString("level_mode", mode.id)
            .putBoolean("level_enabled", mode != LevelMode.OFF)
            .apply()
    }

    fun loadLevelThickness(): LevelThickness =
        LevelThickness.fromId(prefs.getString("level_thickness", LevelThickness.MEDIUM.id))

    fun saveLevelThickness(thickness: LevelThickness) {
        prefs.edit().putString("level_thickness", thickness.id).apply()
    }

    fun loadHistogramEnabled(): Boolean = loadScopeMode() != ScopeMode.OFF
    fun saveHistogramEnabled(v: Boolean) {
        saveScopeMode(if (v) ScopeMode.HISTOGRAM else ScopeMode.OFF)
    }

    fun loadScopeMode(): ScopeMode {
        val saved = prefs.getString("scope_mode", null)
        if (saved != null) return ScopeMode.fromId(saved)
        return if (prefs.getBoolean("histogram_enabled", true)) ScopeMode.HISTOGRAM else ScopeMode.OFF
    }

    fun saveScopeMode(mode: ScopeMode) {
        prefs.edit()
            .putString("scope_mode", mode.id)
            .putBoolean("histogram_enabled", mode != ScopeMode.OFF)
            .apply()
    }

    fun loadEttrEnabled(): Boolean = prefs.getBoolean("ettr_enabled", false)
    fun saveEttrEnabled(enabled: Boolean) = prefs.edit().putBoolean("ettr_enabled", enabled).apply()

    fun loadMfsrScale(): MfsrScale =
        MfsrScale.fromId(prefs.getString("mfsr_scale", MfsrScale.SCALE_1X.id))

    fun saveMfsrScale(scale: MfsrScale) =
        prefs.edit().putString("mfsr_scale", scale.id).apply()

    fun loadZslAutoProcess(): Boolean = prefs.getBoolean("zsl_auto_process", false)
    fun saveZslAutoProcess(enabled: Boolean) =
        prefs.edit().putBoolean("zsl_auto_process", enabled).apply()

    fun loadGpsEnabled(): Boolean = prefs.getBoolean("gps_enabled", true)
    fun saveGpsEnabled(v: Boolean) = prefs.edit().putBoolean("gps_enabled", v).apply()

    fun loadAspectRatio(): AspectRatioMode =
        AspectRatioMode.fromId(prefs.getString("aspect_ratio", AspectRatioMode.RATIO_4_3.id))

    fun saveAspectRatio(mode: AspectRatioMode) {
        prefs.edit().putString("aspect_ratio", mode.id).apply()
    }

    fun loadAutoExport(): Boolean = prefs.getBoolean("auto_export", false)
    fun saveAutoExport(enabled: Boolean) = prefs.edit().putBoolean("auto_export", enabled).apply()

    fun loadGridMode(): GridMode =
        GridMode.fromId(prefs.getString("grid_mode", GridMode.GRID_3X3.id))

    fun saveGridMode(mode: GridMode) = prefs.edit().putString("grid_mode", mode.id).apply()

    fun loadPeakingEnabled(): Boolean = prefs.getBoolean("peaking", true)
    fun savePeakingEnabled(v: Boolean) = prefs.edit().putBoolean("peaking", v).apply()

    fun loadEnhancedJpeg(): Boolean = prefs.getBoolean("enhanced_jpeg", true)
    fun saveEnhancedJpeg(enabled: Boolean) = prefs.edit().putBoolean("enhanced_jpeg", enabled).apply()

    fun loadPeakingColor(): PeakingColorId =
        PeakingColorId.fromId(prefs.getString("peaking_color", PeakingColorId.YELLOW.id))

    fun savePeakingColor(c: PeakingColorId) = prefs.edit().putString("peaking_color", c.id).apply()

    fun loadPeakingIntensity(): Float = prefs.getFloat("peaking_intensity", 55f).coerceIn(10f, 100f)
    fun savePeakingIntensity(v: Float) = prefs.edit().putFloat("peaking_intensity", v).apply()

    fun loadPeakingSensitivity(): Float {
        val fallback = if (prefs.contains("peaking_intensity")) loadPeakingIntensity() else 55f
        return prefs.getFloat("peaking_sensitivity", fallback).coerceIn(10f, 100f)
    }

    fun savePeakingSensitivity(v: Float) = prefs.edit().putFloat("peaking_sensitivity", v).apply()

    fun loadZebrasEnabled(): Boolean = prefs.getBoolean("zebras", false)
    fun saveZebrasEnabled(v: Boolean) = prefs.edit().putBoolean("zebras", v).apply()

    fun loadTimerSeconds(): Int = prefs.getInt("timer_sec", 0).let {
        if (it == 3 || it == 10) it else 0
    }

    fun saveTimerSeconds(sec: Int) = prefs.edit().putInt("timer_sec", sec).apply()

    fun loadFilterSettings(): FilterSettings {
        val raw = prefs.getString("filter_settings", null) ?: return FilterSettings()
        return runCatching { filterSettingsFromJson(JSONObject(raw)) }
            .getOrDefault(FilterSettings())
    }

    fun saveFilterSettings(settings: FilterSettings) {
        prefs.edit().putString("filter_settings", filterSettingsToJson(settings).toString()).apply()
    }

    fun loadCustomRecipes(): List<FilmRecipe> {
        val raw = prefs.getString("custom_recipes", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id")
                    val name = obj.optString("name")
                    val sObj = obj.optJSONObject("settings") ?: continue
                    if (id.isNotBlank() && name.isNotBlank()) {
                        add(FilmRecipe(id = id, name = name, isBuiltIn = false, settings = filterSettingsFromJson(sObj)))
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveCustomRecipes(recipes: List<FilmRecipe>) {
        val arr = JSONArray()
        for (r in recipes) {
            arr.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("name", r.name)
                    put("settings", filterSettingsToJson(r.settings))
                }
            )
        }
        prefs.edit().putString("custom_recipes", arr.toString()).apply()
    }

    companion object {
        fun filterSettingsToJson(s: FilterSettings): JSONObject = JSONObject().apply {
            put("blackPoint", s.blackPoint.toDouble())
            put("whitePoint", s.whitePoint.toDouble())
            put("midTone", s.midTone.toDouble())
            put("contrast", s.contrast.toDouble())
            put("outputBlack", s.outputBlack.toDouble())
            put("outputWhite", s.outputWhite.toDouble())
            put("exposureGain", s.exposureGain.toDouble())
            put("colorFilter", s.colorFilter.id)
            put("grain", s.grain.toDouble())
            put("vignette", s.vignette.toDouble())
            put("irWoodBoost", s.irWoodBoost.toDouble())
            val pts = JSONArray()
            for (p in s.curvePoints) {
                pts.put(JSONObject().apply {
                    put("x", p.x.toDouble())
                    put("y", p.y.toDouble())
                })
            }
            put("curvePoints", pts)
        }

        fun filterSettingsFromJson(obj: JSONObject): FilterSettings {
            val ptsArr = obj.optJSONArray("curvePoints")
            val pts = if (ptsArr != null && ptsArr.length() >= 2) {
                buildList {
                    for (i in 0 until ptsArr.length()) {
                        val p = ptsArr.optJSONObject(i) ?: continue
                        add(
                            CurvePoint(
                                p.optDouble("x", 0.0).toFloat().coerceIn(0f, 1f),
                                p.optDouble("y", 0.0).toFloat().coerceIn(0f, 1f)
                            )
                        )
                    }
                }
            } else {
                listOf(CurvePoint(0f, 0f), CurvePoint(1f, 1f))
            }

            return FilterSettings(
                blackPoint = obj.optDouble("blackPoint", 0.0).toFloat().coerceIn(0f, 255f),
                whitePoint = obj.optDouble("whitePoint", 255.0).toFloat().coerceIn(1f, 255f),
                midTone = obj.optDouble("midTone", 1.0).toFloat().coerceIn(0.1f, 3.0f),
                contrast = obj.optDouble("contrast", 1.0).toFloat().coerceIn(0.5f, 2.0f),
                outputBlack = obj.optDouble("outputBlack", 0.0).toFloat().coerceIn(0f, 255f),
                outputWhite = obj.optDouble("outputWhite", 255.0).toFloat().coerceIn(0f, 255f),
                exposureGain = obj.optDouble("exposureGain", 1.0).toFloat().coerceIn(0.25f, 4.0f),
                curvePoints = pts,
                colorFilter = BwColorFilterId.fromId(obj.optString("colorFilter", "neutral")),
                grain = obj.optDouble("grain", 0.0).toFloat().coerceIn(0f, 1f),
                vignette = obj.optDouble("vignette", 0.0).toFloat().coerceIn(0f, 1f),
                irWoodBoost = obj.optDouble("irWoodBoost", 0.5).toFloat().coerceIn(0f, 1f)
            )
        }
    }
}
