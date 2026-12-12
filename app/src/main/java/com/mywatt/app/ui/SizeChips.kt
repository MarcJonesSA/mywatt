package com.mywatt.app.ui

import android.text.SpannableString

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
 * Fills this container with one two-line chip per session size ("1.5 reps" over "41 min"
 * at [ftpWatts]), [selected] highlighted: 1 to 3 sets with those above the session's maximum
 * greyed, then a second row of long rides for a session that has them. Used by the Today
 * card, the confirm box and the Plan tab.
 */
fun LinearLayout.showSizeChips(session: LibrarySession, selected: Double, ftpWatts: Int, onPick: (Double) -> Unit) {
    removeAllViews()
    orientation = LinearLayout.VERTICAL
    sizeChipRows(session, ftpWatts).forEachIndexed { r, chips ->
        val row = chipRow(r > 0)
        chips.forEachIndexed { i, chip ->
            // A size it cannot be ridden at shows no minutes, dimmed and not tappable.
            val under = chip.minutes?.let { context.getString(R.string.size_chip_minutes, it) }
            row.addChip(chip.label, chip.size == selected, chip.minutes != null, i > 0, under, tall = true) { onPick(chip.size) }
            row.getChildAt(i).contentDescription = context.getString(R.string.size_chip_description, chip.label)
        }
        // Long rides line up under the first chips rather than stretching across the row.
        repeat(LibrarySession.SIZES.size - chips.size) {
            row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(6) })
        }
    }
}

/** One size chip: its [size], [label] and [minutes] at the rider's FTP, null for a size it cannot be ridden at. */
data class SizeChip(val size: Double, val label: String, val minutes: Int?)

/**
 * The chips for [session] in rows: 1 to 3 sets (those above its maximum with no minutes,
 * as they cannot be built), then its long rides if it has any.
 */
fun sizeChipRows(session: LibrarySession, ftpWatts: Int): List<List<SizeChip>> {
    fun chip(size: Double) = SizeChip(size, session.sizeLabel(size), if (size in session.sizes) session.minutes(size, ftpWatts) else null)
    val long = session.sizes.filter { it !in LibrarySession.SIZES }
    return listOf(LibrarySession.SIZES, long).filter { it.isNotEmpty() }.map { row -> row.map(::chip) }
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

/**
 * A chip: [label], with [under] in smaller type on a second line when given, both white on
 * either background. A [tall] chip keeps the two-line height with or without [under].
 */
private fun LinearLayout.addChip(
    label: String,
    selected: Boolean,
    allowed: Boolean,
    gap: Boolean,
    under: String? = null,
    tall: Boolean = false,
    onClick: (() -> Unit)?,
) {
    val chip = TextView(context).apply {
        text = if (under == null) label else SpannableString("$label\n$under").apply {
            setSpan(RelativeSizeSpan(0.8f), label.length + 1, length, 0)
        }
        textSize = 15f
        gravity = Gravity.CENTER
        minHeight = if (tall) dp(56) else 0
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
