package com.example.playtube

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

enum class RepeatMode { OFF, ALL, ONE }

object MusicPrefs {
    private const val PREF = "playtube_music_prefs"
    private const val KEY_FAVS = "favorites_json_v1"
    private const val KEY_AUTOPLAY = "autoplay_enabled"
    private const val KEY_EQ_PRESET = "eq_preset_idx"
    private const val KEY_BASS = "eq_bass_strength"

    fun isAutoPlayEnabled(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean(KEY_AUTOPLAY, true)

    fun setAutoPlayEnabled(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean(KEY_AUTOPLAY, on).apply()
    }

    fun getEqPreset(ctx: Context): Int =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getInt(KEY_EQ_PRESET, 0)

    fun setEqPreset(ctx: Context, idx: Int) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putInt(KEY_EQ_PRESET, idx).apply()
    }

    fun getBassLevel(ctx: Context): Int =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getInt(KEY_BASS, 0)

    fun setBassLevel(ctx: Context, v: Int) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putInt(KEY_BASS, v.coerceIn(0, 1000)).apply()
    }

    fun getFavorites(ctx: Context): MutableList<VideoItem> {
        val raw = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_FAVS, "[]") ?: "[]"
        val out = mutableListOf<VideoItem>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (id.length == 11) {
                    out.add(
                        VideoItem(
                            id = id,
                            title = o.optString("title", "Video"),
                            channel = o.optString("channel", "YouTube"),
                            meta = o.optString("meta", o.optString("channel", "YouTube")),
                            duration = o.optString("duration", ""),
                            thumbUrl = o.optString("thumb", "https://i.ytimg.com/vi/$id/hqdefault.jpg"),
                            channelThumbUrl = o.optString("avatar", "")
                        )
                    )
                }
            }
        } catch (_: Exception) {}
        return out
    }

    private fun saveFavorites(ctx: Context, list: List<VideoItem>) {
        val arr = JSONArray()
        list.take(100).forEach { v ->
            arr.put(JSONObject().apply {
                put("id", v.id)
                put("title", v.title)
                put("channel", v.channel)
                put("meta", v.meta)
                put("duration", v.duration)
                put("thumb", v.thumbUrl)
                put("avatar", v.channelThumbUrl)
            })
        }
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY_FAVS, arr.toString()).apply()
    }

    fun isFavorite(ctx: Context, videoId: String): Boolean {
        if (videoId.length != 11) return false
        return getFavorites(ctx).any { it.id == videoId }
    }

    fun toggleFavorite(ctx: Context, item: VideoItem): Boolean {
        val list = getFavorites(ctx)
        val idx = list.indexOfFirst { it.id == item.id }
        return if (idx >= 0) {
            list.removeAt(idx)
            saveFavorites(ctx, list)
            false
        } else {
            list.add(0, item)
            saveFavorites(ctx, list)
            true
        }
    }

    fun removeFavorite(ctx: Context, videoId: String) {
        val list = getFavorites(ctx)
        if (list.removeAll { it.id == videoId }) saveFavorites(ctx, list)
    }
}

object SoundEffectsEngine {
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null

    private val presets = listOf(
        "Normal" to intArrayOf(0, 0, 0, 0, 0),
        "Bass Boost" to intArrayOf(600, 420, 80, 120, 220),
        "Pop" to intArrayOf(-120, 280, 420, 320, -80),
        "Rock" to intArrayOf(460, 220, -140, 280, 480),
        "Vocal" to intArrayOf(-180, 120, 480, 360, 140),
        "Classical" to intArrayOf(380, 240, -80, 260, 420)
    )

    private fun ensureReady(ctx: Context) {
        if (equalizer == null) {
            try {
                equalizer = Equalizer(0, 0).apply { enabled = true }
            } catch (_: Throwable) {}
        }
        if (bassBoost == null) {
            try {
                bassBoost = BassBoost(0, 0).apply {
                    enabled = true
                    val savedBass = MusicPrefs.getBassLevel(ctx)
                    if (strengthSupported && savedBass > 0) setStrength(savedBass.toShort())
                }
            } catch (_: Throwable) {}
        }
    }

    fun init(ctx: Context) {
        ensureReady(ctx)
        val preset = MusicPrefs.getEqPreset(ctx)
        if (preset > 0) applyPreset(ctx, preset)
    }

