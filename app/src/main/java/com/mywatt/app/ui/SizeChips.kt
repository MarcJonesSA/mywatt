package com.mywatt.app.ui

import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.mywatt.app.R
import com.mywatt.app.engine.LibrarySession

/**
 * Fills this container with one chip per session size, [selected] highlighted: 1× to 3×
 * with those above the session's maximum greyed, then a second row of long rides for a
 * session that has them. Used by the Today card, the library's confirm box and the plan.
 */
fun LinearLayout.showSizeChips(session: LibrarySession, selected: Double, onPick: (Double) -> Unit) {
    removeAllViews()
    orientation = LinearLayout.VERTICAL
    val density = resources.displayMetrics.density
    val long = session.sizes.filter { it !in LibrarySession.SIZES }
    listOf(LibrarySession.SIZES, long).filter { it.isNotEmpty() }.forEachIndexed { r, sizes ->
        val row = LinearLayout(context)
        sizes.forEachIndexed { i, size ->
            val allowed = size in session.sizes
            val chip = TextView(context).apply {
                text = session.sizeLabel(size)
                textSize = 15f
                gravity = Gravity.CENTER
                val pad = (8 * density).toInt()
                setPadding(0, pad, 0, pad)
                setBackgroundResource(R.drawable.bg_card)
                if (size == selected) {
                    background.mutate().setTint(ContextCompat.getColor(context, R.color.accent))
                }
                setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                alpha = if (allowed) 1f else 0.3f
                isEnabled = allowed
                if (allowed) setOnClickListener { onPick(size) }
                contentDescription = context.getString(R.string.size_chip_description, session.sizeLabel(size))
            }
            row.addView(
                chip,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (i > 0) marginStart = (6 * density).toInt()
                },
            )
        }
        // Long rides line up under the first chips rather than stretching across the row.
        repeat(LibrarySession.SIZES.size - sizes.size) {
            row.addView(android.view.View(context), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = (6 * density).toInt() })
        }
        addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            if (r > 0) topMargin = (6 * density).toInt()
        })
    }
}
