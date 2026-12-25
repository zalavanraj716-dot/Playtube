package com.example.playtube

import android.content.Context
import android.content.res.Configuration
import org.json.JSONArray
import org.json.JSONObject

object AppPrefs {
    private const val PREF = "playtube_native_prefs"
    private const val KEY_QUALITY = "default_quality"
    private const val KEY_SLEEP_MIN = "sleep_timer_min"
    private const val KEY_WATCH_HIST = "watch_history_v1"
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

    fun setDarkMode(ctx: Context, dark: Boolean) = setThemeMode(ctx, if (dark) "dark" else "light")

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

    fun clearSearchHistory(ctx: Context) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().remove("search_history_v1").apply()
    }

    fun getWatchHistory(ctx: Context): MutableList<VideoItem> {
        val raw = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_WATCH_HIST, "[]") ?: "[]"
        val out = mutableListOf<VideoItem>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id", "")
                if (id.length == 11) {
                    val ch = o.optString("ch", "YouTube")
                    out.add(VideoItem(id, o.optString("t", "Video"), ch, ch, "", "https://i.ytimg.com/vi/$id/hqdefault.jpg"))
                }
            }
        } catch (_: Exception) {}
        return out
    }

    fun addWatchHistory(ctx: Context, id: String, title: String, channel: String) {
        if (id.length != 11 || title.isBlank() || title == "PlayTube") return
        val list = getWatchHistory(ctx)
        list.removeAll { it.id == id }
        list.add(0, VideoItem(id, title.trim(), channel.ifBlank { "YouTube" }, channel, "", "https://i.ytimg.com/vi/$id/hqdefault.jpg"))
        val arr = JSONArray()
        list.take(35).forEach {
            arr.put(JSONObject().put("id", it.id).put("t", it.title).put("ch", it.channel))
        }
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY_WATCH_HIST, arr.toString()).apply()
    }

    fun clearWatchHistory(ctx: Context) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().remove(KEY_WATCH_HIST).apply()
    }
}