    fun applyPreset(ctx: Context, presetIdx: Int) {
        MusicPrefs.setEqPreset(ctx, presetIdx)
        ensureReady(ctx)
        val eq = equalizer ?: return
        val gains = presets.getOrNull(presetIdx)?.second ?: return
        try {
            val range = eq.bandLevelRange
            val minLvl = range[0].toInt()
            val maxLvl = range[1].toInt()
            val bands = eq.numberOfBands.toInt()
            for (i in 0 until bands) {
                val target = gains[i.coerceAtMost(gains.lastIndex)].coerceIn(minLvl, maxLvl)
                eq.setBandLevel(i.toShort(), target.toShort())
            }
        } catch (_: Throwable) {}
    }

    private fun setBandProgress(ctx: Context, band: Int, progress0To100: Int) {
        ensureReady(ctx)
        val eq = equalizer ?: return
        try {
            val range = eq.bandLevelRange
            val minLvl = range[0].toInt()
            val maxLvl = range[1].toInt()
            val target = minLvl + ((maxLvl - minLvl) * progress0To100) / 100
            eq.setBandLevel(band.toShort(), target.toShort())
        } catch (_: Throwable) {}
    }

    private fun setBass(ctx: Context, strength: Int) {
        MusicPrefs.setBassLevel(ctx, strength)
        ensureReady(ctx)
        try {
            bassBoost?.let { bb ->
                bb.enabled = strength > 0
                if (bb.strengthSupported) bb.setStrength(strength.coerceIn(0, 1000).toShort())
            }
        } catch (_: Throwable) {}
    }

