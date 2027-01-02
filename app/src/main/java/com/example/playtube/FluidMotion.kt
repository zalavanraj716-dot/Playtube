package com.example.playtube

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.util.TypedValue
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import java.util.WeakHashMap
import kotlin.math.sin
import kotlin.random.Random

// Tactile Samsung One UI / Fluid Micro-Animations for small icons & controls
object IconMicroAnim {
    fun playPausePop(v: View) {
        v.animate().cancel()
        v.scaleX = 0.80f
        v.scaleY = 0.80f
        v.rotation = -14f
        v.animate()
            .scaleX(1f)
            .scaleY(1f)
            .rotation(0f)
            .setDuration(260L)
            .setInterpolator(OvershootInterpolator(1.9f))
            .start()
    }

    fun skipNudge(v: View, isNext: Boolean) {
        val d = v.resources.displayMetrics.density
        val dir = if (isNext) 1f else -1f
        v.animate().cancel()
        v.animate()
            .translationX(dir * 8f * d)
            .scaleX(0.88f)
            .scaleY(0.88f)
            .setDuration(95L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                v.animate()
                    .translationX(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(210L)
                    .setInterpolator(OvershootInterpolator(2.0f))
                    .start()
            }
            .start()
    }

    fun spin360(v: View) {
        v.animate().cancel()
        v.rotation = 0f
        v.scaleX = 0.86f
        v.scaleY = 0.86f
        v.animate()
            .rotation(360f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(380L)
            .setInterpolator(DecelerateInterpolator(1.7f))
            .withEndAction { v.rotation = 0f }
            .start()
    }

    fun gearTurn(v: View) {
        v.animate().cancel()
        v.animate()
            .rotationBy(90f)
            .scaleX(1.12f)
            .scaleY(1.12f)
            .setDuration(140L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                v.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(170L)
                    .setInterpolator(OvershootInterpolator(1.6f))
                    .start()
            }
            .start()
    }

    fun chevronDip(v: View) {
        val d = v.resources.displayMetrics.density
        v.animate().cancel()
        v.animate()
            .translationY(5f * d)
            .scaleX(0.90f)
            .scaleY(0.90f)
            .setDuration(95L)
            .withEndAction {
                v.animate()
                    .translationY(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(190L)
                    .setInterpolator(OvershootInterpolator(1.6f))
                    .start()
            }
            .start()
    }

    fun heartPop(v: View) {
        v.animate().cancel()
        v.scaleX = 0.72f
        v.scaleY = 0.72f
        v.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(320L)
            .setInterpolator(OvershootInterpolator(2.6f))
            .start()
    }

    fun softPop(v: View) {
        v.animate().cancel()
        v.scaleX = 0.82f
        v.scaleY = 0.82f
        v.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(240L)
            .setInterpolator(OvershootInterpolator(1.9f))
            .start()
    }
}

// Race-proof App Open/Close & Panel Morph Transitions (One UI style spring physics!)
object FluidTransitions {
    private val animTokens = WeakHashMap<View, Int>()
    private val smoothSpring = android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)

    private fun nextToken(v: View): Int {
        val t = (animTokens[v] ?: 0) + 1
        animTokens[v] = t
        return t
    }

    fun borderlessBg(ctx: Context): Drawable? {
        return try {
            val tv = TypedValue()
            if (ctx.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)) {
                ctx.getDrawable(tv.resourceId)
            } else null
        } catch (_: Throwable) {
            null
        }
    }

    fun expandFromBottom(v: View) {
        if (v.visibility == View.VISIBLE && v.alpha >= 0.92f && kotlin.math.abs(v.translationY) < 2f) {
            nextToken(v)
            v.animate().cancel()
            v.translationY = 0f; v.scaleX = 1f; v.scaleY = 1f; v.alpha = 1f
            return
        }
        val token = nextToken(v)
        val d = v.resources.displayMetrics.density
        v.animate().cancel()
        v.visibility = View.VISIBLE
        v.translationY = 58f * d
        v.scaleX = 0.94f
        v.scaleY = 0.94f
        v.alpha = 0f
        v.animate()
            .translationY(0f)
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(230L)
            .setInterpolator(smoothSpring)
            .withLayer()
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (animTokens[v] == token) {
                        v.translationY = 0f; v.scaleX = 1f; v.scaleY = 1f; v.alpha = 1f
                    }
                }
            })
            .start()
    }

    fun collapseToBottom(v: View, onFinished: () -> Unit = {}) {
        if (v.visibility != View.VISIBLE) { onFinished(); return }
        val token = nextToken(v)
        v.animate().cancel()
        v.elevation = 0f
        v.setLayerType(View.LAYER_TYPE_NONE, null)
        v.animate()
            .alpha(0f)
            .setDuration(145L)
            .setInterpolator(DecelerateInterpolator(1.4f))
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (animTokens[v] == token) {
                        v.visibility = View.GONE
                        v.translationY = 0f; v.scaleX = 1f; v.scaleY = 1f; v.alpha = 1f
                        onFinished()
                    }
                }
            })
            .start()
    }
        val token = nextToken(v)
        v.animate().cancel()
        v.animate()
            .alpha(0f)
            .setDuration(175L)
            .setInterpolator(smoothSpring)
            .withLayer()
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (animTokens[v] == token) {
                        v.visibility = View.GONE
                        v.translationY = 0f; v.scaleX = 1f; v.scaleY = 1f; v.alpha = 1f
                        onFinished()
                    }
                }
            })
            .start()
    }

    fun tabReveal(v: View) {
        val token = nextToken(v)
        val d = v.resources.displayMetrics.density
        v.animate().cancel()
        v.visibility = View.VISIBLE
        v.alpha = 0.55f
        v.translationY = 10f * d
        v.scaleX = 0.985f
        v.scaleY = 0.985f
        v.animate()
            .alpha(1f)
            .translationY(0f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(165L)
            .setInterpolator(smoothSpring)
            .withLayer()
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (animTokens[v] == token) {
                        v.alpha = 1f; v.translationY = 0f; v.scaleX = 1f; v.scaleY = 1f
                    }
                }
            })
            .start()
    }

    fun searchExpandIn(v: View) {
        val token = nextToken(v)
        v.animate().cancel()
        v.visibility = View.VISIBLE
        v.post {
            v.pivotX = (v.width * 0.86f).coerceAtLeast(1f)
            v.pivotY = 0f
            v.scaleX = 0.72f
            v.scaleY = 0.86f
            v.alpha = 0f
            v.animate()
                .scaleX(1f)
                .scaleY(1f)
                .alpha(1f)
                .setDuration(210L)
                .setInterpolator(smoothSpring)
                .withLayer()
                .setListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        if (animTokens[v] == token) {
                            v.scaleX = 1f; v.scaleY = 1f; v.alpha = 1f
                        }
                    }
                })
                .start()
        }
    }

    fun popMorphIn(v: View) {
        if (v.visibility == View.VISIBLE && v.alpha >= 0.92f) {
            nextToken(v)
            v.animate().cancel()
            v.scaleX = 1f; v.scaleY = 1f; v.alpha = 1f
            return
        }
        val token = nextToken(v)
        v.animate().cancel()
        v.visibility = View.VISIBLE
        v.scaleX = 0.93f
        v.scaleY = 0.93f
        v.alpha = 0f
        v.animate()
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(195L)
            .setInterpolator(smoothSpring)
            .withLayer()
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (animTokens[v] == token) {
                        v.scaleX = 1f; v.scaleY = 1f; v.alpha = 1f
                    }
                }
            })
            .start()
    }
}

