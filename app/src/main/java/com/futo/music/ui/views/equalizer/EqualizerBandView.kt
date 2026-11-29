package com.futo.music.ui.views.equalizer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.SeekBar
import androidx.core.view.ViewCompat
import com.futo.music.R
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

class EqualizerBandView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bounds = RectF()
    private val density = resources.displayMetrics.density
    private val textScale = resources.configuration.fontScale.coerceAtLeast(1f)
    private var minimum = -1500
    private var maximum = 1500
    private var level = 0
    private var frequencyLabel = ""
    private var dragging = false
    private var adjusting = false
    private var downX = 0f
    private var downY = 0f
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val accentColor = context.getColor(R.color.equalizer_accent)
    private val inactiveColor = context.getColor(R.color.equalizer_inactive_bar)
    private val secondaryColor = context.getColor(R.color.equalizer_secondary)
    private val textColor = context.getColor(R.color.white)

    var onLevelChanged: ((Int) -> Unit)? = null
    var isCompact: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    private val trackTop get() = (if (isCompact) 26f else 36f) * density * textScale
    private val trackBottom get() = height - (if (isCompact) 24f else 36f) * density * textScale

    init {
        isFocusable = true
        isClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    fun bind(frequency: Int, value: Int, min: Int, max: Int, enabled: Boolean) {
        minimum = min
        maximum = max
        level = value.coerceIn(min, max)
        isEnabled = enabled && min < max
        if (!isEnabled && dragging) finishDrag()
        frequencyLabel = when {
            frequency >= 1_000_000 -> String.format(Locale.getDefault(), "%.1fk", frequency / 1_000_000f).replace(".0k", "k")
            else -> String.format(Locale.getDefault(), "%.0f", frequency / 1000f)
        }
        contentDescription = if (frequency >= 1_000_000)
            context.getString(R.string.equalizer_frequency_khz, frequency / 1_000_000f)
        else context.getString(R.string.equalizer_frequency_hz, frequency / 1000f)
        ViewCompat.setStateDescription(this, context.getString(R.string.equalizer_gain_value, level / 100f))
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val center = width / 2f
        val barWidth = minOf(30f * density, width - 16f * density).coerceAtLeast(density)
        val trackHeight = (trackBottom - trackTop).coerceAtLeast(density)
        val fraction = if (maximum > minimum) (level - minimum).toFloat() / (maximum - minimum) else 0f
        val segments = if (isCompact) 15 else 21
        val filled = (fraction * segments).roundToInt()
        val segmentHeight = trackHeight / segments
        val alpha = if (isEnabled) 255 else 90
        for (index in 0 until segments) {
            val y = trackBottom - (index + 1) * segmentHeight
            val active = index < filled
            paint.color = if (active) barColor(index.toFloat() / (segments - 1)) else inactiveColor
            paint.alpha = if (active) alpha else 255
            bounds.set(center - barWidth / 2, y, center + barWidth / 2, y + segmentHeight - (if (isCompact) 2f else 2.5f) * density)
            canvas.drawRoundRect(bounds, 2f * density, 2f * density, paint)
        }
        if (minimum <= 0 && maximum > 0) {
            val zeroY = trackBottom - (0 - minimum).toFloat() / (maximum - minimum) * trackHeight
            paint.color = secondaryColor
            paint.strokeWidth = density
            canvas.drawLine(center - barWidth / 2 - 5 * density, zeroY, center - barWidth / 2 - 2 * density, zeroY, paint)
            canvas.drawLine(center + barWidth / 2 + 2 * density, zeroY, center + barWidth / 2 + 5 * density, zeroY, paint)
        }
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        paint.textSize = 13f * density * textScale
        paint.color = if (isEnabled) textColor else secondaryColor
        val gain = if (level % 100 == 0) String.format(Locale.getDefault(), "%+d", level / 100)
            else String.format(Locale.getDefault(), "%+.1f", level / 100f)
        canvas.drawText(gain, center, 20f * density * textScale, paint)
        paint.textSize = 11f * density * textScale
        paint.color = secondaryColor
        canvas.drawText(frequencyLabel, center, height - 12f * density, paint)
        if (isFocused || isPressed) {
            paint.color = accentColor
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = density
            bounds.set(density, density, width - density, height - density)
            canvas.drawRoundRect(bounds, 8f * density, 8f * density, paint)
            paint.style = Paint.Style.FILL
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (event.y !in trackTop..trackBottom) return false
                dragging = true
                adjusting = false
                downX = event.x
                downY = event.y
                isPressed = true
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) return false
                val dx = abs(event.x - downX)
                val dy = abs(event.y - downY)
                if (!adjusting && dx > touchSlop && dx > dy) {
                    finishDrag()
                    return false
                }
                if (dy > touchSlop) adjusting = true
                if (adjusting) updateFromTouch(event.y)
            }
            MotionEvent.ACTION_UP -> {
                if (!dragging) return false
                updateFromTouch(event.y)
                finishDrag()
                performClick()
            }
            MotionEvent.ACTION_CANCEL -> finishDrag()
            else -> return false
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (isEnabled) {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_PLUS, KeyEvent.KEYCODE_EQUALS -> changeLevel(level + STEP)
                KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_MINUS -> changeLevel(level - STEP)
                KeyEvent.KEYCODE_MOVE_HOME -> changeLevel(minimum)
                KeyEvent.KEYCODE_MOVE_END -> changeLevel(maximum)
                else -> return super.onKeyDown(keyCode, event)
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = SeekBar::class.java.name
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(
            AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_FLOAT, minimum / 100f, maximum / 100f, level / 100f
        )
        if (isEnabled) {
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS)
            if (level < maximum) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
            if (level > minimum) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
        }
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        if (isEnabled) {
            when (action) {
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> changeLevel(level + STEP)
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> changeLevel(level - STEP)
                AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id -> {
                    if (arguments?.containsKey(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE) != true) return false
                    val value = arguments.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE)
                    if (!value.isFinite()) return false
                    changeLevel((value.coerceIn(minimum / 100f, maximum / 100f) * 100).roundToInt())
                }
                else -> return super.performAccessibilityAction(action, arguments)
            }
            return true
        }
        return super.performAccessibilityAction(action, arguments)
    }

    private fun updateFromTouch(y: Float) {
        val fraction = ((trackBottom - y) / (trackBottom - trackTop).coerceAtLeast(1f)).coerceIn(0f, 1f)
        val value = minimum + fraction * (maximum - minimum)
        changeLevel((value / STEP).roundToInt() * STEP)
    }

    private fun changeLevel(value: Int) {
        val next = value.coerceIn(minimum, maximum)
        if (next == level) return
        onLevelChanged?.invoke(next)
        // Effect readback accounts for vendor gain quantization.
        sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED)
    }

    private fun finishDrag() {
        dragging = false
        isPressed = false
        parent?.requestDisallowInterceptTouchEvent(false)
        invalidate()
    }

    private fun barColor(fraction: Float): Int = Color.rgb(
        (91 + 97 * fraction).roundToInt(),
        (211 - 61 * fraction).roundToInt(),
        (203 + 52 * fraction).roundToInt()
    )

    companion object {
        private const val STEP = 100
    }
}