    private fun openSystemSoundEffects(ctx: Context) {
        val intents = listOf(
            Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).apply {
                putExtra(AudioEffect.EXTRA_AUDIO_SESSION, 0)
                putExtra(AudioEffect.EXTRA_PACKAGE_NAME, ctx.packageName)
                putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
            },
            Intent(Settings.ACTION_SOUND_SETTINGS)
        )
        for (i in intents) {
            try {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(i)
                return
            } catch (_: Exception) {}
        }
    }

    fun release() {
        try { equalizer?.release() } catch (_: Throwable) {}
        try { bassBoost?.release() } catch (_: Throwable) {}
        equalizer = null
        bassBoost = null
    }

    fun showEqualizerSheet(ctx: Context, onDismiss: () -> Unit = {}) {
        ensureReady(ctx)
        val p = AppTheme.of(ctx)
        fun dp(v: Int) = AppTheme.dp(ctx, v)
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(18))
            background = PremiumGlass.rect(p.barTop, p.sheetBg, p.barStroke, dp(24).toFloat(), dp(1), p.isDark)
        }
        root.addView(TextView(ctx).apply {
            text = "Equalizer & SoundAlive"
            textSize = 16f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
        })

        // Preset Chips
        val presetScroll = HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false }
        val presetRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val presetViews = mutableListOf<TextView>()
        val bandSliders = mutableListOf<SeekBar>()

        fun refreshPresetStyles(selIdx: Int) {
            presetViews.forEachIndexed { i, tv ->
                val sel = (i == selIdx)
                tv.setTextColor(if (sel) p.chipSelText else p.textPrimary)
                tv.background = if (sel) {
                    GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(p.chipSelBg) }
                } else {
                    PremiumGlass.rect(p.chipTop, p.chipBot, p.chipStroke, dp(14).toFloat(), dp(1), p.isDark)
                }
            }
        }

        fun syncBandSliders() {
            val eq = equalizer ?: return
            try {
                val range = eq.bandLevelRange
                val minLvl = range[0].toInt()
                val span = (range[1].toInt() - minLvl).coerceAtLeast(1)
                bandSliders.forEachIndexed { idx, sb ->
                    val cur = eq.getBandLevel(idx.toShort()).toInt()
                    sb.progress = (((cur - minLvl) * 100) / span).coerceIn(0, 100)
                }
            } catch (_: Throwable) {}
        }

        presets.forEachIndexed { idx, (name, _) ->
            val tv = TextView(ctx).apply {
                text = name; textSize = 12f; setTypeface(null, Typeface.BOLD)
                setPadding(dp(13), dp(7), dp(13), dp(7))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) }
                AppTheme.attachBounce(this)
                setOnClickListener {
                    applyPreset(ctx, idx)
                    refreshPresetStyles(idx)
                    syncBandSliders()
                }
            }
            presetViews.add(tv)
            presetRow.addView(tv)
        }
        refreshPresetStyles(MusicPrefs.getEqPreset(ctx))
        presetScroll.addView(presetRow)
        root.addView(presetScroll)

        // 5-Band Sliders
        val eq = equalizer
        if (eq != null) {
            val bands = try { eq.numberOfBands.toInt().coerceAtMost(5) } catch (_: Throwable) { 0 }
            val range = try { eq.bandLevelRange } catch (_: Throwable) { shortArrayOf(-1500, 1500) }
            val minLvl = range[0].toInt()
            val span = (range[1].toInt() - minLvl).coerceAtLeast(1)

            for (i in 0 until bands) {
                val freqHz = try { eq.getCenterFreq(i.toShort()) / 1000 } catch (_: Throwable) { (i + 1) * 100 }
                val freqLbl = if (freqHz >= 1000) String.format(Locale.US, "%.1fkHz", freqHz / 1000f) else "${freqHz}Hz"
                val curLvl = try { eq.getBandLevel(i.toShort()).toInt() } catch (_: Throwable) { 0 }
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) }
                }
                row.addView(TextView(ctx).apply {
                    text = freqLbl; textSize = 11f; setTypeface(null, Typeface.BOLD); setTextColor(p.textSecondary)
                    layoutParams = LinearLayout.LayoutParams(dp(54), ViewGroup.LayoutParams.WRAP_CONTENT)
                })
                val sb = SeekBar(ctx).apply {
                    max = 100
                    progress = (((curLvl - minLvl) * 100) / span).coerceIn(0, 100)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(s: SeekBar?, prog: Int, fromUser: Boolean) {
                            if (fromUser) setBandProgress(ctx, i, prog)
                        }
                        override fun onStartTrackingTouch(s: SeekBar?) {}
                        override fun onStopTrackingTouch(s: SeekBar?) {}
                    })
                }
                bandSliders.add(sb)
                row.addView(sb)
                root.addView(row)
            }
        } else {
            root.addView(TextView(ctx).apply {
                text = "Device restricts global in-app EQ. Use Dolby Atmos / Sound Quality below."
                textSize = 12f; setTextColor(p.textSecondary)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) }
            })
        }

        // Bass Boost Row
        val bassRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }
        }
        val bassLabel = TextView(ctx).apply {
            val pct = MusicPrefs.getBassLevel(ctx) / 10
            text = "Bass $pct%"; textSize = 12f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            layoutParams = LinearLayout.LayoutParams(dp(66), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val bassSeek = SeekBar(ctx).apply {
            max = 1000
            progress = MusicPrefs.getBassLevel(ctx)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, prog: Int, fromUser: Boolean) {
                    bassLabel.text = "Bass ${prog / 10}%"
                    if (fromUser) setBass(ctx, prog)
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        bassRow.addView(bassLabel); bassRow.addView(bassSeek)
        root.addView(bassRow)

        // Samsung Dolby Atmos / System Sound Effects Button
        root.addView(TextView(ctx).apply {
            text = "Dolby Atmos & System Sound Effects"
            textSize = 13f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
            setTextColor(p.textPrimary)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = PremiumGlass.rect(p.iconTop, p.iconBot, p.iconStroke, dp(14).toFloat(), dp(1), p.isDark)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }
            AppTheme.attachBounce(this)
            setOnClickListener {
                dialog.dismiss()
                openSystemSoundEffects(ctx)
            }
        })

        val scroll = ScrollView(ctx).apply {
            addView(root)
            scaleX = 0.92f; scaleY = 0.92f; alpha = 0f
        }
        dialog.setContentView(scroll)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val w = (ctx.resources.displayMetrics.widthPixels * 0.92f).toInt().coerceAtMost(dp(440))
            setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.CENTER)
        }
        dialog.setOnDismissListener { onDismiss() }
        dialog.show()
        scroll.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(200L).setInterpolator(DecelerateInterpolator(1.7f)).start()
    }
}

