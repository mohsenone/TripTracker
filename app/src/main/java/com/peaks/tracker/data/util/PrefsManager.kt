package com.peaks.tracker.data.util

import android.content.Context
import android.content.SharedPreferences
import com.peaks.tracker.ui.theme.ThemeMode
import org.json.JSONArray

/**
 * Lightweight preferences for theme, SOS contacts, search history, and trip checklist.
 * SharedPreferences file is excluded from cloud backup (see backup_rules.xml).
 */
class PrefsManager(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var themeMode: ThemeMode
        get() = ThemeMode.fromKey(prefs.getString(KEY_THEME, ThemeMode.SYSTEM.key) ?: ThemeMode.SYSTEM.key)
        set(value) = prefs.edit().putString(KEY_THEME, value.key).apply()

    var emergencyPhone: String
        get() = prefs.getString(KEY_SOS_PHONE, "") ?: ""
        set(value) = prefs.edit().putString(KEY_SOS_PHONE, value.trim()).apply()

    var emergencyMessage: String
        get() = prefs.getString(KEY_SOS_MSG, DEFAULT_SOS_MSG) ?: DEFAULT_SOS_MSG
        set(value) = prefs.edit().putString(KEY_SOS_MSG, value).apply()

    var walkingSpeedKmh: Float
        get() = prefs.getFloat(KEY_WALK_SPEED, 4.0f)
        set(value) = prefs.edit().putFloat(KEY_WALK_SPEED, value.coerceIn(1f, 12f)).apply()

    /** Two-finger map rotation (osmdroid 3D terrain mode). */
    var terrain3dEnabled: Boolean
        get() = prefs.getBoolean(KEY_TERRAIN_3D, false)
        set(value) = prefs.edit().putBoolean(KEY_TERRAIN_3D, value).apply()

    /** Prefer installed MBTiles over online tile sources when available. */
    var preferOfflineMbtiles: Boolean
        get() = prefs.getBoolean(KEY_PREFER_MBTILES, true)
        set(value) = prefs.edit().putBoolean(KEY_PREFER_MBTILES, value).apply()

    fun getSearchHistory(): List<String> {
        val raw = prefs.getString(KEY_SEARCH_HISTORY, "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.split(SEP).filter { it.isNotBlank() }
    }

    fun addSearchHistory(query: String) {
        val q = query.trim()
        if (q.isBlank()) return
        val current = getSearchHistory().toMutableList()
        current.removeAll { it.equals(q, ignoreCase = true) }
        current.add(0, q)
        val trimmed = current.take(MAX_HISTORY)
        prefs.edit().putString(KEY_SEARCH_HISTORY, trimmed.joinToString(SEP)).apply()
    }

    fun clearSearchHistory() {
        prefs.edit().remove(KEY_SEARCH_HISTORY).apply()
    }

    /** Trip checklist: map of item id -> checked */
    fun getChecklist(): Map<String, Boolean> {
        val raw = prefs.getString(KEY_CHECKLIST, null) ?: return defaultChecklist()
        return try {
            val arr = JSONArray(raw)
            val map = linkedMapOf<String, Boolean>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                map[obj.getString("id")] = obj.getBoolean("checked")
            }
            // Merge any new default items
            val defaults = defaultChecklist()
            defaults.forEach { (id, checked) ->
                if (!map.containsKey(id)) map[id] = checked
            }
            map
        } catch (_: Exception) {
            defaultChecklist()
        }
    }

    fun setChecklistItem(id: String, checked: Boolean) {
        val map = getChecklist().toMutableMap()
        map[id] = checked
        saveChecklist(map)
    }

    fun resetChecklist() {
        saveChecklist(defaultChecklist())
    }

    private fun saveChecklist(map: Map<String, Boolean>) {
        val arr = JSONArray()
        map.forEach { (id, checked) ->
            arr.put(org.json.JSONObject().apply {
                put("id", id)
                put("checked", checked)
            })
        }
        prefs.edit().putString(KEY_CHECKLIST, arr.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "peaks_prefs"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_SOS_PHONE = "sos_phone"
        private const val KEY_SOS_MSG = "sos_msg"
        private const val KEY_WALK_SPEED = "walk_speed"
        private const val KEY_TERRAIN_3D = "terrain_3d"
        private const val KEY_PREFER_MBTILES = "prefer_offline_mbtiles"
        private const val KEY_SEARCH_HISTORY = "search_history"
        private const val KEY_CHECKLIST = "trip_checklist"
        private const val SEP = "|||"
        private const val MAX_HISTORY = 12
        private const val DEFAULT_SOS_MSG =
            "اورژانس! من در کوهستان به کمک نیاز دارم. موقعیت من:"

        /** Default outdoor trip checklist items (id -> label key). */
        fun defaultChecklist(): Map<String, Boolean> = linkedMapOf(
            "water" to false,
            "food" to false,
            "first_aid" to false,
            "map" to false,
            "headlamp" to false,
            "layers" to false,
            "rain_shell" to false,
            "power_bank" to false,
            "whistle" to false,
            "sun_protection" to false,
            "tell_someone" to false,
            "check_weather" to false
        )

        fun checklistLabelFa(id: String): String = when (id) {
            "water" -> "آب کافی"
            "food" -> "خوراک / تنقلات"
            "first_aid" -> "جعبه کمک‌های اولیه"
            "map" -> "نقشه / آفلاین"
            "headlamp" -> "چراغ پیشانی + باتری"
            "layers" -> "لایه‌های لباس"
            "rain_shell" -> "بارانی / بادگیر"
            "power_bank" -> "پاوربانک"
            "whistle" -> "سوت اضطراری"
            "sun_protection" -> "کرم ضدآفتاب / کلاه"
            "tell_someone" -> "اطلاع به همراه / خانواده"
            "check_weather" -> "بررسی آب‌وهوا"
            else -> id
        }
    }
}
