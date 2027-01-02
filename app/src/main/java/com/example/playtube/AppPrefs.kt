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

    private const val KEY_INNER_BLUR = "lg_inner_blur_pct_v3"
    private const val KEY_OUTER_BLUR = "lg_outer_blur_pct_v3"
    private const val KEY_GLASS_BLEND = "lg_glass_blend_pct_v3"
    private const val KEY_OUTER_BLEND = "lg_outer_blend_pct_v3"
    private const val KEY_CRYSTAL_GLASS = "lg_crystal_glass_pct_v3"
    private const val KEY_GLASS_SHINE = "lg_glass_shine_pct_v3"
    private const val KEY_AUTO_LIQUID = "lg_auto_liquid_v3"

    const val DEF_CRYSTAL_GLASS = 88
    const val DEF_GLASS_SHINE = 86
    const val DEF_INNER_BLUR = 22
    const val DEF_OUTER_BLUR = 18
    const val DEF_GLASS_BLEND = 9
    const val DEF_OUTER_BLEND = 14

    @Volatile var glassSynced: Boolean = false
    @Volatile var autoLiquidGlassLive: Boolean = true
    @Volatile var crystalGlassPctLive: Int = DEF_CRYSTAL_GLASS
    @Volatile var glassShinePctLive: Int = DEF_GLASS_SHINE
    @Volatile var innerBlurPctLive: Int = DEF_INNER_BLUR
    @Volatile var outerBlurPctLive: Int = DEF_OUTER_BLUR
    @Volatile var glassBlendPctLive: Int = DEF_GLASS_BLEND
    @Volatile var outerBlendPctLive: Int = DEF_OUTER_BLEND

    val crystalGlassFactor: Float get() = (crystalGlassPctLive.coerceIn(0, 100)) / 100f
    val glassShineFactor: Float get() = (glassShinePctLive.coerceIn(0, 100)) / 100f
    val glassBlendFactor: Float get() = (glassBlendPctLive.coerceIn(0, 100)) / 100f
    val outerBlendFactor: Float get() = (outerBlendPctLive.coerceIn(0, 100)) / 100f

    fun syncGlassCache(ctx: Context) {
        val sp = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val auto = sp.getBoolean(KEY_AUTO_LIQUID, true)
        autoLiquidGlassLive = auto
        if (auto) {
            crystalGlassPctLive = DEF_CRYSTAL_GLASS; glassShinePctLive = DEF_GLASS_SHINE
            innerBlurPctLive = DEF_INNER_BLUR; outerBlurPctLive = DEF_OUTER_BLUR
            glassBlendPctLive = DEF_GLASS_BLEND; outerBlendPctLive = DEF_OUTER_BLEND
        } else {
            crystalGlassPctLive = sp.getInt(KEY_CRYSTAL_GLASS, DEF_CRYSTAL_GLASS).coerceIn(0, 100)
            glassShinePctLive = sp.getInt(KEY_GLASS_SHINE, DEF_GLASS_SHINE).coerceIn(0, 100)
            innerBlurPctLive = sp.getInt(KEY_INNER_BLUR, DEF_INNER_BLUR).coerceIn(0, 100)
            outerBlurPctLive = sp.getInt(KEY_OUTER_BLUR, DEF_OUTER_BLUR).coerceIn(0, 100)
            glassBlendPctLive = sp.getInt(KEY_GLASS_BLEND, DEF_GLASS_BLEND).coerceIn(0, 100)
            outerBlendPctLive = sp.getInt(KEY_OUTER_BLEND, DEF_OUTER_BLEND).coerceIn(0, 100)
        }
        glassSynced = true
    }

    fun isAutoLiquidGlass(ctx: Context): Boolean { if (!glassSynced) syncGlassCache(ctx); return autoLiquidGlassLive }
    fun setAutoLiquidGlass(ctx: Context, enabled: Boolean) {
        autoLiquidGlassLive = enabled; glassSynced = true
        if (enabled) resetGlassDefaults(ctx)
        else ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean(KEY_AUTO_LIQUID, false).apply()
    }
    fun getCrystalGlassPct(ctx: Context): Int { if (!glassSynced) syncGlassCache(ctx); return crystalGlassPctLive }
    fun setCrystalGlassPct(ctx: Context, pct: Int) {
        val v = pct.coerceIn(0, 100); crystalGlassPctLive = v; autoLiquidGlassLive = false; glassSynced = true
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putInt(KEY_CRYSTAL_GLASS, v).putBoolean(KEY_AUTO_LIQUID, false).apply()
    }
    fun getGlassShinePct(ctx: Context): Int { if (!glassSynced) syncGlassCache(ctx); return glassShinePctLive }
    fun setGlassShinePct(ctx: Context, pct: Int) {
        val v = pct.coerceIn(0, 100); glassShinePctLive = v; autoLiquidGlassLive = false; glassSynced = true
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putInt(KEY_GLASS_SHINE, v).putBoolean(KEY_AUTO_LIQUID, false).apply()
    }
    fun getInnerBlurPct(ctx: Context): Int { if (!glassSynced) syncGlassCache(ctx); return innerBlurPctLive }
    fun setInnerBlurPct(ctx: Context, pct: Int) {
        val v = pct.coerceIn(0, 100); innerBlurPctLive = v; autoLiquidGlassLive = false; glassSynced = true
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putInt(KEY_INNER_BLUR, v).putBoolean(KEY_AUTO_LIQUID, false).apply()
    }
    fun getOuterBlurPct(ctx: Context): Int { if (!glassSynced) syncGlassCache(ctx); return outerBlurPctLive }
    fun setOuterBlurPct(ctx: Context, pct: Int) {
        val v = pct.coerceIn(0, 100); outerBlurPctLive = v; autoLiquidGlassLive = false; glassSynced = true
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putInt(KEY_OUTER_BLUR, v).putBoolean(KEY_AUTO_LIQUID, false).apply()
    }
    fun getGlassBlendPct(ctx: Context): Int { if (!glassSynced) syncGlassCache(ctx); return glassBlendPctLive }
    fun setGlassBlendPct(ctx: Context, pct: Int) {
        val v = pct.coerceIn(0, 100); glassBlendPctLive = v; autoLiquidGlassLive = false; glassSynced = true
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putInt(KEY_GLASS_BLEND, v).putBoolean(KEY_AUTO_LIQUID, false).apply()
    }
    fun getOuterBlendPct(ctx: Context): Int { if (!glassSynced) syncGlassCache(ctx); return outerBlendPctLive }
    fun setOuterBlendPct(ctx: Context, pct: Int) {
        val v = pct.coerceIn(0, 100); outerBlendPctLive = v; autoLiquidGlassLive = false; glassSynced = true
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putInt(KEY_OUTER_BLEND, v).putBoolean(KEY_AUTO_LIQUID, false).apply()
    }
    fun resetGlassDefaults(ctx: Context) {
        autoLiquidGlassLive = true; crystalGlassPctLive = DEF_CRYSTAL_GLASS; glassShinePctLive = DEF_GLASS_SHINE
        innerBlurPctLive = DEF_INNER_BLUR; outerBlurPctLive = DEF_OUTER_BLUR
        glassBlendPctLive = DEF_GLASS_BLEND; outerBlendPctLive = DEF_OUTER_BLEND; glassSynced = true
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_AUTO_LIQUID, true).putInt(KEY_CRYSTAL_GLASS, DEF_CRYSTAL_GLASS)
            .putInt(KEY_GLASS_SHINE, DEF_GLASS_SHINE).putInt(KEY_INNER_BLUR, DEF_INNER_BLUR)
            .putInt(KEY_OUTER_BLUR, DEF_OUTER_BLUR).putInt(KEY_GLASS_BLEND, DEF_GLASS_BLEND)
            .putInt(KEY_OUTER_BLEND, DEF_OUTER_BLEND).apply()
    }
}
