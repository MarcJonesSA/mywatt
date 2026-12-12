package com.mywatt.app.ui

import android.graphics.Typeface
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.mywatt.app.R
import com.mywatt.app.engine.AverageLine

/**
 * Fills this container with the averages, one row each: the value in bold (the headline
 * larger) and what it is beside it. Used by the results page and the history detail.
 */
fun LinearLayout.showAverages(lines: List<AverageLine>) {
    removeAllViews()
    val density = resources.displayMetrics.density
    lines.forEachIndexed { i, line ->
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (4 * density).toInt(), 0, (4 * density).toInt())
        }
        row.addView(TextView(context).apply {
            text = line.value
            textSize = if (i == 0) 28f else 20f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            minWidth = (96 * density).toInt()
        })
        row.addView(TextView(context).apply {
            text = line.label
            textSize = 15f
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
        })
        addView(row)
    }
}
