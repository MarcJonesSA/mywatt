package com.mywatt.app.ui

import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.mywatt.app.R
import com.mywatt.app.engine.Ladder
import com.mywatt.app.engine.LibrarySession

/**
 * Fills this container with one two-line chip per session size ("1.5 sets" over "41 min"
 * at [ftpWatts]), [selected] highlighted: 1 to 3 sets with those above the session's maximum
 * greyed, then a second row of long rides for a session that has them. Used by the Today
 * card, the confirm box and the Plan tab.
 */
fun LinearLayout.showSizeChips(session: LibrarySession, selected: Double, ftpWatts: Int, onPick: (Double) -> Unit) {
    removeAllViews()
    orientation = LinearLayout.VERTICAL
    val long = session.sizes.filter { it !in LibrarySession.SIZES }
    listOf(LibrarySession.SIZES, long).filter { it.isNotEmpty() }.forEachIndexed { r, sizes ->
        val row = chipRow(r > 0)
        sizes.forEachIndexed { i, size ->
            val allowed = size in session.sizes
            val minutes = context.getString(R.string.size_chip_minutes, session.minutes(size, ftpWatts))
            row.addChip(session.sizeLabel(size), size == selected, allowed, i > 0, minutes) { onPick(size) }
            row.getChildAt(i).contentDescription = context.getString(R.string.size_chip_description, session.sizeLabel(size))
        }
        // Long rides line up under the first chips rather than stretching across the row.
        repeat(LibrarySession.SIZES.size - sizes.size) {
            row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(6) })
        }
    }
}

/** The Threshold Ladder's rungs, [current] (1-based) highlighted; for show, not for picking. */
fun LinearLayout.showRungChips(current: Int) {
    removeAllViews()
    orientation = LinearLayout.VERTICAL
    val row = chipRow(false)
    Ladder.RUNGS.forEachIndexed { i, rung -> row.addChip(rung.label, i + 1 == current, true, i > 0, onClick = null) }
}

private fun LinearLayout.dp(value: Int) = (value * resources.displayMetrics.density).toInt()

private fun LinearLayout.chipRow(below: Boolean): LinearLayout {
    val row = LinearLayout(context)
    addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
        if (below) topMargin = dp(6)
    })
    return row
}

/** A chip: [label], with [under] in smaller grey type on a second line when given. */
private fun LinearLayout.addChip(
    label: String,
    selected: Boolean,
    allowed: Boolean,
    gap: Boolean,
    under: String? = null,
    onClick: (() -> Unit)?,
) {
    val chip = TextView(context).apply {
        text = if (under == null) label else SpannableString("$label\n$under").apply {
            val from = label.length + 1
            setSpan(RelativeSizeSpan(0.8f), from, length, 0)
            setSpan(ForegroundColorSpan(ContextCompat.getColor(context, R.color.text_secondary)), from, length, 0)
        }
        textSize = 15f
        gravity = Gravity.CENTER
        minHeight = if (under == null) 0 else dp(56)
        setPadding(0, dp(8), 0, dp(8))
        setBackgroundResource(R.drawable.bg_card)
        if (selected) background.mutate().setTint(ContextCompat.getColor(context, R.color.accent))
        setTextColor(ContextCompat.getColor(context, R.color.text_primary))
        alpha = if (allowed) 1f else 0.3f
        isEnabled = allowed
        if (allowed && onClick != null) setOnClickListener { onClick() }
    }
    addView(chip, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
        if (gap) marginStart = dp(6)
    })
}
