package com.mywatt.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.mywatt.app.R
import com.mywatt.app.engine.PowerCurve
import kotlin.math.ceil

/**
 * A plain line chart of best watts by duration: the durations of [PowerCurve.DURATIONS]
 * evenly spaced along the bottom, watts up the side from 0, one point per duration that
 * has a best. No chart library.
 */
class PowerCurveView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private var bests: Map<Int, Int> = emptyMap()

    private val density = resources.displayMetrics.density
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        strokeJoin = Paint.Join.ROUND
        color = ContextCompat.getColor(context, R.color.accent)
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.accent)
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 1f * density
        color = ContextCompat.getColor(context, R.color.outline)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 11f * density
        color = ContextCompat.getColor(context, R.color.text_secondary)
    }
    private val path = Path()

    /** Seconds to best watts. */
    fun setBests(bests: Map<Int, Int>) {
        this.bests = bests
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (bests.isEmpty()) return
        val top = paddingTop + labelPaint.textSize
        val left = paddingLeft + labelPaint.measureText("0000") + 6 * density
        val right = (width - paddingRight).toFloat() - 12 * density
        val bottom = height - paddingBottom - labelPaint.textSize * 1.8f
        // Watts axis to the next 100 above the best, gridlines every quarter.
        val maxWatts = (ceil(bests.values.max() / 100.0) * 100).toFloat()
        fun y(watts: Float) = bottom - (bottom - top) * watts / maxWatts
        fun x(index: Int) = left + (right - left) * index / (PowerCurve.DURATIONS.size - 1)

        labelPaint.textAlign = Paint.Align.RIGHT
        for (step in 0..4) {
            val watts = maxWatts * step / 4
            canvas.drawLine(left, y(watts), right, y(watts), gridPaint)
            canvas.drawText(watts.toInt().toString(), left - 6 * density, y(watts) + labelPaint.textSize * 0.35f, labelPaint)
        }
        labelPaint.textAlign = Paint.Align.CENTER
        PowerCurve.DURATIONS.forEachIndexed { i, seconds ->
            canvas.drawText(label(seconds), x(i), bottom + labelPaint.textSize * 1.5f, labelPaint)
        }

        path.reset()
        var first = true
        PowerCurve.DURATIONS.forEachIndexed { i, seconds ->
            val watts = bests[seconds] ?: return@forEachIndexed
            if (first) path.moveTo(x(i), y(watts.toFloat())) else path.lineTo(x(i), y(watts.toFloat()))
            first = false
        }
        canvas.drawPath(path, linePaint)
        PowerCurve.DURATIONS.forEachIndexed { i, seconds ->
            val watts = bests[seconds] ?: return@forEachIndexed
            canvas.drawCircle(x(i), y(watts.toFloat()), 3.5f * density, dotPaint)
        }
    }

    private fun label(seconds: Int): String = if (seconds < 60) "${seconds}s" else "${seconds / 60}m"
}
