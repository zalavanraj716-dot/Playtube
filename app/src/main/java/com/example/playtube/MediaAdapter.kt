package com.example.playtube

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.util.Size
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.PopupMenu
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.abs

class MediaAdapter(
    private val context: Context,
    private val onPlayClick: (item: PlayItem, index: Int, audioOnly: Boolean) -> Unit
) : RecyclerView.Adapter<MediaAdapter.Holder>() {

    private val items = mutableListOf<PlayItem>()
    private val thumbExecutor = Executors.newFixedThreadPool(4)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val cache = object : LruCache<String, Bitmap>(40) {}
    private val avatarColors = intArrayOf(
        Color.parseColor("#E53935"),
        Color.parseColor("#1E88E5"),
        Color.parseColor("#43A047"),
        Color.parseColor("#FB8C00"),
        Color.parseColor("#8E24AA"),
        Color.parseColor("#00897B")
    )

    fun submitList(newItems: List<PlayItem>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_media, parent, false)
        return Holder(v)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        holder.tvTitle.text = item.title

        val metaParts = listOf(item.subtitle, item.viewsText, item.uploadedText)
            .filter { it.isNotBlank() }
        holder.tvMeta.text = metaParts.joinToString("  •  ")

        holder.tvDuration.text = item.durationText
        holder.tvDuration.visibility = if (item.durationText.isEmpty()) View.GONE else View.VISIBLE

        val firstChar = item.subtitle.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "P"
        holder.tvAvatar.text = firstChar
        val colorIdx = abs(item.subtitle.hashCode()) % avatarColors.size
        holder.tvAvatar.backgroundTintList = ColorStateList.valueOf(avatarColors[colorIdx])

        holder.thumbContainer.visibility = if (item.isSong) View.GONE else View.VISIBLE
        holder.ivThumb.tag = item.id
        holder.ivThumb.setImageResource(R.drawable.ic_video)

        val thumbKey = item.thumbnailUrl
        if (!item.isSong && thumbKey != null) {
            val cached = cache.get(thumbKey)
            if (cached != null) {
                holder.ivThumb.setImageBitmap(cached)
            } else {
                thumbExecutor.execute {
                    val bmp = loadBitmap(thumbKey, item.isOnline)
                    if (bmp != null) {
                        cache.put(thumbKey, bmp)
                        mainHandler.post {
                            if (holder.ivThumb.tag == item.id) {
                                holder.ivThumb.setImageBitmap(bmp)
                            }
                        }
                    }
                }
            }
        }

        holder.itemView.setOnClickListener {
            onPlayClick(item, holder.bindingAdapterPosition, item.isSong)
        }

        holder.btnMore.setOnClickListener { view ->
            val popup = PopupMenu(context, view)
            popup.menu.add(0, 1, 0, "Play Video")
            popup.menu.add(0, 2, 1, "Background Audio ma vagado")
            popup.setOnMenuItemClickListener { menuItem ->
                when (menuItem.itemId) {
                    1 -> onPlayClick(item, holder.bindingAdapterPosition, false)
                    2 -> onPlayClick(item, holder.bindingAdapterPosition, true)
                }
                true
            }
            popup.show()
        }
    }

    private fun loadBitmap(source: String, isOnline: Boolean): Bitmap? {
        return try {
            if (isOnline) {
                URL(source).openStream().use { BitmapFactory.decodeStream(it) }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.contentResolver.loadThumbnail(Uri.parse(source), Size(640, 360), null)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val thumbContainer: View = view.findViewById(R.id.thumbContainer)
        val ivThumb: ImageView = view.findViewById(R.id.ivThumb)
        val tvDuration: TextView = view.findViewById(R.id.tvDuration)
        val tvAvatar: TextView = view.findViewById(R.id.tvAvatar)
        val tvTitle: TextView = view.findViewById(R.id.tvTitle)
        val tvMeta: TextView = view.findViewById(R.id.tvMeta)
        val btnMore: ImageButton = view.findViewById(R.id.btnMore)
    }
}
