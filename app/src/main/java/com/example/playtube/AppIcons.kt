package com.example.playtube

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

object AppIcons {

    private fun vector(sizePx: Int, drawBlock: (Canvas, Float) -> Unit): Drawable {
        return object : Drawable() {
            override fun getIntrinsicWidth(): Int = sizePx
            override fun getIntrinsicHeight(): Int = sizePx
            override fun draw(canvas: Canvas) {
                val b = bounds
                val w = b.width().toFloat()
                val h = b.height().toFloat()
                if (w <= 0f || h <= 0f) return
                val side = min(w, h)
                val s = side / 24f
                canvas.save()
                canvas.translate(b.left + (w - side) / 2f, b.top + (h - side) / 2f)
                drawBlock(canvas, s)
                canvas.restore()
            }
            override fun setAlpha(alpha: Int) {}
            override fun setColorFilter(colorFilter: ColorFilter?) {}
            @Deprecated("Deprecated in Java")
            override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
        }
    }

    private fun strokePaint(color: Int, width: Float): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = width
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private fun fillPaint(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.FILL
    }

    fun logo(sizePx: Int): Drawable = vector(sizePx) { c, s ->
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 24f * s, 24f * s, Color.parseColor("#E4F1FF"), Color.parseColor("#FEE8F4"), Shader.TileMode.CLAMP)
        }
        c.drawRoundRect(RectF(1f * s, 1f * s, 23f * s, 23f * s), 6.5f * s, 6.5f * s, bg)
        val triPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(8f * s, 6f * s, 18f * s, 18f * s, Color.parseColor("#FF5274"), Color.parseColor("#D1002E"), Shader.TileMode.CLAMP)
        }
        val tri = Path().apply {
            moveTo(9.0f * s, 6.8f * s)
            lineTo(17.4f * s, 12.0f * s)
            lineTo(9.0f * s, 17.2f * s)
            close()
        }
        c.drawPath(tri, triPaint)
    }

    fun search(sizePx: Int, color: Int = Color.WHITE): Drawable = vector(sizePx) { c, s ->
        val p = strokePaint(color, 2.1f * s)
        c.drawCircle(10.5f * s, 10.5f * s, 6.2f * s, p)
        c.drawLine(15.2f * s, 15.2f * s, 20.5f * s, 20.5f * s, p)
    }

    fun home(sizePx: Int, filled: Boolean, color: Int = Color.WHITE): Drawable = vector(sizePx) { c, s ->
        val path = Path().apply {
            moveTo(12f * s, 3.2f * s)
            lineTo(3.5f * s, 10.4f * s)
            lineTo(5.2f * s, 10.4f * s)
            lineTo(5.2f * s, 20.2f * s)
            lineTo(9.8f * s, 20.2f * s)
            lineTo(9.8f * s, 14.3f * s)
            lineTo(14.2f * s, 14.3f * s)
            lineTo(14.2f * s, 20.2f * s)
            lineTo(18.8f * s, 20.2f * s)
            lineTo(18.8f * s, 10.4f * s)
            lineTo(20.5f * s, 10.4f * s)
            close()
        }
        if (filled) c.drawPath(path, fillPaint(color))
        else c.drawPath(path, strokePaint(color, 1.85f * s))
    }

    fun shorts(sizePx: Int, filled: Boolean, color: Int = Color.WHITE): Drawable = vector(sizePx) { c, s ->
        val outer = Path().apply {
            moveTo(17.77f * s, 10.32f * s)
            lineTo(16.57f * s, 9.82f * s)
            lineTo(18.0f * s, 9.06f * s)
            cubicTo(19.84f * s, 8.10f * s, 20.53f * s, 5.83f * s, 19.56f * s, 4.00f * s)
            cubicTo(18.59f * s, 2.17f * s, 16.32f * s, 1.47f * s, 14.49f * s, 2.44f * s)
            lineTo(6.00f * s, 6.94f * s)
            cubicTo(4.71f * s, 7.62f * s, 3.93f * s, 8.98f * s, 4.00f * s, 10.43f * s)
            cubicTo(4.07f * s, 11.85f * s, 4.93f * s, 13.10f * s, 6.22f * s, 13.68f * s)
            lineTo(7.42f * s, 14.18f * s)
            lineTo(6.00f * s, 14.93f * s)
            cubicTo(4.17f * s, 15.90f * s, 3.47f * s, 18.17f * s, 4.44f * s, 20.00f * s)
            cubicTo(5.41f * s, 21.83f * s, 7.68f * s, 22.53f * s, 9.51f * s, 21.56f * s)
            lineTo(18.01f * s, 17.06f * s)
            cubicTo(19.30f * s, 16.38f * s, 20.07f * s, 15.02f * s, 20.00f * s, 13.57f * s)
            cubicTo(19.93f * s, 12.15f * s, 19.06f * s, 10.89f * s, 17.77f * s, 10.32f * s)
            close()
        }
        val play = Path().apply {
            moveTo(10.0f * s, 9.35f * s)
            lineTo(15.2f * s, 12.0f * s)
            lineTo(10.0f * s, 14.65f * s)
            close()
        }
        if (filled) {
            val gp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(4f * s, 2f * s, 20f * s, 22f * s, Color.parseColor("#FF3B5C"), Color.parseColor("#FF0022"), Shader.TileMode.CLAMP)
            }
            c.drawPath(outer, gp)
            c.drawPath(play, fillPaint(Color.WHITE))
        } else {
            c.drawPath(outer, strokePaint(color, 1.75f * s))
            c.drawPath(play, fillPaint(color))
        }
    }

    fun back(sizePx: Int, color: Int = Color.WHITE): Drawable = vector(sizePx) { c, s ->
        val p = strokePaint(color, 2.2f * s)
        c.drawLine(19f * s, 12f * s, 5.5f * s, 12f * s, p)
        val head = Path().apply {
            moveTo(11.5f * s, 6f * s)
            lineTo(5.5f * s, 12f * s)
            lineTo(11.5f * s, 18f * s)
        }
        c.drawPath(head, p)
    }

    fun close(sizePx: Int, color: Int = Color.WHITE): Drawable = vector(sizePx) { c, s ->
        val p = strokePaint(color, 2.2f * s)
        c.drawLine(6.5f * s, 6.5f * s, 17.5f * s, 17.5f * s, p)
        c.drawLine(17.5f * s, 6.5f * s, 6.5f * s, 17.5f * s, p)
    }

    fun history(sizePx: Int, color: Int = Color.parseColor("#B0B0B8")): Drawable = vector(sizePx) { c, s ->
        val p = strokePaint(color, 1.9f * s)
        c.drawArc(RectF(4.2f * s, 4.2f * s, 19.8f * s, 19.8f * s), -145f, 305f, false, p)
        val tip = Path().apply {
            moveTo(4.2f * s, 4.8f * s)
            lineTo(4.5f * s, 9.2f * s)
            lineTo(8.8f * s, 8.6f * s)
        }
        c.drawPath(tip, p)
        c.drawLine(12f * s, 8f * s, 12f * s, 12.2f * s, p)
        c.drawLine(12f * s, 12.2f * s, 15.2f * s, 14f * s, p)
    }

    fun fillUpLeft(sizePx: Int, color: Int = Color.parseColor("#888892")): Drawable = vector(sizePx) { c, s ->
        val p = strokePaint(color, 1.9f * s)
        c.drawLine(17f * s, 17f * s, 7.2f * s, 7.2f * s, p)
        val head = Path().apply {
            moveTo(7.2f * s, 14f * s)
            lineTo(7.2f * s, 7.2f * s)
            lineTo(14f * s, 7.2f * s)
        }
        c.drawPath(head, p)
    }

    fun play(sizePx: Int, color: Int = Color.WHITE): Drawable = vector(sizePx) { c, s ->
        val path = Path().apply {
            moveTo(8f * s, 5.5f * s)
            lineTo(19f * s, 12f * s)
            lineTo(8f * s, 18.5f * s)
            close()
        }
        c.drawPath(path, fillPaint(color))
    }

    fun pause(sizePx: Int, color: Int = Color.WHITE): Drawable = vector(sizePx) { c, s ->
        val p = fillPaint(color)
        c.drawRoundRect(RectF(6.5f * s, 5.5f * s, 10.2f * s, 18.5f * s), 1.4f * s, 1.4f * s, p)
        c.drawRoundRect(RectF(13.8f * s, 5.5f * s, 17.5f * s, 18.5f * s), 1.4f * s, 1.4f * s, p)
    }

    fun trash(sizePx: Int, color: Int = Color.WHITE): Drawable = vector(sizePx) { c, s ->
        val p = strokePaint(color, 1.95f * s)
        c.drawLine(4.5f * s, 7f * s, 19.5f * s, 7f * s, p)
        c.drawRoundRect(RectF(9.2f * s, 4f * s, 14.8f * s, 7f * s), 1f * s, 1f * s, p)
        val body = Path().apply {
            moveTo(6.5f * s, 7f * s)
            lineTo(7.6f * s, 19.5f * s)
            lineTo(16.4f * s, 19.5f * s)
            lineTo(17.5f * s, 7f * s)
        }
        c.drawPath(body, p)
        c.drawLine(10.2f * s, 10.5f * s, 10.6f * s, 16.5f * s, p)
        c.drawLine(13.8f * s, 10.5f * s, 13.4f * s, 16.5f * s, p)
    }

    fun settings(sizePx: Int, color: Int = Color.WHITE): Drawable = vector(sizePx) { c, s ->
        val p = strokePaint(color, 1.9f * s)
        c.drawCircle(12f * s, 12f * s, 3.2f * s, p)
        c.drawCircle(12f * s, 12f * s, 6.8f * s, p)
        for (i in 0 until 8) {
            val a = i * (PI / 4.0)
            c.drawLine(
                (12.0 + cos(a) * 6.9).toFloat() * s,
                (12.0 + sin(a) * 6.9).toFloat() * s,
                (12.0 + cos(a) * 9.6).toFloat() * s,
                (12.0 + sin(a) * 9.6).toFloat() * s,
                p
            )
        }
    }

    fun sun(sizePx: Int, color: Int = Color.WHITE): Drawable = vector(sizePx) { c, s ->
        val p = strokePaint(color, 1.9f * s)
        c.drawCircle(12f * s, 12f * s, 4.2f * s, p)
        for (i in 0 until 8) {
            val a = i * (PI / 4.0)
            c.drawLine(
                (12.0 + cos(a) * 6.8).toFloat() * s, (12.0 + sin(a) * 6.8).toFloat() * s,
                (12.0 + cos(a) * 9.5).toFloat() * s, (12.0 + sin(a) * 9.5).toFloat() * s, p
            )
        }
    }

    fun moon(sizePx: Int, color: Int = Color.WHITE): Drawable = vector(sizePx) { c, s ->
        val path = Path().apply {
            moveTo(19.2f * s, 14.2f * s)
            cubicTo(17.8f * s, 18.2f * s, 13.4f * s, 20.5f * s, 9.2f * s, 19.0f * s)
            cubicTo(5.0f * s, 17.5f * s, 3.0f * s, 13.0f * s, 4.6f * s, 8.8f * s)
            cubicTo(5.8f * s, 5.7f * s, 8.8f * s, 3.9f * s, 12.1f * s, 4.1f * s)
            cubicTo(10.0f * s, 6.4f * s, 9.9f * s, 10.0f * s, 12.0f * s, 12.3f * s)
            cubicTo(14.0f * s, 14.5f * s, 16.9f * s, 15.0f * s, 19.2f * s, 14.2f * s)
            close()
        }
        c.drawPath(path, strokePaint(color, 1.9f * s))
    }

    fun autoTheme(sizePx: Int, color: Int = Color.WHITE): Drawable = vector(sizePx) { c, s ->
        val p = strokePaint(color, 1.9f * s)
        c.drawCircle(12f * s, 12f * s, 7.6f * s, p)
        c.drawArc(RectF(4.4f * s, 4.4f * s, 19.6f * s, 19.6f * s), -90f, 180f, true, fillPaint(color))
    }

    fun chevronDown(sizePx: Int, color: Int = Color.WHITE): Drawable = vector(sizePx) { c, s ->
        val p = strokePaint(color, 2.2f * s)
        val path = Path().apply {
            moveTo(6f * s, 9.2f * s)
            lineTo(12f * s, 15.2f * s)
            lineTo(18f * s, 9.2f * s)
        }
        c.drawPath(path, p)
    }

    fun share(sizePx: Int, color: Int = Color.WHITE): Drawable = vector(sizePx) { c, s ->
        val p = strokePaint(color, 1.9f * s)
        c.drawCircle(17.5f * s, 5.8f * s, 2.5f * s, p)
        c.drawCircle(6.5f * s, 12f * s, 2.5f * s, p)
        c.drawCircle(17.5f * s, 18.2f * s, 2.5f * s, p)
        c.drawLine(8.8f * s, 10.7f * s, 15.2f * s, 7.1f * s, p)
        c.drawLine(8.8f * s, 13.3f * s, 15.2f * s, 16.9f * s, p)
    }

    fun moreVert(sizePx: Int, color: Int = Color.WHITE): Drawable = vector(sizePx) { c, s ->
        val p = fillPaint(color)
        c.drawCircle(12f * s, 6f * s, 1.8f * s, p)
        c.drawCircle(12f * s, 12f * s, 1.8f * s, p)
        c.drawCircle(12f * s, 18f * s, 1.8f * s, p)
    }

    fun queueList(sizePx: Int, color: Int = Color.WHITE): Drawable = vector(sizePx) { c, s ->
        val p = strokePaint(color, 1.9f * s)
        c.drawLine(4f * s, 6.5f * s, 16f * s, 6.5f * s, p)
        c.drawLine(4f * s, 11.5f * s, 16f * s, 11.5f * s, p)
        c.drawLine(4f * s, 16.5f * s, 11.5f * s, 16.5f * s, p)
        val tri = Path().apply {
            moveTo(15f * s, 14f * s)
            lineTo(20f * s, 16.8f * s)
            lineTo(15f * s, 19.6f * s)
            close()
        }
        c.drawPath(tri, fillPaint(color))
    }
}