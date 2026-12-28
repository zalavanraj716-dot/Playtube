package com.example.playtube
import android.view.MotionEvent
import kotlin.math.abs

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class AspectRatio16x9Box(ctx: Context) : FrameLayout(ctx) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = (w * 9) / 16
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)
        )
    }
}

class VideoFeedAdapter(
    private val onMoreClick: ((VideoItem) -> Unit)? = null,
    private val onClick: (VideoItem) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private val items = mutableListOf<VideoItem>()
    fun removeBlocked(ctx: android.content.Context) {
        val before = items.size
        items.removeAll { BlockedContentStore.isBlocked(ctx, it) }
        if (items.size != before) notifyDataSetChanged()
    }

    private val seenIds = HashSet<String>()
    private var isDark = true
    private var headerView: View? = null
    private var lastAnimatedPos = -1

    init { setHasStableIds(true) }

    override fun getItemId(position: Int): Long {
        if (headerView != null && position == 0) return -1L
        val idx = position - (if (headerView != null) 1 else 0)
        return items.getOrNull(idx)?.id?.hashCode()?.toLong() ?: RecyclerView.NO_ID
    }

    fun setHeaderView(v: View?) {
        headerView = v
        notifyDataSetChanged()
    }

    fun setDark(dark: Boolean) {
        if (isDark != dark) {
            isDark = dark
            notifyDataSetChanged()
        }
    }

    fun submit(list: List<VideoItem>) {
        items.clear()
        seenIds.clear()
        lastAnimatedPos = -1
        list.forEach { if (seenIds.add(it.id)) items.add(it) }
        notifyDataSetChanged()
    }

    fun append(list: List<VideoItem>) {
        val offset = if (headerView != null) 1 else 0
        val start = items.size + offset
        var added = 0
        list.forEach {
            if (seenIds.add(it.id)) {
                items.add(it)
                added++
            }
        }
        if (added > 0) notifyItemRangeInserted(start, added)
    }

    private fun dp(ctx: Context, v: Int): Int = AppTheme.dp(ctx, v)

    override fun getItemViewType(position: Int): Int = if (headerView != null && position == 0) 0 else 1

    override fun getItemCount(): Int = items.size + (if (headerView != null) 1 else 0)

    class HeaderVH(val box: FrameLayout) : RecyclerView.ViewHolder(box)

    class VH(
        val card: LinearLayout,
        val thumbBox: FrameLayout,
        val thumb: ImageView,
        val badge: TextView,
        val resumeFill: View,
        val avatarBox: FrameLayout,
        val avatarLetter: TextView,
        val avatarImg: ImageView,
        val title: TextView,
        val meta: TextView,
        val moreBtn: ImageView
    ) : RecyclerView.ViewHolder(card)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val ctx = parent.context
        if (viewType == 0) {
            val box = FrameLayout(ctx).apply {
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            return HeaderVH(box)
        }
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 4), dp(ctx, 4), dp(ctx, 4), dp(ctx, 5))
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(ctx, 4), dp(ctx, 6), dp(ctx, 4), dp(ctx, 6))
            }
        }
        AppTheme.attachBounce(card, 0.985f)

        val thumbBox = AspectRatio16x9Box(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, dp(ctx, 14).toFloat())
                }
            }
            clipToOutline = true
            PremiumGlass.apply3d(this, 6f, AppTheme.of(context).isDark)
        }
        val thumb = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val badge = TextView(ctx).apply {
            textSize = 11f; setTypeface(null, Typeface.BOLD); setTextColor(Color.WHITE)
            setPadding(dp(ctx, 4), dp(ctx, 3), dp(ctx, 4), dp(ctx, 3))
            background = AppTheme.glassRect(Color.parseColor("#BF1A1A24"), Color.parseColor("#CC0D0D14"), Color.parseColor("#38FFFFFF"), dp(ctx, 8).toFloat(), dp(ctx, 1))
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
                setMargins(0, 0, dp(ctx, 4), dp(ctx, 4))
            }
        }
        val resumeFill = View(ctx).apply {
            setBackgroundColor(Color.parseColor("#FF3B5C"))
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(0, dp(ctx, 3), Gravity.BOTTOM or Gravity.START)
        }
        thumbBox.addView(thumb); thumbBox.addView(resumeFill); thumbBox.addView(badge); card.addView(thumbBox)

        val infoRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.TOP
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(ctx, 2), dp(ctx, 4), 0, 0)
            }
        }
        val avatarBox = FrameLayout(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 36), dp(ctx, 36)).apply { marginEnd = dp(ctx, 10); topMargin = dp(ctx, 2) }
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) { outline.setOval(0, 0, view.width, view.height) }
            }
            clipToOutline = true
        }
        val avatarLetter = TextView(ctx).apply {
            textSize = 15f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val avatarImg = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        avatarBox.addView(avatarLetter); avatarBox.addView(avatarImg)

        val textCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val title = TextView(ctx).apply {
            textSize = 15f; setTypeface(null, Typeface.BOLD); maxLines = 2; ellipsize = TextUtils.TruncateAt.END
        }
        val meta = TextView(ctx).apply {
            textSize = 12f; maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(ctx, 3) }
        }
        textCol.addView(title); textCol.addView(meta)

        val moreBtn = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 34), dp(ctx, 34)).apply { marginStart = dp(ctx, 4) }
            visibility = if (onMoreClick != null) View.VISIBLE else View.GONE
            AppTheme.attachBounce(this)
        }

        TouchSoundEngine.tagSound(moreBtn, TouchSoundEngine.SoundType.SHEET_OPEN)
        infoRow.addView(avatarBox); infoRow.addView(textCol); infoRow.addView(moreBtn)
        card.addView(infoRow)
        return VH(card, thumbBox, thumb, badge, resumeFill, avatarBox, avatarLetter, avatarImg, title, meta, moreBtn)
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, pos: Int) {
        if (holder is HeaderVH) {
            val hv = headerView ?: return
            if (hv.parent !== holder.box) {
                (hv.parent as? ViewGroup)?.removeView(hv)
                holder.box.removeAllViews()
                holder.box.addView(hv)
            }
            return
        }
        val h = holder as VH
        val idx = pos - (if (headerView != null) 1 else 0)
        if (idx !in items.indices) return
        val ctx = h.card.context
        val p = AppTheme.palette(isDark)
        val item = items[idx]
        h.card.animate().cancel()
        h.card.scaleX = 1f; h.card.scaleY = 1f; h.card.alpha = 1f; h.card.translationX = 0f; h.card.translationY = 0f
        PremiumGlass.apply3d(h.thumbBox, 6f, isDark)
        h.card.background = NeumorphStyle.raised(dp(ctx, 18).toFloat(), isDark)
        h.thumbBox.setBackgroundColor(p.thumbBg)
        h.avatarBox.setBackgroundColor(p.avatarBg)
        h.avatarLetter.setTextColor(p.textPrimary)
        h.title.setTextColor(p.textPrimary)
        h.meta.setTextColor(p.textSecondary)

        h.title.text = item.title
        h.meta.text = item.meta
        h.avatarLetter.text = item.channel.firstOrNull()?.uppercaseChar()?.toString() ?: "Y"
        h.badge.visibility = if (item.duration.isNotBlank()) View.VISIBLE else View.GONE
        if (item.duration.isNotBlank()) h.badge.text = item.duration
        if (h.thumb.tag != item.thumbUrl) h.thumb.setImageDrawable(null)
        if (h.avatarImg.tag != item.channelThumbUrl) h.avatarImg.setImageDrawable(null)
        ThumbLoader.load(item.thumbUrl, h.thumb)
        if (item.channelThumbUrl.startsWith("http")) {
            h.avatarImg.visibility = View.VISIBLE
            ThumbLoader.load(item.channelThumbUrl, h.avatarImg)
        } else {
            h.avatarImg.visibility = View.GONE
            h.avatarImg.setImageDrawable(null)
        }
        val watchFrac = WatchProgressStore.getFraction(ctx, item.id)
        if (watchFrac > 0.02f) {
            h.resumeFill.visibility = View.VISIBLE
            h.thumbBox.post {
                val tw = h.thumbBox.width
                if (tw > 0) {
                    val lp = h.resumeFill.layoutParams
                    val targetW = (tw * watchFrac).toInt().coerceIn(dp(ctx, 8), tw)
                    if (lp.width != targetW) {
                        lp.width = targetW
                        h.resumeFill.layoutParams = lp
                    }
                }
            }
        } else {
            h.resumeFill.visibility = View.GONE
        }
        h.card.setOnClickListener { onClick(item) }
        if (onMoreClick != null) {
            h.card.setOnLongClickListener { v ->
                v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                onMoreClick.invoke(item)
                true
            }
        } else {
            h.card.setOnLongClickListener(null)
        }
        if (onMoreClick != null) {
            h.moreBtn.visibility = View.VISIBLE
            h.moreBtn.setImageDrawable(AppIcons.moreVert(dp(ctx, 18), p.textSecondary))
            h.moreBtn.setOnClickListener { onMoreClick.invoke(item) }
        } else {
            h.moreBtn.visibility = View.GONE
        }
    }
}

