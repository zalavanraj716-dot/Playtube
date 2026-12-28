package com.example.playtube

import android.content.Context
import android.content.res.Configuration

object AppPrefs {
    private const val PREF = "playtube_native_prefs"
    private const val KEY_QUALITY = "default_quality"
    private const val KEY_SLEEP_MIN = "sleep_timer_min"
    private const val KEY_THEME_MODE = "theme_mode_v2"

    fun getThemeMode(ctx: Context): String =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_THEME_MODE, "system") ?: "system"

    fun setThemeMode(ctx: Context, mode: String) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY_THEME_MODE, mode).apply()
    }

    fun isDarkMode(ctx: Context): Boolean = when (getThemeMode(ctx)) {
        "dark" -> true
        "light" -> false
        else -> (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    fun getQuality(ctx: Context): String =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_QUALITY, "tiny") ?: "tiny"

    fun setQuality(ctx: Context, q: String) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY_QUALITY, q).apply()
    }

    fun getSleepMinutes(ctx: Context): Int =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getInt(KEY_SLEEP_MIN, 300)

    fun setSleepMinutes(ctx: Context, mins: Int) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putInt(KEY_SLEEP_MIN, mins).apply()
    }

    private const val KEY_SAVE_SEARCH_HISTORY = "save_search_history_v1"

    fun isSaveSearchHistoryEnabled(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean(KEY_SAVE_SEARCH_HISTORY, true)

    fun setSaveSearchHistoryEnabled(ctx: Context, enabled: Boolean) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_SAVE_SEARCH_HISTORY, enabled)
            .apply()
    }

    fun purgeAllHistory(ctx: Context) {
        val ed = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .remove("watch_history_v1")
        if (!isSaveSearchHistoryEnabled(ctx)) {
            ed.remove("search_history_v1")
        }
        ed.apply()
    }

    private const val KEY_POPUP_X = "popup_pos_x"
    private const val KEY_POPUP_Y = "popup_pos_y"

    fun savePopupPos(ctx: Context, x: Float, y: Float) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putFloat(KEY_POPUP_X, x)
            .putFloat(KEY_POPUP_Y, y)
            .apply()
    }

    fun getPopupX(ctx: Context): Float =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getFloat(KEY_POPUP_X, -1f)

    fun getPopupY(ctx: Context): Float =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getFloat(KEY_POPUP_Y, -1f)

    private const val KEY_TOUCH_SOUND = "touch_sound_enabled"

    fun isTouchSoundEnabled(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean(KEY_TOUCH_SOUND, true)

    fun setTouchSoundEnabled(ctx: Context, enabled: Boolean) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean(KEY_TOUCH_SOUND, enabled).apply()
    }
}
