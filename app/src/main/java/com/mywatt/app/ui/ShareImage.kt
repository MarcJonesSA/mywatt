package com.mywatt.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.content.ContextCompat
import com.mywatt.app.R
import com.mywatt.app.engine.RepResult
import java.io.File
import kotlin.math.roundToInt

/**
 * A 1080×1350 picture of one session for social media, drawn straight onto a bitmap:
 * name and date, the verdict, average against target, peak HR and 60 s recovery in big
 * numbers, a bar per rep coloured by band, and a small MyWatt mark. Dark, no chart library.
 */
object ShareImage {

    private const val WIDTH = 1080
    private const val HEIGHT = 1350
    private const val MARGIN = 80f

    /** Draws the picture and writes it as a PNG in the cache; returns the file. */
    fun write(context: Context, name: String, date: String, verdict: String, reps: List<RepResult>): File {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        draw(Canvas(bitmap), context, name, date, verdict, reps)
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val file = File(dir, "mywatt_session.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        return file
    }

    private fun draw(canvas: Canvas, context: Context, name: String, date: String, verdict: String, reps: List<RepResult>) {
        fun colour(id: Int) = ContextCompat.getColor(context, id)
        fun paint(size: Float, id: Int, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            color = colour(id)
            typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
        }
        canvas.drawColor(colour(R.color.background))
        val right = WIDTH - MARGIN

        var y = MARGIN + 70f
        canvas.drawText(name, MARGIN, y, paint(72f, R.color.text_primary, bold = true))
        y += 60f
        canvas.drawText(date, MARGIN, y, paint(38f, R.color.text_secondary))
        y += 80f
        y = wrap(canvas, verdict, paint(40f, R.color.text_primary), MARGIN, y, right - MARGIN)

        // Big numbers: average against target, peak HR, 60 s recovery.
        val cadence = reps.any { it.cadenceTarget != null }
        val unit = if (cadence) "rpm" else "W"
        val average = reps.mapNotNull { if (cadence) it.averageCadence else it.averageWatts }.average().takeIf { !it.isNaN() }
        val target = reps.map { if (cadence) it.cadenceTarget ?: 0 else it.targetWatts }.average().takeIf { !it.isNaN() }
        val stats = listOf(
            (average?.roundToInt()?.toString() ?: "--") to (target?.let { "avg · target ${it.roundToInt()} $unit" } ?: "avg $unit"),
            (reps.mapNotNull { it.peakHr }.maxOrNull()?.toString() ?: "--") to "peak HR",
            (reps.mapNotNull { it.hrr60 }.takeIf { it.isNotEmpty() }?.average()?.let { "-${it.roundToInt()}" } ?: "--") to
                "bpm in 60 s recovery",
        )
        y += 60f
        val big = paint(150f, R.color.text_primary, bold = true)
        val label = paint(36f, R.color.text_secondary)
        stats.forEach { (value, caption) ->
            y += 150f
            canvas.drawText(value, MARGIN, y, big)
            canvas.drawText(caption, MARGIN + big.measureText(value) + 28f, y, label)
            y += 30f
        }

        // One bar per rep, height by how close it came to target, coloured by band.
        val barTop = y + 60f
        val barBottom = HEIGHT - MARGIN - 90f
        if (reps.isNotEmpty() && barBottom - barTop > 60f) {
            val slot = (right - MARGIN) / reps.size
            val gap = (slot * 0.2f).coerceAtMost(16f)
            val fill = Paint(Paint.ANTI_ALIAS_FLAG)
            reps.forEachIndexed { i, rep ->
                val ratio = if (rep.cadenceTarget != null) {
                    rep.averageCadence?.toFloat()?.div(rep.cadenceTarget)
                } else {
                    rep.averageWatts?.toFloat()?.div(rep.targetWatts)
                } ?: 0f
                val h = (barBottom - barTop) * (ratio / 1.2f).coerceIn(0.05f, 1f)
                fill.color = rep.band?.let { ResultsTable.bandColor(context, it) } ?: colour(R.color.outline)
                val x0 = MARGIN + i * slot
                canvas.drawRoundRect(RectF(x0, barBottom - h, x0 + slot - gap, barBottom), 8f, 8f, fill)
            }
        }

        val mark = paint(40f, R.color.accent, bold = true).apply { textAlign = Paint.Align.RIGHT }
        canvas.drawText(context.getString(R.string.app_name), right, HEIGHT - MARGIN + 10f, mark)
    }

    /** Draws [text] word-wrapped to [width] from baseline [y]; returns the next baseline. */
    private fun wrap(canvas: Canvas, text: String, paint: Paint, x: Float, y: Float, width: Float): Float {
        var line = ""
        var baseline = y
        for (word in text.split(" ")) {
            val next = if (line.isEmpty()) word else "$line $word"
            if (paint.measureText(next) > width && line.isNotEmpty()) {
                canvas.drawText(line, x, baseline, paint)
                baseline += paint.textSize * 1.3f
                line = word
            } else {
                line = next
            }
        }
        if (line.isNotEmpty()) canvas.drawText(line, x, baseline, paint)
        return baseline + paint.textSize * 1.3f
    }
}