class SearchSuggestionAdapter(
    private val onSelect: (String) -> Unit,
    private val onFill: (String) -> Unit,
    private val onDeleteHistory: ((String) -> Unit)? = null
) : RecyclerView.Adapter<SearchSuggestionAdapter.VH>() {

    private val rows = mutableListOf<SearchRow>()
    private var isDark = true

    fun setDark(dark: Boolean) {
        if (isDark != dark) { isDark = dark; notifyDataSetChanged() }
    }

    fun submit(list: List<SearchRow>) {
        rows.clear(); rows.addAll(list); notifyDataSetChanged()
    }

    private fun dp(ctx: Context, v: Int): Int = AppTheme.dp(ctx, v)

    class VH(val row: LinearLayout, val icon: ImageView, val label: TextView, val fillBtn: ImageView) : RecyclerView.ViewHolder(row)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val ctx = parent.context
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(ctx, 14), dp(ctx, 11), dp(ctx, 10), dp(ctx, 11))
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val icon = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 32), dp(ctx, 32)).apply { marginEnd = dp(ctx, 10) }
        }
        val label = TextView(ctx).apply {
            textSize = 15f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val fillBtn = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 36), dp(ctx, 36))
        }
        TouchSoundEngine.tagSound(fillBtn, TouchSoundEngine.SoundType.TICK)
        row.addView(icon); row.addView(label); row.addView(fillBtn)
        return VH(row, icon, label, fillBtn)
    }

    override fun onBindViewHolder(h: VH, pos: Int) {
        val ctx = h.row.context
        val p = AppTheme.palette(isDark)
        val item = rows[pos]
        h.row.setBackgroundColor(p.bg)
        h.icon.background = AppTheme.glassOval(p.iconTop, p.iconBot, p.iconStroke, dp(ctx, 1))
        h.icon.setImageDrawable(if (item.isHistory) AppIcons.history(dp(ctx, 16), p.textSecondary) else AppIcons.search(dp(ctx, 16), p.textSecondary))
        h.label.setTextColor(p.textPrimary)
        h.label.text = item.text
        h.fillBtn.setImageDrawable(AppIcons.fillUpLeft(dp(ctx, 19), p.textMuted))
        h.row.animate().cancel()
        h.row.translationX = 0f
        h.row.alpha = 1f
        h.row.setOnClickListener { onSelect(item.text) }
        h.fillBtn.setOnClickListener { onFill(item.text) }
        if (item.isHistory && onDeleteHistory != null) {
            var sx = 0f; var sy = 0f; var swiping = false
            h.row.setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { sx = ev.rawX; sy = ev.rawY; swiping = false; false }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = ev.rawX - sx; val dy = ev.rawY - sy
                        if (!swiping && abs(dx) > dp(ctx, 14) && abs(dx) > abs(dy) * 1.35f) {
                            swiping = true
                            v.parent?.requestDisallowInterceptTouchEvent(true)
                        }
                        if (swiping) {
                            v.translationX = dx
                            v.alpha = (1f - abs(dx) / (v.width.coerceAtLeast(1) * 0.72f)).coerceIn(0.18f, 1f)
                            true
                        } else false
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                        if (swiping) {
                            val dx = ev.rawX - sx
                            val thresh = (v.width * 0.28f).coerceAtLeast(dp(ctx, 76).toFloat())
                            swiping = false
                            if (ev.actionMasked == MotionEvent.ACTION_UP && abs(dx) > thresh) {
                                val dir = if (dx > 0f) v.width.toFloat() else -v.width.toFloat()
                                v.animate().translationX(dir).alpha(0f).setDuration(160L).withEndAction {
                                    onDeleteHistory.invoke(item.text)
                                }.start()
                            } else {
                                v.animate().translationX(0f).alpha(1f).setDuration(170L).start()
                            }
                            true
                        } else false
                    }
                    else -> false
                }
            }
        } else {
            h.row.setOnTouchListener(null)
        }
    }

    override fun getItemCount(): Int = rows.size
}
