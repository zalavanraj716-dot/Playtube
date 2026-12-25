package com.example.playtube

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
    private val onClick: (VideoItem) -> Unit
) : RecyclerView.Adapter<VideoFeedAdapter.VH>() {

    private val items = mutableListOf<VideoItem>()
    private val seenIds = HashSet<String>()

    fun submit(list: List<VideoItem>) {
        items.clear()
        seenIds.clear()
        list.forEach { if (seenIds.add(it.id)) items.add(it) }
        notifyDataSetChanged()
    }

    fun append(list: List<VideoItem>) {
        val start = items.size
        var added = 0
        list.forEach {
            if (seenIds.add(it.id)) {
                items.add(it)
                added++
            }
        }
        if (added > 0) notifyItemRangeInserted(start, added)
    }

    private fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    class VH(
        root: View,
        val thumb: ImageView,
        val badge: TextView,
        val avatarLetter: TextView,
        val avatarImg: ImageView,
        val title: TextView,
        val meta: TextView
    ) : RecyclerView.ViewHolder(root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val ctx = parent.context
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 12), dp(ctx, 8), dp(ctx, 12), dp(ctx, 12))
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        val thumbBox = AspectRatio16x9Box(ctx).apply {
            setBackgroundColor(Color.parseColor("#1E1E24"))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, dp(ctx, 14).toFloat())
                }
            }
            clipToOutline = true
        }

        val thumb = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        val badge = TextView(ctx).apply {
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(dp(ctx, 7), dp(ctx, 3), dp(ctx, 7), dp(ctx, 3))
            background = GradientDrawable().apply {
                cornerRadius = dp(ctx, 6).toFloat()
                setColor(Color.parseColor("#CC000000"))
            }
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
                setMargins(0, 0, dp(ctx, 8), dp(ctx, 8))
            }
        }
        thumbBox.addView(thumb)
        thumbBox.addView(badge)
        root.addView(thumbBox)

        val infoRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(ctx, 10)
            }
        }

        val avatarBox = FrameLayout(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 36), dp(ctx, 36)).apply {
                marginEnd = dp(ctx, 10)
                topMargin = dp(ctx, 2)
            }
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setOval(0, 0, view.width, view.height)
                }
            }
            clipToOutline = true
            setBackgroundColor(Color.parseColor("#2A2A34"))
        }

        val avatarLetter = TextView(ctx).apply {
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val avatarImg = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        avatarBox.addView(avatarLetter)
        avatarBox.addView(avatarImg)

        val textCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val title = TextView(ctx).apply {
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#F5F5F7"))
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val meta = TextView(ctx).apply {
            textSize = 12f
            setTextColor(Color.parseColor("#A5A5B0"))
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(ctx, 3)
            }
        }
        textCol.addView(title)
        textCol.addView(meta)
        infoRow.addView(avatarBox)
        infoRow.addView(textCol)
        root.addView(infoRow)

        return VH(root, thumb, badge, avatarLetter, avatarImg, title, meta)
    }

    override fun onBindViewHolder(h: VH, pos: Int) {
        val item = items[pos]
        h.title.text = item.title
        h.meta.text = item.meta
        h.avatarLetter.text = item.channel.firstOrNull()?.uppercaseChar()?.toString() ?: "Y"
        h.badge.visibility = if (item.duration.isNotBlank()) View.VISIBLE else View.GONE
        if (item.duration.isNotBlank()) h.badge.text = item.duration
        ThumbLoader.load(item.thumbUrl, h.thumb)
        ThumbLoader.load(item.channelThumbUrl, h.avatarImg)
        h.itemView.setOnClickListener { onClick(item) }
    }

    override fun getItemCount(): Int = items.size
}

class SearchSuggestionAdapter(
    private val onSelect: (String) -> Unit,
    private val onFill: (String) -> Unit
) : RecyclerView.Adapter<SearchSuggestionAdapter.VH>() {

    private val rows = mutableListOf<SearchRow>()

    fun submit(list: List<SearchRow>) {
        rows.clear()
        rows.addAll(list)
        notifyDataSetChanged()
    }

    fun isHistoryAt(pos: Int): Boolean = pos in rows.indices && rows[pos].isHistory
    fun getItemAt(pos: Int): SearchRow? = rows.getOrNull(pos)

    fun removeAt(pos: Int) {
        if (pos in rows.indices) {
            rows.removeAt(pos)
            notifyItemRemoved(pos)
        }
    }

    private fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    class VH(root: View, val icon: ImageView, val label: TextView, val fillBtn: ImageView) : RecyclerView.ViewHolder(root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val ctx = parent.context
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0F0F0F"))
            setPadding(dp(ctx, 14), dp(ctx, 11), dp(ctx, 10), dp(ctx, 11))
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val icon = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 28), dp(ctx, 28)).apply { marginEnd = dp(ctx, 10) }
        }
        val label = TextView(ctx).apply {
            textSize = 15f
            setTextColor(Color.parseColor("#F1F1F4"))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val fillBtn = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(AppIcons.fillUpLeft(dp(ctx, 20)))
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 38), dp(ctx, 38))
        }
        row.addView(icon)
        row.addView(label)
        row.addView(fillBtn)
        return VH(row, icon, label, fillBtn)
    }

    override fun onBindViewHolder(h: VH, pos: Int) {
        val ctx = h.itemView.context
        val item = rows[pos]
        h.itemView.alpha = 1f
        h.icon.setImageDrawable(
            if (item.isHistory) AppIcons.history(dp(ctx, 20))
            else AppIcons.search(dp(ctx, 19), Color.parseColor("#A5A5B0"))
        )
        h.label.text = item.text
        h.itemView.setOnClickListener { onSelect(item.text) }
        h.fillBtn.setOnClickListener { onFill(item.text) }
    }

    override fun getItemCount(): Int = rows.size
}
