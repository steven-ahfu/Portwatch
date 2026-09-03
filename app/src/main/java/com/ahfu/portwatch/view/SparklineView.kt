package com.ahfu.portwatch.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import androidx.core.content.withStyledAttributes
import com.ahfu.portwatch.R
import com.google.android.material.color.MaterialColors
import kotlin.math.max
import kotlin.math.min

/**
 * Compact line/area chart for one or more CPU/memory series.
 *
 * Hand-rolled rather than pulling in a charting library: the app has no chart
 * dependency, this draws at most 60 points per series, and a library would
 * bring its own type, color and touch conventions that would have to be fought
 * back into the theme. Colors resolve from theme attributes so it tracks
 * dynamic color.
 *
 * NaN entries are gaps in collection and break the line rather than being
 * interpolated across - drawing straight through a gap would invent data.
 */
class SparklineView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    /**
     * One plotted metric.
     *
     * [max] is the top of this series' own axis; null scales to the data. Each
     * series carries its own, because CPU percent and memory MiB share no
     * scale - plotting them against one axis would flatten whichever is
     * smaller into the baseline.
     */
    data class Series(
        val values: List<Float>,
        val color: Int,
        val max: Float? = null,
    )

    private var series: List<Series> = emptyList()

    private var defaultColor: Int = MaterialColors.getColor(
        this, androidx.appcompat.R.attr.colorPrimary)

    /** Fixed upper bound from XML; null scales to the data. */
    private var attrMax: Float? = null

    /**
     * Background mode: the chart sits *behind* card text rather than beside it.
     *
     * Drops the baseline and the endpoint dot, thins the stroke and leans on the
     * fill, because in this mode the chart is texture - anything crisp competes
     * with the label sitting on top of it and hurts legibility.
     */
    private var backgroundMode: Boolean = false

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val baselinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
        color = MaterialColors.getColor(
            this@SparklineView, com.google.android.material.R.attr.colorOutlineVariant)
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private val linePath = Path()
    private val fillPath = Path()

    init {
        linePaint.strokeWidth = resources.getDimension(R.dimen.sparkline_stroke)
        context.withStyledAttributes(attrs, R.styleable.SparklineView) {
            if (hasValue(R.styleable.SparklineView_sparkLineColor)) {
                defaultColor = getColor(R.styleable.SparklineView_sparkLineColor, defaultColor)
            }
            val m = getFloat(R.styleable.SparklineView_sparkMax, -1f)
            if (m > 0f) attrMax = m
        }
    }

    /** Single-metric convenience overload. */
    fun setSeries(values: List<Float>, color: Int? = null, maxValue: Float? = null) {
        setSeries(listOf(Series(values, color ?: defaultColor, maxValue ?: attrMax)))
    }

    fun setSeries(series: List<Series>) {
        this.series = series
        invalidate()
    }

    fun setBackgroundMode(enabled: Boolean) {
        if (backgroundMode == enabled) return
        backgroundMode = enabled
        linePaint.strokeWidth =
            if (enabled) resources.getDimension(R.dimen.sparkline_stroke_background)
            else resources.getDimension(R.dimen.sparkline_stroke)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val w = width.toFloat()
        val h = height.toFloat()
        val inset = linePaint.strokeWidth
        if (!backgroundMode) {
            canvas.drawLine(0f, h - inset / 2, w, h - inset / 2, baselinePaint)
        }

        val drawable = series.filter { it.values.count { v -> !v.isNaN() } >= 2 }
        // Two translucent fills stacked at full strength read as mud, so they
        // are lightened when more than one metric shares the box.
        val stacked = drawable.size > 1
        drawable.forEach { draw(canvas, it, w, h, inset, stacked) }
    }

    private fun draw(
        canvas: Canvas,
        s: Series,
        w: Float,
        h: Float,
        inset: Float,
        stacked: Boolean,
    ) {
        val real = s.values.filter { !it.isNaN() }
        // Never scale to a max of zero, and give an idle series headroom so a
        // flat line sits near the baseline instead of filling the box.
        val top = s.max ?: max(real.max() * 1.15f, 0.0001f)
        val usableH = h - inset * 2
        val stepX = if (s.values.size > 1) w / (s.values.size - 1) else w

        fun xAt(i: Int) = i * stepX
        fun yAt(v: Float): Float {
            val clamped = min(max(v, 0f), top)
            return inset + usableH * (1f - clamped / top)
        }

        linePath.reset()
        fillPath.reset()

        var penDown = false
        var segmentStartX = 0f
        var lastX = 0f
        s.values.forEachIndexed { i, v ->
            if (v.isNaN()) {
                if (penDown) closeSegment(segmentStartX, lastX, h)
                penDown = false
                return@forEachIndexed
            }
            val x = xAt(i)
            val y = yAt(v)
            if (!penDown) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, h)
                fillPath.lineTo(x, y)
                segmentStartX = x
                penDown = true
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
            lastX = x
        }
        if (penDown) closeSegment(segmentStartX, lastX, h)

        // Behind text the fill carries the shape; in front of it the line does.
        val topAlpha = (if (backgroundMode) 0x66 else 0x47) / (if (stacked) 2 else 1)
        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            (s.color and 0x00FFFFFF) or (topAlpha shl 24),
            (s.color and 0x00FFFFFF),
            Shader.TileMode.CLAMP)
        canvas.drawPath(fillPath, fillPaint)

        linePaint.color = s.color
        canvas.drawPath(linePath, linePaint)

        // Emphasize the latest reading - it is the value the user came for.
        // Suppressed behind text, where a dot reads as a smudge.
        val lastIdx = if (backgroundMode) -1 else s.values.indexOfLast { !it.isNaN() }
        if (lastIdx >= 0) {
            dotPaint.color = s.color
            canvas.drawCircle(
                xAt(lastIdx), yAt(s.values[lastIdx]), linePaint.strokeWidth * 1.6f, dotPaint)
        }
    }

    private fun closeSegment(startX: Float, endX: Float, h: Float) {
        fillPath.lineTo(endX, h)
        fillPath.lineTo(startX, h)
        fillPath.close()
    }
}
