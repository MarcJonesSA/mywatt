package com.mywatt.app.ui

import android.view.ViewGroup
import android.widget.LinearLayout
import com.google.android.material.button.MaterialButton

/** Replaces this column's children with one tall outlined button per label; a tap passes its index. */
fun LinearLayout.showAnswers(labels: List<String>, onTap: (Int) -> Unit) {
    removeAllViews()
    val density = resources.displayMetrics.density
    labels.forEachIndexed { i, label ->
        addView(
            MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = label
                textSize = 18f
                isAllCaps = false
                cornerRadius = (16 * density).toInt()
                setOnClickListener { onTap(i) }
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (60 * density).toInt()).apply {
                topMargin = (8 * density).toInt()
            },
        )
    }
}
