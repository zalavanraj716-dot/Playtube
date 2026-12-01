package com.example.playtube

import android.annotation.SuppressLint
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs

object WatchGestureHelper {

    @SuppressLint("ClickableViewAccessibility")
    fun attachVideoBoxGestures(
        videoBox: View,
        watchSheet: View,
        isFullscreenProvider: () -> Boolean,
        onSingleTap: () -> Unit,
        onSwipeDownMinimize: () -> Unit,
        onDoubleTapLeft: () -> Unit = {},
        onDoubleTapRight: () -> Unit = {}
    ) {
        val touchSlop = ViewConfiguration.get(videoBox.context).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var swipingDown = false

        val gestureDetector = GestureDetector(
            videoBox.context,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                    if (!swipingDown) onSingleTap()
                    return true
                }

                override fun onDoubleTap(e: MotionEvent): Boolean {
                    if (e.x < videoBox.width / 2f) {
                        onDoubleTapLeft()
                    } else {
                        onDoubleTapRight()
                    }
                    return true
                }
            }
        )

        videoBox.setOnTouchListener { _, event ->
            gestureDetector.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    swipingDown = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!isFullscreenProvider() && dy > touchSlop * 2 && abs(dy) > abs(dx) * 1.2f) {
                        swipingDown = true
                        val clampedDy = dy.coerceAtLeast(0f)
                        val progress = (clampedDy / 500f).coerceIn(0f, 1f)
                        watchSheet.translationY = clampedDy * 0.45f
                        watchSheet.alpha = 1f - (progress * 0.35f)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val dy = event.rawY - downY
                    watchSheet.animate().translationY(0f).alpha(1f).setDuration(150).start()
                    if (swipingDown && dy > 130f) {
                        onSwipeDownMinimize()
                    }
                    swipingDown = false
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    watchSheet.animate().translationY(0f).alpha(1f).setDuration(150).start()
                    swipingDown = false
                    true
                }
                else -> false
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    fun makeDraggablePopup(
        pipCard: View,
        parentContainer: View,
        onTapExpand: () -> Unit
    ) {
        val touchSlop = ViewConfiguration.get(pipCard.context).scaledTouchSlop
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0f
        var startY = 0f
        var moved = false

        pipCard.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = view.x
                    startY = view.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                        moved = true
                    }
                    if (moved) {
                        val maxX = (parentContainer.width - view.width).toFloat().coerceAtLeast(0f)
                        val maxY = (parentContainer.height - view.height).toFloat().coerceAtLeast(0f)
                        view.x = (startX + dx).coerceIn(0f, maxX)
                        view.y = (startY + dy).coerceIn(0f, maxY)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        onTapExpand()
                    }
                    true
                }
                else -> false
            }
        }
    }
}
