package com.futo.music.ui.dialogs

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.style.ReplacementSpan
import androidx.core.graphics.ColorUtils
import kotlin.math.ceil
import kotlin.math.floor

internal class ChangelogTypeSpan(private val color: Int, private val density: Float) : ReplacementSpan() {
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG);
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ColorUtils.setAlphaComponent(this@ChangelogTypeSpan.color, 35);
    };

    override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        prepareLabelPaint(paint);
        if (fm != null) {
            val body = paint.fontMetricsInt;
            val label = labelPaint.fontMetrics;
            val center = (body.ascent + body.descent) / 2f;
            val halfHeight = (label.descent - label.ascent) / 2f + 2 * density;
            fm.ascent = minOf(body.ascent, floor(center - halfHeight).toInt());
            fm.descent = maxOf(body.descent, ceil(center + halfHeight).toInt());
            fm.top = minOf(body.top, fm.ascent);
            fm.bottom = maxOf(body.bottom, fm.descent);
            fm.leading = body.leading;
        }
        return ceil(labelPaint.measureText(text, start, end) + 12 * density).toInt();
    }

    override fun draw(canvas: Canvas, text: CharSequence, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
        prepareLabelPaint(paint);
        val body = paint.fontMetrics;
        val label = labelPaint.fontMetrics;
        val center = y + (body.ascent + body.descent) / 2f;
        val halfHeight = (label.descent - label.ascent) / 2f + 2 * density;
        val width = labelPaint.measureText(text, start, end) + 12 * density;
        canvas.drawRoundRect(x, center - halfHeight, x + width, center + halfHeight,
            6 * density, 6 * density, backgroundPaint);
        canvas.drawText(text, start, end, x + 6 * density,
            center - (label.ascent + label.descent) / 2f, labelPaint);
    }

    private fun prepareLabelPaint(paint: Paint) {
        labelPaint.set(paint);
        labelPaint.textSize = paint.textSize * (10f / 14f);
        labelPaint.typeface = Typeface.create(paint.typeface, Typeface.BOLD);
        labelPaint.color = color;
    }
}
