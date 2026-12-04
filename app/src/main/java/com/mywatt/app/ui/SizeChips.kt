package com.mywatt.app.ui

import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.mywatt.app.R
import com.mywatt.app.engine.Library
import com.mywatt.app.engine.LibrarySession

/**
 * Fills this row with one chip per session size, [selected] highlighted and sizes above
 * the session's maximum greyed out. Used by the Today card and the library's confirm box.
 */
fun LinearLayout.showSizeChips(session: LibrarySession, selected: Double, onPick: (Double) -> Unit) {
    removeAllViews()
    val density = resources.displayMetrics.density
    LibrarySession.SIZES.forEachIndexed { i, size ->
        val allowed = size <= session.maxSize
        val chip = TextView(context).apply {
            text = Library.sizeLabel(size)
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
            contentDescription = context.getString(R.string.size_chip_description, Library.sizeLabel(size))
        }
        addView(
            chip,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i > 0) marginStart = (6 * density).toInt()
            },
        )
    }
}