// Samsung Music Style Floating Mini-Hearts Burst Overlay (zero-GC heart path reuse!)
class FloatingHeartsOverlay(ctx: Context) : View(ctx) {
    private data class HeartParticle(
        val startX: Float,
        val startY: Float,
        val startMs: Long,
        val durationMs: Float,
        val risePx: Float,
        val swayAmpPx: Float,
        val swayFreq: Float,
        val baseSize: Float,
        val driftX: Float,
        val color: Int
    )

    private val density = ctx.resources.displayMetrics.density
    private val particles = mutableListOf<HeartParticle>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val heartPath = Path()

    init {
        isClickable = false
        isFocusable = false
    }

    fun burstFromView(anchor: View, container: View) {
        val aLoc = IntArray(2)
        val cLoc = IntArray(2)
        anchor.getLocationInWindow(aLoc)
        container.getLocationInWindow(cLoc)
        val cx = (aLoc[0] - cLoc[0]) + anchor.width / 2f
        val cy = (aLoc[1] - cLoc[1]) + anchor.height / 2f
        burstAt(cx, cy)
    }

    fun burstAt(cx: Float, cy: Float) {
        val now = SystemClock.uptimeMillis()
        val colors = intArrayOf(
            Color.parseColor("#FFFFFFFF"),
            Color.parseColor("#FFFF6B8B"),
            Color.parseColor("#FFFFB3C6"),
            Color.parseColor("#FFFF3B5C")
        )
        for (i in 0 until 8) {
            particles.add(
                HeartParticle(
                    startX = cx + (Random.nextFloat() - 0.5f) * 18f * density,
                    startY = cy - (Random.nextFloat() * 6f * density),
                    startMs = now + i * 55L,
                    durationMs = 950f + Random.nextFloat() * 420f,
                    risePx = (82f + Random.nextFloat() * 72f) * density,
                    swayAmpPx = (10f + Random.nextFloat() * 14f) * density,
                    swayFreq = 3.2f + Random.nextFloat() * 2.4f,
                    baseSize = (9f + Random.nextFloat() * 8.5f) * density,
                    driftX = (Random.nextFloat() - 0.5f) * 34f * density,
                    color = colors[i % colors.size]
                )
            )
        }
        if (visibility == VISIBLE) postInvalidateOnAnimation()
    }

