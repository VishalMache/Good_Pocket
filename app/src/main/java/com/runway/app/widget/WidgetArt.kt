package com.runway.app.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import androidx.core.graphics.createBitmap
import kotlin.math.roundToInt

/** Pictures for the widget, drawn once per update. Widgets cannot run a Canvas, so they are bitmaps. */
internal object WidgetArt {
    /** The same forty ticks as the dial on Home. [lit] of them, from the top, clockwise, are in [on]. */
    fun ticks(context: Context, sizeDp: Int, lit: Float, on: Int, off: Int): Bitmap {
        val d = context.resources.displayMetrics.density
        val px = (sizeDp * d).roundToInt()
        val bitmap = createBitmap(px, px)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val count = 40
        val centre = px / 2f
        val reach = centre - 1 * d
        val length = 8 * d
        val width = 3 * d
        val litCount = (lit.coerceIn(0f, 1f) * count).roundToInt()
        for (i in 0 until count) {
            canvas.save()
            canvas.rotate(i * 360f / count, centre, centre)
            paint.color = if (i < litCount) on else off
            canvas.drawRoundRect(centre - width / 2, centre - reach, centre + width / 2, centre - reach + length, width / 2, width / 2, paint)
            canvas.restore()
        }
        return bitmap
    }

    /**
     * Seven days of spending as bars, the last one being today. Bars over the day's limit are in [over], today is in
     * [ink], earlier days are [soft], and a dashed line marks the limit.
     */
    fun week(context: Context, widthDp: Int, heightDp: Int, values: List<Long>, limit: Long, ink: Int, soft: Int, over: Int, line: Int): Bitmap {
        val d = context.resources.displayMetrics.density
        val w = (widthDp * d).roundToInt()
        val h = (heightDp * d).roundToInt()
        val bitmap = createBitmap(w, h)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val top = maxOf(values.maxOrNull() ?: 0L, limit, 1L) * 1.1f
        val cell = w / values.size.toFloat()
        val bar = cell * 0.5f
        val floor = h - 1 * d
        val room = floor - 2 * d
        fun y(amount: Long) = floor - room * (amount / top)
        values.forEachIndexed { i, amount ->
            val left = cell * i + (cell - bar) / 2
            val today = i == values.lastIndex
            paint.color = when {
                limit > 0 && amount > limit -> over
                today -> ink
                else -> soft
            }
            val topY = minOf(y(amount), floor - 2 * d)
            canvas.drawRoundRect(left, topY, left + bar, floor, 1.5f * d, 1.5f * d, paint)
        }
        if (limit > 0) {
            paint.color = line
            paint.strokeWidth = 1 * d
            paint.style = Paint.Style.STROKE
            paint.pathEffect = DashPathEffect(floatArrayOf(4 * d, 4 * d), 0f)
            canvas.drawLine(0f, y(limit), w.toFloat(), y(limit), paint)
        }
        return bitmap
    }
}
