package com.futo.music.ui.views.collections

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.SeekBar
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.futo.music.R
import kotlin.math.abs
import kotlin.math.roundToInt

class CollectionFastScroller(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 16 * resources.displayMetrics.scaledDensity
    }
    private val bounds = Rect()
    private val bubble = RectF()
    private val recyclerLocation = IntArray(2)
    private val ownLocation = IntArray(2)
    private var recycler: RecyclerView? = null
    private var labelAt: (Int) -> String = { "" }
    private var dragging = false
    private var trackingTouch = false
    private var touchStartX = 0f
    private var touchStartY = 0f
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val touchWidth = 36 * density
    private var progress = 0f
    private var label = ""
    private var trackTop = 0f
    private var trackBottom = 0f
    private var grabOffset = 0f
    private val fade = Runnable {
        if (!dragging && !isAccessibilityFocused) animate().alpha(0f).setDuration(250).start()
    }
    private val scrollListener = object : RecyclerView.OnScrollListener() {
        override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) { refresh() }
        override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
            if (newState != RecyclerView.SCROLL_STATE_IDLE) reveal()
        }
    }
    private val layoutListener = OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> refresh() }
    private val touchListener = object : RecyclerView.OnItemTouchListener {
        override fun onInterceptTouchEvent(rv: RecyclerView, event: MotionEvent): Boolean {
            handleTouch(rv, event)
            return dragging
        }

        override fun onTouchEvent(rv: RecyclerView, event: MotionEvent) {
            handleTouch(rv, event)
        }

        override fun onRequestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
            if (disallowIntercept && !dragging) endDrag()
        }
    }

    init {
        alpha = 0f
        isEnabled = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        contentDescription = context.getString(R.string.collection_fast_scroll)
    }

    fun attach(recyclerView: RecyclerView, labelProvider: (Int) -> String) {
        endDrag()
        recycler?.removeOnItemTouchListener(touchListener)
        recycler?.removeOnScrollListener(scrollListener)
        recycler?.removeOnLayoutChangeListener(layoutListener)
        recycler = recyclerView
        labelAt = labelProvider
        recyclerView.addOnItemTouchListener(touchListener)
        recyclerView.addOnScrollListener(scrollListener)
        recyclerView.addOnLayoutChangeListener(layoutListener)
    }

    fun reset() {
        endDrag()
        post { refresh() }
    }

    fun refresh() {
        val list = recycler ?: return
        val metrics = metrics()
        val enabled = list.isShown && metrics != null && metrics.maxOffset > 0 &&
            (list.canScrollVertically(-1) || list.canScrollVertically(1))
        isEnabled = enabled
        isFocusable = enabled
        importantForAccessibility = if (enabled) IMPORTANT_FOR_ACCESSIBILITY_YES else IMPORTANT_FOR_ACCESSIBILITY_NO
        if (!enabled) {
            endDrag()
            animate().cancel()
            alpha = 0f
            return
        }
        list.getLocationInWindow(recyclerLocation)
        getLocationInWindow(ownLocation)
        trackTop = (recyclerLocation[1] - ownLocation[1] + list.paddingTop) + 8 * density
        trackBottom = (recyclerLocation[1] - ownLocation[1] + list.height - list.paddingBottom) - 8 * density
        if (!dragging) progress = when {
            !list.canScrollVertically(-1) -> 0f
            !list.canScrollVertically(1) -> 1f
            else -> (metrics!!.offset / metrics.maxOffset).coerceIn(0f, 1f)
        }
        label = labelAt(metrics!!.firstPosition)
        contentDescription = context.getString(R.string.collection_fast_scroll_position, label)
        reveal()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!isEnabled || trackBottom <= trackTop) return
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val centerX = if (rtl) 6 * density else width - 6 * density
        val centerY = thumbCenter()
        paint.color = if (dragging) Color.LTGRAY else 0x99ACACAC.toInt()
        canvas.drawRoundRect(centerX - 3 * density, centerY - 24 * density,
            centerX + 3 * density, centerY + 24 * density, 3 * density, 3 * density, paint)
        if (!dragging) return
        val labelInset = 64 * density
        val maxWidth = (width - labelInset - 24 * density).coerceAtLeast(0f)
        val text = android.text.TextUtils.ellipsize(label, android.text.TextPaint(textPaint),
            (maxWidth - 24 * density).coerceAtLeast(0f), android.text.TextUtils.TruncateAt.END).toString()
        val bubbleWidth = (textPaint.measureText(text) + 24 * density).coerceAtLeast(48 * density).coerceAtMost(maxWidth)
        val bubbleHeight = (textPaint.fontSpacing + 20 * density).coerceAtLeast(48 * density)
        val left = if (rtl) labelInset else width - labelInset - bubbleWidth
        val top = (centerY - bubbleHeight / 2).coerceIn(0f, (height - bubbleHeight).coerceAtLeast(0f))
        bubble.set(left, top, left + bubbleWidth, top + bubbleHeight)
        paint.color = 0xF2333333.toInt()
        canvas.drawRoundRect(bubble, 12 * density, 12 * density, paint)
        canvas.drawText(text, bubble.centerX() - textPaint.measureText(text) / 2,
            bubble.centerY() - (textPaint.ascent() + textPaint.descent()) / 2, textPaint)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = SeekBar::class.java.name
        if (!isEnabled) return
        val edgeWidth = touchWidth.roundToInt()
        val edgeLeft = if (layoutDirection == LAYOUT_DIRECTION_RTL) 0 else width - edgeWidth
        getLocationOnScreen(ownLocation)
        info.setBoundsInScreen(Rect(ownLocation[0] + edgeLeft, ownLocation[1] + trackTop.roundToInt(),
            ownLocation[0] + edgeLeft + edgeWidth, ownLocation[1] + trackBottom.roundToInt()))
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_FLOAT, 0f, 1f, progress)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        if (!isEnabled) return super.performAccessibilityAction(action, arguments)
        val target = when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> progress + .1f
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> progress - .1f
            android.R.id.accessibilityActionSetProgress -> arguments?.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE) ?: return false
            else -> return super.performAccessibilityAction(action, arguments)
        }
        seek(target)
        return true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        recycler?.removeOnItemTouchListener(touchListener)
        recycler?.addOnItemTouchListener(touchListener)
    }

    override fun onDetachedFromWindow() {
        recycler?.removeOnItemTouchListener(touchListener)
        endDrag()
        removeCallbacks(fade)
        animate().cancel()
        super.onDetachedFromWindow()
    }

    private fun handleTouch(list: RecyclerView, event: MotionEvent) {
        if (!isEnabled) return
        list.getLocationInWindow(recyclerLocation)
        getLocationInWindow(ownLocation)
        val x = event.x + recyclerLocation[0] - ownLocation[0]
        val y = event.y + recyclerLocation[1] - ownLocation[1]
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                endDrag()
                val atEdge = if (layoutDirection == LAYOUT_DIRECTION_RTL) x <= touchWidth else x >= width - touchWidth
                if (!atEdge || y < trackTop || y > trackBottom) return
                trackingTouch = true
                touchStartX = x
                touchStartY = y
                grabOffset = if (abs(y - thumbCenter()) <= 24 * density) y - thumbCenter() else 0f
            }
            MotionEvent.ACTION_MOVE -> {
                if (!trackingTouch) return
                if (!dragging) {
                    val dx = abs(x - touchStartX)
                    val dy = abs(y - touchStartY)
                    if (dx > touchSlop && dx >= dy) {
                        endDrag()
                        return
                    }
                    if (dy <= touchSlop || dy <= dx * 1.5f) return
                    recycler?.stopScroll()
                    dragging = true
                    parent.requestDisallowInterceptTouchEvent(true)
                }
                dragTo(y)
            }
            MotionEvent.ACTION_UP -> {
                val wasDragging = dragging
                endDrag()
                if (wasDragging) performClick()
            }
            MotionEvent.ACTION_POINTER_DOWN -> endDrag()
            MotionEvent.ACTION_CANCEL -> endDrag()
        }
    }

    private fun thumbCenter(): Float = trackTop + 24 * density + progress * (trackBottom - trackTop - 48 * density).coerceAtLeast(0f)

    private fun dragTo(y: Float) {
        val travel = trackBottom - trackTop - 48 * density
        if (travel <= 0) return
        seek((y - grabOffset - trackTop - 24 * density) / travel)
    }

    private fun seek(fraction: Float) {
        val list = recycler ?: return
        val layout = list.layoutManager as? GridLayoutManager ?: return
        val metrics = metrics() ?: return
        progress = fraction.coerceIn(0f, 1f)
        val offset = progress * metrics.maxOffset
        val row = (offset / metrics.rowHeight).toInt()
        val position = (row * layout.spanCount).coerceIn(0, layout.itemCount - 1)
        if (progress == 1f) layout.scrollToPositionWithOffset(layout.itemCount - 1, 0)
        else layout.scrollToPositionWithOffset(position, -(offset - row * metrics.rowHeight).roundToInt())
        label = labelAt(position)
        reveal()
    }

    private fun endDrag() {
        trackingTouch = false
        if (dragging) {
            dragging = false
            parent?.requestDisallowInterceptTouchEvent(false)
            invalidate()
        }
        removeCallbacks(fade)
        if (isAttachedToWindow) postDelayed(fade, 1400)
    }

    private fun reveal() {
        if (!isEnabled) return
        removeCallbacks(fade)
        animate().cancel()
        alpha = 1f
        invalidate()
        if (!dragging) postDelayed(fade, 1400)
    }

    // Estimate from a visible row so jumps do not bind every skipped item in a large library.
    private fun metrics(): ScrollMetrics? {
        val list = recycler ?: return null
        val layout = list.layoutManager as? GridLayoutManager ?: return null
        val first = layout.findFirstVisibleItemPosition()
        val child = layout.findViewByPosition(first) ?: return null
        layout.getDecoratedBoundsWithMargins(child, bounds)
        val rowHeight = bounds.height().toFloat()
        if (rowHeight <= 0 || layout.itemCount == 0) return null
        val rows = (layout.itemCount + layout.spanCount - 1) / layout.spanCount
        val maxOffset = (rows * rowHeight - (list.height - list.paddingTop - list.paddingBottom)).coerceAtLeast(0f)
        val offset = (first / layout.spanCount) * rowHeight + list.paddingTop - bounds.top
        return ScrollMetrics(first, rowHeight, maxOffset, offset)
    }

    private data class ScrollMetrics(val firstPosition: Int, val rowHeight: Float, val maxOffset: Float, val offset: Float)
}