    private fun drawHeart(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        val hs = s * 0.5f
        heartPath.reset()
        heartPath.moveTo(cx, cy + hs * 0.72f)
        heartPath.cubicTo(cx - hs * 0.95f, cy + hs * 0.10f, cx - hs * 1.05f, cy - hs * 0.65f, cx - hs * 0.45f, cy - hs * 0.82f)
        heartPath.cubicTo(cx - hs * 0.14f, cy - hs * 0.90f, cx, cy - hs * 0.58f, cx, cy - hs * 0.40f)
        heartPath.cubicTo(cx, cy - hs * 0.58f, cx + hs * 0.14f, cy - hs * 0.90f, cx + hs * 0.45f, cy - hs * 0.82f)
        heartPath.cubicTo(cx + hs * 1.05f, cy - hs * 0.65f, cx + hs * 0.95f, cy + hs * 0.10f, cx, cy + hs * 0.72f)
        heartPath.close()
        canvas.drawPath(heartPath, paint)
    }

    override fun onDraw(canvas: Canvas) {
        if (particles.isEmpty()) return
        val now = SystemClock.uptimeMillis()
        val it = particles.iterator()
        while (it.hasNext()) {
            val pt = it.next()
            val elapsed = now - pt.startMs
            if (elapsed < 0L) continue
            val t = elapsed / pt.durationMs
            if (t >= 1f) {
                it.remove()
                continue
            }
            val ease = 1f - (1f - t) * (1f - t)
            val x = pt.startX + pt.driftX * ease + sin((t * pt.swayFreq).toDouble()).toFloat() * pt.swayAmpPx
            val y = pt.startY - pt.risePx * ease
            val scale = if (t < 0.22f) (t / 0.22f) else (1f - (t - 0.22f) * 0.25f)
            val alpha = when {
                t < 0.15f -> (t / 0.15f * 230f).toInt()
                t > 0.62f -> ((1f - (t - 0.62f) / 0.38f) * 230f).toInt()
                else -> 230
            }.coerceIn(0, 255)
            paint.color = pt.color
            paint.alpha = alpha
            drawHeart(canvas, x, y, pt.baseSize * scale)
        }
        if (particles.isNotEmpty() && visibility == VISIBLE) {
            postInvalidateOnAnimation()
        }
    }
}