object FavoritesSheet {
    fun show(
        ctx: Context,
        onPlayAll: (List<VideoItem>, Boolean) -> Unit,
        onPlayItem: (VideoItem) -> Unit,
        onChanged: () -> Unit = {}
    ) {
        val p = AppTheme.of(ctx)
        fun dp(v: Int) = AppTheme.dp(ctx, v)
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(18))
            background = PremiumGlass.rect(p.barTop, p.sheetBg, p.barStroke, dp(24).toFloat(), dp(1), p.isDark)
        }
        val titleTv = TextView(ctx).apply {
            textSize = 16f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
        }
        root.addView(titleTv)

        val actionRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
        }
        val listCol = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

        fun makeActionPill(label: String, primary: Boolean, onClick: () -> Unit) = TextView(ctx).apply {
            text = label; textSize = 13f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
            setTextColor(if (primary) p.chipSelText else p.textPrimary)
            setPadding(dp(14), dp(9), dp(14), dp(9))
            background = if (primary) {
                GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(p.chipSelBg) }
            } else {
                PremiumGlass.rect(p.chipTop, p.chipBot, p.chipStroke, dp(16).toFloat(), dp(1), p.isDark)
            }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
            AppTheme.attachBounce(this)
            setOnClickListener { onClick() }
        }

        val btnPlayAll = makeActionPill("▶ Play All", true) {
            val cur = MusicPrefs.getFavorites(ctx)
            if (cur.isNotEmpty()) { dialog.dismiss(); onPlayAll(cur, false) }
        }
        val btnShuffleAll = makeActionPill("🔀 Shuffle", false) {
            val cur = MusicPrefs.getFavorites(ctx)
            if (cur.isNotEmpty()) { dialog.dismiss(); onPlayAll(cur, true) }
        }
        actionRow.addView(btnPlayAll); actionRow.addView(btnShuffleAll)
        root.addView(actionRow)

        fun rebuild() {
            val favs = MusicPrefs.getFavorites(ctx)
            titleTv.text = "♥ Favorites (${favs.size})"
            actionRow.visibility = if (favs.isNotEmpty()) View.VISIBLE else View.GONE
            listCol.removeAllViews()
            if (favs.isEmpty()) {
                listCol.addView(TextView(ctx).apply {
                    text = "No favorites saved yet.\nTap ♡ while playing a song to save it here."
                    textSize = 13f; setTextColor(p.textSecondary); gravity = Gravity.CENTER
                    setPadding(dp(12), dp(24), dp(12), dp(24))
                })
                return
            }
            favs.forEach { item ->
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    background = PremiumGlass.rect(p.cardTop, p.cardBot, p.cardStroke, dp(14).toFloat(), dp(1), p.isDark)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
                    AppTheme.attachBounce(this)
                    setOnClickListener { dialog.dismiss(); onPlayItem(item) }
                }
                val thumb = ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    outlineProvider = object : ViewOutlineProvider() {
                        override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(10).toFloat()) }
                    }
                    clipToOutline = true
                    layoutParams = LinearLayout.LayoutParams(dp(76), dp(44)).apply { marginEnd = dp(10) }
                }
                ThumbLoader.load(item.thumbUrl, thumb)

                val info = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
                }
                info.addView(TextView(ctx).apply {
                    text = item.title; textSize = 13f; setTypeface(null, Typeface.BOLD); setTextColor(p.textPrimary)
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                })
                info.addView(TextView(ctx).apply {
                    text = item.channel; textSize = 11f; setTextColor(p.textSecondary)
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                })

                val delBtn = ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.CENTER
                    setImageDrawable(AppIcons.close(dp(15), p.textSecondary))
                    layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
                    AppTheme.attachBounce(this)
                    setOnClickListener {
                        MusicPrefs.removeFavorite(ctx, item.id)
                        onChanged()
                        rebuild()
                    }
                }
                row.addView(thumb); row.addView(info); row.addView(delBtn)
                listCol.addView(row)
            }
        }
        rebuild()

        val listScroll = ScrollView(ctx).apply {
            addView(listCol)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        root.addView(listScroll)
        root.scaleX = 0.92f; root.scaleY = 0.92f; root.alpha = 0f

        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val w = (ctx.resources.displayMetrics.widthPixels * 0.92f).toInt().coerceAtMost(dp(460))
            val maxH = (ctx.resources.displayMetrics.heightPixels * 0.72f).toInt()
            setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.CENTER)
            listScroll.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxH.coerceAtMost(dp(420)))
        }
        dialog.show()
        root.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(210L).setInterpolator(DecelerateInterpolator(1.7f)).start()
    }
}

