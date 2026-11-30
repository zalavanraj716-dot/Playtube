package com.example.playtube

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import java.net.URL
import java.util.concurrent.Executors

class MediaAdapter(
    private val context: Context,
    private val onPlayClick: (item: PlayItem, index: Int, audioOnly: Boolean) -> Unit
) : RecyclerView.Adapter<MediaAdapter.Holder>() {

    private val items = mutableListOf<PlayItem>()
    private val thumbExecutor = Executors.newFixedThreadPool(3)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val cache = object : LruCache<String, Bitmap>(40) {}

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
        holder.tvSubtitle.text = item.subtitle
        holder.tvDuration.text = item.durationText
        holder.tvDuration.visibility = if (item.durationText.isEmpty()) View.GONE else View.VISIBLE

        holder.ivThumb.tag = item.id
        holder.ivThumb.setImageResource(if (item.isSong) R.drawable.ic_music else R.drawable.ic_video)

        val thumbKey = item.thumbnailUrl
        if (thumbKey != null) {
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
        holder.btnPlayAudio.setOnClickListener {
            onPlayClick(item, holder.bindingAdapterPosition, true)
        }
    }

    private fun loadBitmap(source: String, isOnline: Boolean): Bitmap? {
        return try {
            if (isOnline) {
                URL(source).openStream().use { BitmapFactory.decodeStream(it) }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.contentResolver.loadThumbnail(Uri.parse(source), Size(240, 140), null)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val ivThumb: ImageView = view.findViewById(R.id.ivThumb)
        val tvDuration: TextView = view.findViewById(R.id.tvDuration)
        val tvTitle: TextView = view.findViewById(R.id.tvTitle)
        val tvSubtitle: TextView = view.findViewById(R.id.tvSubtitle)
        val btnPlayAudio: ImageButton = view.findViewById(R.id.btnPlayAudio)
    }
}
