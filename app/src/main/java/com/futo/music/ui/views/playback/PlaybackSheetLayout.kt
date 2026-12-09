package com.futo.music.ui.views.playback

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewGroup
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import androidx.core.view.doOnLayout
import androidx.core.view.updateLayoutParams
import com.futo.music.R
import kotlin.math.abs
import kotlin.math.roundToInt

class PlaybackSheetLayout(context: Context, attrs: AttributeSet? = null) : FrameLayout(context, attrs) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop;
    private val path = Path();
    private val target = RectF();
    private val bounds = RectF();
    private var mini: PlaybackPeekView? = null;
    private var hiddenArt: View? = null;
    private var animation: ValueAnimator? = null;
    private var velocity: VelocityTracker? = null;
    private var downX = 0f;
    private var downY = 0f;
    private var startProgress = 0f;
    private var dragging = false;
    private var eligible = false;
    private var horizontal = false;
    private var miniGesture = false;

    var onMinimized: (() -> Unit)? = null;
    var canStartDrag: ((MotionEvent) -> Boolean)? = null;
    var progress = 0f
        private set;

    fun setContentInsets(left: Int, top: Int, right: Int, bottom: Int) {
        // Extend the moving background to the window edges, retaining the controls' safe area.
        updateLayoutParams<ViewGroup.MarginLayoutParams> {
            setMargins(-left, -top, -right, -bottom);
            marginStart = if (this@PlaybackSheetLayout.layoutDirection == LAYOUT_DIRECTION_RTL) -right else -left;
            marginEnd = if (this@PlaybackSheetLayout.layoutDirection == LAYOUT_DIRECTION_RTL) -left else -right;
        }
        findViewById<View>(R.id.fragment_player_sheet).updateLayoutParams<LayoutParams> {
            setMargins(left, top, right, bottom);
        }
    }

    fun open(peek: PlaybackPeekView?, fromMiniDrag: Boolean) {
        stopAnimation();
        mini = peek?.takeIf { (it.parent as? View)?.isShown == true };
        visibility = VISIBLE;
        mini?.alpha = 0f;
        updateTarget();
        setProgress(1f);
        doOnLayout {
            updateTarget();
            if (!fromMiniDrag && isShown)
                settle(0f);
        }
    }

    fun minimize() {
        if (animation != null && !dragging && progress == 1f) return;
        settle(1f);
    }

    fun close() {
        stopAnimation();
        releaseGesture();
        hiddenArt?.alpha = 1f;
        hiddenArt = null;
        mini?.alpha = 1f;
        mini = null;
        visibility = GONE;
        progress = 0f;
    }

    fun finishMotion() {
        if (!isShown) return;
        stopAnimation();
        releaseGesture();
        setProgress(0f);
    }

    fun dragFromMini(event: MotionEvent) {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            stopAnimation();
            startGesture(event);
            miniGesture = true;
            dragging = true;
            startProgress = 1f;
        } else if (dragging) {
            handleDrag(event);
        }
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (animation != null) return true;
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startGesture(event);
                eligible = canStartDrag?.invoke(event) != false;
            }
            MotionEvent.ACTION_MOVE -> if (tryStartDrag(event)) return true;
            MotionEvent.ACTION_POINTER_DOWN -> releaseGesture();
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> releaseGesture();
        }
        return false;
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_MOVE && !dragging) tryStartDrag(event);
        if (dragging) handleDrag(event);
        return true;
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateTarget();
        if (oldh > 0 && h != oldh && isShown) finishMotion();
    }

    override fun onDetachedFromWindow() {
        close();
        super.onDetachedFromWindow();
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (progress == 0f) {
            hiddenArt?.alpha = 1f;
            hiddenArt = null;
            canvas.drawColor(Color.BLACK);
            super.dispatchDraw(canvas);
            return;
        }
        updateTarget();
        bounds.set(target.left * progress, target.top * progress,
            width + (target.right - width) * progress, height + (target.bottom - height) * progress);
        val art = findViewById<View>(R.id.fragment_player_sheet)?.findViewById<View>(R.id.image_art);
        if (hiddenArt !== art) {
            hiddenArt?.alpha = 1f;
            hiddenArt = art;
            art?.alpha = 0f;
        }
        canvas.save();
        path.reset();
        path.addRoundRect(bounds, 15 * resources.displayMetrics.density * progress,
            15 * resources.displayMetrics.density * progress, Path.Direction.CW);
        canvas.clipPath(path);
        canvas.drawColor(Color.argb((255 * (1 - progress * progress * progress)).roundToInt(), 0, 0, 0));
        val fullAlpha = ((1 - progress / 0.65f).coerceIn(0f, 1f) * 255).roundToInt();
        canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), fullAlpha);
        canvas.translate(0f, bounds.top);
        super.dispatchDraw(canvas);
        canvas.restore();
        drawMini(canvas);
        if (art != null && art.width > 0) drawArtwork(canvas, art);
        canvas.restore();
    }

    private fun tryStartDrag(event: MotionEvent): Boolean {
        velocity?.addMovement(event);
        val dx = event.rawX - downX;
        val dy = event.rawY - downY;
        if (!horizontal && abs(dx) > slop && abs(dx) > abs(dy)) horizontal = true;
        if (eligible && !horizontal && abs(dy) > slop && abs(dy) > abs(dx) * 1.3f && (dy > 0 || progress > 0)) {
            dragging = true;
            parent?.requestDisallowInterceptTouchEvent(true);
            return true;
        }
        return false;
    }

    private fun startGesture(event: MotionEvent) {
        releaseGesture();
        downX = event.rawX;
        downY = event.rawY;
        startProgress = progress;
        velocity = VelocityTracker.obtain().also { it.addMovement(event); };
    }

    private fun handleDrag(event: MotionEvent) {
        velocity?.addMovement(event);
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> setProgress(startProgress + (event.rawY - downY) / target.top.coerceAtLeast(1f));
            MotionEvent.ACTION_UP -> {
                velocity?.computeCurrentVelocity(1000);
                val speed = velocity?.yVelocity ?: 0f;
                val threshold = 600 * resources.displayMetrics.density;
                val destination = when {
                    speed > threshold -> 1f;
                    speed < -threshold -> 0f;
                    progress > 0.4f -> 1f;
                    else -> 0f;
                };
                releaseGesture();
                settle(destination);
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                val destination = if (miniGesture) 1f else 0f;
                releaseGesture();
                settle(destination);
            }
        }
    }

    private fun releaseGesture() {
        velocity?.recycle();
        velocity = null;
        dragging = false;
        eligible = false;
        horizontal = false;
        miniGesture = false;
    }

    private fun settle(destination: Float) {
        stopAnimation();
        animation = ValueAnimator.ofFloat(progress, destination).apply {
            duration = (240 * abs(destination - progress)).toLong().coerceIn(100, 240);
            interpolator = DecelerateInterpolator();
            addUpdateListener { setProgress(it.animatedValue as Float); }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animator: Animator) {
                    animation = null;
                    if (destination == 1f) onMinimized?.invoke();
                }
            });
            start();
        };
    }

    private fun stopAnimation() {
        animation?.removeAllListeners();
        animation?.cancel();
        animation = null;
    }

    private fun setProgress(value: Float) {
        progress = value.coerceIn(0f, 1f);
        invalidate();
    }

    private fun updateTarget() {
        val peek = mini;
        val root = peek?.findViewById<View>(R.id.root);
        if (peek != null && peek.visibility == VISIBLE && root != null && root.width > 0) {
            target.set(relativeRect(root));
        } else {
            target.set(0f, height.toFloat(), width.toFloat(), height.toFloat());
        }
    }

    private fun relativeRect(view: View): RectF {
        val origin = IntArray(2);
        val location = IntArray(2);
        getLocationInWindow(origin);
        view.getLocationInWindow(location);
        return RectF((location[0] - origin[0]).toFloat(), (location[1] - origin[1]).toFloat(),
            (location[0] - origin[0] + view.width).toFloat(), (location[1] - origin[1] + view.height).toFloat());
    }

    private fun drawMini(canvas: Canvas) {
        val peek = mini ?: return;
        if (peek.visibility != VISIBLE || peek.width == 0) return;
        val alpha = ((progress - 0.5f).coerceIn(0f, 0.5f) * 510).roundToInt();
        if (alpha == 0) return;
        val peekRect = relativeRect(peek);
        canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), alpha);
        canvas.translate(peekRect.left, bounds.top - (target.top - peekRect.top));
        val art = peek.findViewById<View>(R.id.image_art);
        val artRect = Rect();
        art.getDrawingRect(artRect);
        peek.offsetDescendantRectToMyCoords(art, artRect);
        canvas.clipOutRect(artRect);
        peek.draw(canvas);
        canvas.restore();
    }

    private fun drawArtwork(canvas: Canvas, art: View) {
        val source = relativeRect(art);
        val destination = mini?.findViewById<View>(R.id.image_art)?.let { relativeRect(it) }
            ?: RectF(0f, height.toFloat(), 45 * resources.displayMetrics.density, height + 45 * resources.displayMetrics.density);
        val rect = RectF(source.left + (destination.left - source.left) * progress,
            source.top + (destination.top - source.top) * progress,
            source.right + (destination.right - source.right) * progress,
            source.bottom + (destination.bottom - source.bottom) * progress);
        canvas.save();
        path.reset();
        val radius = (8 - 4 * progress) * resources.displayMetrics.density;
        path.addRoundRect(rect, radius, radius, Path.Direction.CW);
        canvas.clipPath(path);
        canvas.translate(rect.left, rect.top);
        canvas.scale(rect.width() / art.width, rect.height() / art.height.coerceAtLeast(1));
        art.draw(canvas);
        canvas.restore();
    }
}