class SpectrumVisualizerView(ctx: Context) : View(ctx) {
    var isPlaying: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                if (value && visibility == VISIBLE && isAttachedToWindow) postInvalidateOnAnimation()
                else invalidate()
            }
        }
    var isDarkTheme: Boolean = true
        set(value) {
            field = value
            rebuildShader()
            invalidate()
        }

    private val barCount = 16
    private val density = ctx.resources.displayMetrics.density
    private val rect = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val phases = FloatArray(barCount) { i -> (i * 0.52f) }
    private val speeds = FloatArray(barCount) { i -> 2.4f + (i % 5) * 0.55f }

    private fun rebuildShader() {
        val w = width.toFloat().coerceAtLeast(200f)
        val c1 = if (isDarkTheme) Color.parseColor("#FF5C8A") else Color.parseColor("#EF4444")
        val c2 = if (isDarkTheme) Color.parseColor("#8B5CF6") else Color.parseColor("#6366F1")
        val c3 = if (isDarkTheme) Color.parseColor("#38BDF8") else Color.parseColor("#0EA5E9")
        paint.shader = LinearGradient(0f, 0f, w, 0f, intArrayOf(c1, c2, c3), null, Shader.TileMode.CLAMP)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildShader()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        if (paint.shader == null) rebuildShader()

        val sec = SystemClock.uptimeMillis() / 1000f
        val gap = 4.5f * density
        val barW = ((w - gap * (barCount + 1)) / barCount).coerceAtLeast(3f * density)
        val radius = barW / 2f
        val minBarH = 4f * density

        for (i in 0 until barCount) {
            val centerBias = 1f - (kotlin.math.abs(i - (barCount - 1) / 2f) / (barCount / 2f)) * 0.35f
            val amp = if (isPlaying) {
                val wave1 = (sin((sec * speeds[i] + phases[i]).toDouble()) * 0.5 + 0.5).toFloat()
                val wave2 = (sin((sec * (speeds[i] * 1.7f) + i * 1.1f).toDouble()) * 0.5 + 0.5).toFloat()
                (0.18f + 0.82f * (wave1 * 0.65f + wave2 * 0.35f)) * centerBias
            } else {
                0.14f
            }
            val barH = (minBarH + (h - minBarH) * amp).coerceAtMost(h)
            val left = gap + i * (barW + gap)
            val top = (h - barH) / 2f
            rect.set(left, top, left + barW, top + barH)
            canvas.drawRoundRect(rect, radius, radius, paint)
        }
        if (isPlaying && visibility == VISIBLE) postInvalidateOnAnimation()
    }
}

