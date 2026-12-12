package com.mywatt.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.mywatt.app.R
import com.mywatt.app.engine.RepResult
import com.mywatt.app.engine.RideAverages
import java.io.File
import kotlin.math.roundToInt

/**
 * A 1080×1350 picture of one session for social media, drawn straight onto a bitmap:
 * name and date ("Ended early" small beside it), the three averages, length and average
 * HR, the power trace over a faint target profile, a thin bar per rep coloured by band
 * with its 60 s HR drop under it, the verdict and a small MyWatt mark. No chart library.
 */
object ShareImage {

    private const val WIDTH = 1080
    private const val HEIGHT = 1350
    private const val MARGIN = 80f
    private const val ENDED_EARLY = "Ended early"

    /** Draws the picture and writes it as a PNG in the cache; returns the file. */
    fun write(
        context: Context,
        name: String,
        date: String,
        verdict: String,
        completed: Boolean,
        reps: List<RepResult>,
        averages: RideAverages?,
        power: List<Int?>,
        target: List<Int?>,
    ): File {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val painter = Painter(context, canvas)
        painter.header(name, date, completed)
        averages?.let { painter.averages(it, reps) }
        painter.trace(power, target)
        painter.repBars(reps)
        painter.footer(verdict.split(" · ").filter { it != ENDED_EARLY }.joinToString(" · "))
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val file = File(dir, "mywatt_session.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        return file
    }

    private class Painter(private val context: Context, private val canvas: Canvas) {
        private val right = WIDTH - MARGIN

        init {
            canvas.drawColor(colour(R.color.background))
        }

        fun colour(id: Int) = ContextCompat.getColor(context, id)

        fun paint(size: Float, id: Int, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            color = colour(id)
            typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
        }

        fun header(name: String, date: String, completed: Boolean) {
            val title = paint(64f, R.color.text_primary, bold = true)
            while (title.measureText(name) > right - MARGIN && title.textSize > 36f) title.textSize -= 2f
            canvas.drawText(name, MARGIN, 150f, title)
            canvas.drawText(if (completed) date else "$date · $ENDED_EARLY", MARGIN, 205f, paint(32f, R.color.text_secondary))
        }

        /** Up to three columns: value, then what it is, the headline first. */
        fun averages(averages: RideAverages, reps: List<RepResult>) {
            val lines = averages.lines(reps).take(3)
            val column = (right - MARGIN) / 3
            val value = paint(64f, R.color.text_primary, bold = true)
            val label = paint(26f, R.color.text_secondary)
            lines.forEachIndexed { i, line ->
                val x = MARGIN + i * column
                canvas.drawText(line.value, x, 330f, value)
                wrap(line.label, label, x, 375f, column - 24f)
            }
            val small = buildList {
                add("${(averages.rideDurationSec / 60.0).roundToInt()} min")
                averages.avgHr?.let { add("avg HR $it bpm") }
            }.joinToString(" · ")
            canvas.drawText(small, MARGIN, 490f, paint(30f, R.color.text_secondary))
        }

        /** The power trace in the accent colour over the target profile, filled faintly. */
        fun trace(power: List<Int?>, target: List<Int?>) {
            val top = 540f
            val bottom = 860f
            val count = maxOf(power.size, target.size)
            if (count < 2) return
            val max = ((power + target).filterNotNull().maxOrNull() ?: return) * 1.1f
            fun x(i: Int) = MARGIN + (right - MARGIN) * i / (count - 1)
            fun y(w: Int) = bottom - (bottom - top) * (w / max).coerceIn(0f, 1f)

            val profile = Path().apply { moveTo(MARGIN, bottom) }
            target.forEachIndexed { i, w -> profile.lineTo(x(i), y(w ?: 0)) }
            profile.lineTo(x(target.size - 1), bottom)
            profile.close()
            canvas.drawPath(profile, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = ColorUtils.setAlphaComponent(colour(R.color.text_secondary), 50)
            })

            val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = colour(R.color.accent)
                style = Paint.Style.STROKE
                strokeWidth = 4f
                strokeJoin = Paint.Join.ROUND
            }
            val path = Path()
            var drawing = false
            power.forEachIndexed { i, w ->
                // A stretch without power leaves a gap.
                if (w == null) {
                    drawing = false
                } else if (drawing) {
                    path.lineTo(x(i), y(w))
                } else {
                    path.moveTo(x(i), y(w))
                    drawing = true
                }
            }
            canvas.drawPath(path, line)
        }

        /** A thin rounded bar per rep, height by how close it came to target, the HR drop under it. */
        fun repBars(reps: List<RepResult>) {
            val top = 920f
            val bottom = 1100f
            if (reps.isEmpty()) return
            val slot = (right - MARGIN) / reps.size
            val width = (slot * 0.5f).coerceIn(4f, 36f)
            val fill = Paint(Paint.ANTI_ALIAS_FLAG)
            val drop = paint(28f, R.color.text_secondary).apply { textAlign = Paint.Align.CENTER }
            reps.forEachIndexed { i, rep ->
                val ratio = if (rep.cadenceTarget != null) {
                    rep.averageCadence?.toFloat()?.div(rep.cadenceTarget)
                } else {
                    rep.averageWatts?.toFloat()?.div(rep.targetWatts)
                } ?: 0f
                val h = (bottom - top) * (ratio / 1.2f).coerceIn(0.05f, 1f)
                fill.color = rep.band?.let { ResultsTable.bandColor(context, it) } ?: colour(R.color.outline)
                val centre = MARGIN + i * slot + slot / 2
                canvas.drawRoundRect(RectF(centre - width / 2, bottom - h, centre + width / 2, bottom), width / 2, width / 2, fill)
                // Only when there is room to read it.
                if (slot >= 56f) rep.hrr60?.let { canvas.drawText("−$it", centre, bottom + 44f, drop) }
            }
        }

        fun footer(verdict: String) {
            wrap(verdict, paint(34f, R.color.text_primary), MARGIN, 1210f, right - MARGIN - 200f)
            val mark = paint(40f, R.color.accent, bold = true).apply { textAlign = Paint.Align.RIGHT }
            canvas.drawText(context.getString(R.string.app_name), right, HEIGHT - 50f, mark)
        }

        /** Draws [text] word-wrapped to [width] from baseline [y]. */
        fun wrap(text: String, paint: Paint, x: Float, y: Float, width: Float) {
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
        }
    }
}