class MusicModeView(
    ctx: Context,
    private val onSwitchToVideo: () -> Unit,
    private val onMinimize: () -> Unit,
    private val onPlayPause: () -> Unit,
    private val onNext: () -> Unit,
    private val onPrev: () -> Unit,
    private val onSeekMs: (Long) -> Unit,
    private val onToggleShuffle: () -> Unit,
    private val onCycleRepeat: () -> Unit,
    private val onToggleFavorite: () -> Unit,
    private val onOpenEqualizer: () -> Unit,
    private val onOpenAudioOutput: () -> Unit,
    private val onOpenQueue: () -> Unit,
    private val onCycleSleep: () -> Unit,
    private val onToggleAutoPlay: () -> Unit,
    private val onOpenVideoSettings: () -> Unit,
    private val onShare: () -> Unit
) : FrameLayout(ctx) {

    private fun dp(v: Int) = AppTheme.dp(context, v)

    private val bgView: View
    private val topBar: LinearLayout
    private val btnMin: ImageView
    private val modePill: TextView
    private val btnAudio: ImageView
    private val btnEq: TextView
    private val btnQueueTop: TextView

    private val artGlow: View
    private val artFrame: FrameLayout
    private val artImg: ImageView
    private val visualizer: SpectrumVisualizerView

    private val titleTv: TextView
    private val artistTv: TextView
    private val favBtn: TextView

    private val seekBar: SeekBar
    private val posTv: TextView
    private val durTv: TextView

    private val btnShuffle: TextView
    private val btnPrev: TextView
    private val btnPlayPause: ImageView
    private val btnNext: TextView
    private val btnRepeat: TextView

    private val chipSpeed: TextView
    private val chipSleep: TextView
    private val chipAutoplay: TextView
    private val chipShare: TextView

    private var durationMs = 0L
    private var userSeeking = false
    private var lastArtVid = ""

    init {
        isClickable = true
        isFocusable = true

        bgView = View(ctx).apply {
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        addView(bgView)

        val scroll = ScrollView(ctx).apply {
            isFillViewport = true
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(18), dp(12), dp(18), dp(24))
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        // Top Bar
        topBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { bottomMargin = dp(12) }
        }
        btnMin = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
            AppTheme.attachBounce(this); setOnClickListener { onMinimize() }
        }
        modePill = TextView(ctx).apply {
            text = "🎬 Video Mode"
            textSize = 12f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
            setPadding(dp(14), dp(8), dp(14), dp(8))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(10)
            }
            AppTheme.attachBounce(this); setOnClickListener { onSwitchToVideo() }
        }
        val spacer = View(ctx).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }
        btnAudio = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(8) }
            AppTheme.attachBounce(this); setOnClickListener { onOpenAudioOutput() }
        }
        btnEq = TextView(ctx).apply {
            text = "EQ"; textSize = 12f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(8) }
            AppTheme.attachBounce(this); setOnClickListener { onOpenEqualizer() }
        }
        btnQueueTop = TextView(ctx).apply {
            text = "☰"; textSize = 15f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
            AppTheme.attachBounce(this); setOnClickListener { onOpenQueue() }
        }
        topBar.addView(btnMin); topBar.addView(modePill); topBar.addView(spacer)
        topBar.addView(btnAudio); topBar.addView(btnEq); topBar.addView(btnQueueTop)
        col.addView(topBar)

        // Album Art + Ambient Glow
        val artWrap = FrameLayout(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(250), dp(250)).apply { topMargin = dp(4); bottomMargin = dp(10) }
        }
        artGlow = View(ctx).apply {
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        artFrame = FrameLayout(ctx).apply {
            elevation = dp(12).toFloat()
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(26).toFloat()) }
            }
            clipToOutline = true
            layoutParams = LayoutParams(dp(220), dp(220), Gravity.CENTER)
        }
        artImg = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.parseColor("#1A1C28"))
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        artFrame.addView(artImg)
        artWrap.addView(artGlow); artWrap.addView(artFrame)
        col.addView(artWrap)

        // Live Audio Visualizer
        visualizer = SpectrumVisualizerView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(220), dp(32)).apply { bottomMargin = dp(12) }
        }
        col.addView(visualizer)

        // Title + Artist + Favorite Heart
        val infoRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) }
        }
        val textCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10) }
        }
        titleTv = TextView(ctx).apply {
            text = "PlayTube Music"; textSize = 18f; setTypeface(null, Typeface.BOLD)
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END
        }
        artistTv = TextView(ctx).apply {
            text = "YouTube"; textSize = 13f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3) }
        }
        textCol.addView(titleTv); textCol.addView(artistTv)
        favBtn = TextView(ctx).apply {
            text = "♡"; textSize = 22f; gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            AppTheme.attachBounce(this); setOnClickListener { onToggleFavorite() }
        }
        infoRow.addView(textCol); infoRow.addView(favBtn)
        col.addView(infoRow)

        // Interactive SeekBar + Time Labels
        seekBar = SeekBar(ctx).apply {
            max = 1000
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser && durationMs > 0L) {
                        posTv.text = formatTime((durationMs * progress) / 1000L)
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) { userSeeking = true }
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    userSeeking = false
                    val pVal = sb?.progress ?: 0
                    if (durationMs > 0L) onSeekMs((durationMs * pVal) / 1000L)
                }
            })
        }
        col.addView(seekBar)

        val timeRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), 0, dp(4), dp(14))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        posTv = TextView(ctx).apply { text = "0:00"; textSize = 11f; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
        durTv = TextView(ctx).apply { text = "0:00"; textSize = 11f; gravity = Gravity.END }
        timeRow.addView(posTv); timeRow.addView(durTv)
        col.addView(timeRow)

        // Samsung Music Transport Controls Row
        val ctrlRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(18) }
        }
        fun makeCtrlTxt(label: String, size: Int, textSz: Float, onClick: () -> Unit) = TextView(ctx).apply {
            text = label; textSize = textSz; gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)).apply { setMargins(dp(7), 0, dp(7), 0) }
            AppTheme.attachBounce(this); setOnClickListener { onClick() }
        }
        btnShuffle = makeCtrlTxt("🔀", 42, 16f) { onToggleShuffle() }
        btnPrev = makeCtrlTxt("⏮", 48, 20f) { onPrev() }
        btnPlayPause = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(AppIcons.pause(dp(26)))
            elevation = dp(8).toFloat()
            layoutParams = LinearLayout.LayoutParams(dp(66), dp(66)).apply { setMargins(dp(12), 0, dp(12), 0) }
            AppTheme.attachBounce(this); setOnClickListener { onPlayPause() }
        }
        btnNext = makeCtrlTxt("⏭", 48, 20f) { onNext() }
        btnRepeat = makeCtrlTxt("🔁", 42, 16f) { onCycleRepeat() }

        ctrlRow.addView(btnShuffle); ctrlRow.addView(btnPrev); ctrlRow.addView(btnPlayPause); ctrlRow.addView(btnNext); ctrlRow.addView(btnRepeat)
        col.addView(ctrlRow)

        // Bottom Samsung Music / YouTube Quick Action Chips
        val bottomScroll = HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val bottomRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fun makePill(label: String, onClick: () -> Unit) = TextView(ctx).apply {
            text = label; textSize = 12f; setTypeface(null, Typeface.BOLD)
            setPadding(dp(13), dp(8), dp(13), dp(8))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) }
            AppTheme.attachBounce(this); setOnClickListener { onClick() }
        }
        chipSpeed = makePill("⚙️ Quality / Speed") { onOpenVideoSettings() }
        chipSleep = makePill("🌙 Sleep: Off") { onCycleSleep() }
        chipAutoplay = makePill("⚡ Autoplay: ON") { onToggleAutoPlay() }
        chipShare = makePill("↗ Share") { onShare() }
        bottomRow.addView(chipSpeed); bottomRow.addView(chipSleep); bottomRow.addView(chipAutoplay); bottomRow.addView(chipShare)
        bottomScroll.addView(bottomRow)
        col.addView(bottomScroll)

        scroll.addView(col)
        addView(scroll)
        applyTheme()
    }

    private fun formatTime(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val hrs = totalSec / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return if (hrs > 0) String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
        else String.format(Locale.US, "%d:%02d", mins, secs)
    }

    fun applyTheme() {
        val p = AppTheme.of(context)
        val gradColors = if (p.isDark) {
            intArrayOf(Color.parseColor("#181B2C"), Color.parseColor("#0D0F18"), p.bg)
        } else {
            intArrayOf(Color.parseColor("#EEF3FF"), Color.parseColor("#F6F8FC"), p.bg)
        }
        bgView.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, gradColors)
        artGlow.background = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = dp(125).toFloat()
            colors = intArrayOf(
                if (p.isDark) Color.parseColor("#556366F1") else Color.parseColor("#336366F1"),
                Color.TRANSPARENT
            )
        }
        btnMin.background = PremiumGlass.oval(p.iconTop, p.iconBot, p.iconStroke, dp(1), p.isDark)
        btnMin.setImageDrawable(AppIcons.chevronDown(dp(18), p.textPrimary))
        modePill.setTextColor(p.textPrimary)
        modePill.background = PremiumGlass.rect(p.chipTop, p.chipBot, p.chipStroke, dp(16).toFloat(), dp(1), p.isDark)
        btnAudio.background = PremiumGlass.oval(p.iconTop, p.iconBot, p.iconStroke, dp(1), p.isDark)
        btnAudio.setImageDrawable(AudioOutputSheet.icon(dp(18), p.textPrimary))
        btnEq.setTextColor(p.textPrimary)
        btnEq.background = PremiumGlass.oval(p.iconTop, p.iconBot, p.iconStroke, dp(1), p.isDark)
        btnQueueTop.setTextColor(p.textPrimary)
        btnQueueTop.background = PremiumGlass.oval(p.iconTop, p.iconBot, p.iconStroke, dp(1), p.isDark)

        visualizer.isDarkTheme = p.isDark
        titleTv.setTextColor(p.textPrimary)
        artistTv.setTextColor(p.textSecondary)
        posTv.setTextColor(p.textSecondary)
        durTv.setTextColor(p.textSecondary)
        btnPrev.setTextColor(p.textPrimary)
        btnPrev.background = PremiumGlass.oval(p.iconTop, p.iconBot, p.iconStroke, dp(1), p.isDark)
        btnNext.setTextColor(p.textPrimary)
        btnNext.background = PremiumGlass.oval(p.iconTop, p.iconBot, p.iconStroke, dp(1), p.isDark)
        btnPlayPause.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.parseColor("#FF3B5C"), Color.parseColor("#6366F1"))
        ).apply {
            shape = GradientDrawable.OVAL
            setStroke(dp(1), Color.parseColor("#88FFFFFF"))
        }

        listOf(chipSpeed, chipSleep, chipAutoplay, chipShare).forEach {
            it.setTextColor(p.textPrimary)
            it.background = PremiumGlass.rect(p.chipTop, p.chipBot, p.chipStroke, dp(14).toFloat(), dp(1), p.isDark)
        }
    }

    fun updateState(
        videoId: String,
        title: String,
        channel: String,
        playing: Boolean,
        posMs: Long,
        durMs: Long,
        isFav: Boolean,
        shuffle: Boolean,
        repeat: RepeatMode,
        autoPlay: Boolean,
        sleepMins: Int
    ) {
        val p = AppTheme.of(context)
        if (title.isNotBlank()) titleTv.text = title
        if (channel.isNotBlank()) artistTv.text = channel
        if (videoId.length == 11 && videoId != lastArtVid) {
            lastArtVid = videoId
            ThumbLoader.load("https://i.ytimg.com/vi/$videoId/hqdefault.jpg", artImg)
        }

        visualizer.isPlaying = playing && visibility == VISIBLE
        btnPlayPause.setImageDrawable(if (playing) AppIcons.pause(dp(26)) else AppIcons.play(dp(26)))
        val targetScale = if (playing) 1f else 0.92f
        if (kotlin.math.abs(artFrame.scaleX - targetScale) > 0.01f) {
            artFrame.animate().scaleX(targetScale).scaleY(targetScale).setDuration(260L).setInterpolator(DecelerateInterpolator(1.6f)).start()
        }

        durationMs = durMs.coerceAtLeast(0L)
        durTv.text = formatTime(durationMs)
        if (!userSeeking) {
            posTv.text = formatTime(posMs)
            seekBar.progress = if (durationMs > 0L) ((posMs * 1000L) / durationMs).toInt().coerceIn(0, 1000) else 0
        }

        favBtn.text = if (isFav) "♥" else "♡"
        favBtn.setTextColor(if (isFav) Color.parseColor("#FF3B5C") else p.textSecondary)

        btnShuffle.setTextColor(if (shuffle) p.chipSelText else p.textPrimary)
        btnShuffle.background = if (shuffle) {
            GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(p.chipSelBg) }
        } else {
            PremiumGlass.oval(p.iconTop, p.iconBot, p.iconStroke, dp(1), p.isDark)
        }

        btnRepeat.text = when (repeat) {
            RepeatMode.ONE -> "🔂"
            else -> "🔁"
        }
        val repOn = repeat != RepeatMode.OFF
        btnRepeat.setTextColor(if (repOn) p.chipSelText else p.textPrimary)
        btnRepeat.background = if (repOn) {
            GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(p.chipSelBg) }
        } else {
            PremiumGlass.oval(p.iconTop, p.iconBot, p.iconStroke, dp(1), p.isDark)
        }

        chipSleep.text = if (sleepMins > 0) "🌙 Sleep: ${sleepMins}m" else "🌙 Sleep: Off"
        chipAutoplay.text = if (autoPlay) "⚡ Autoplay: ON" else "⚡ Autoplay: OFF"
    }
}
