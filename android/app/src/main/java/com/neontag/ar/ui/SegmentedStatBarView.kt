package com.neontag.ar.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

class SegmentedStatBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var totalSegments: Int = 14
    var filledSegments: Int = 8
        set(value) {
            field = value.coerceIn(0, totalSegments)
            invalidate()
        }
    var deltaSegments: Int = 0
        set(value) {
            field = value.coerceAtLeast(0)
            invalidate()
        }
    var filledColor: Int = 0xFF3FE0D0.toInt()
    var deltaColor: Int = 0xFF5D7BFF.toInt()
    var emptyColor: Int = 0x33FFFFFF

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f || totalSegments <= 0) return

        val gap = 4f
        val segW = (w - gap * (totalSegments - 1)) / totalSegments
        for (i in 0 until totalSegments) {
            paint.color = when {
                i < filledSegments -> filledColor
                i < filledSegments + deltaSegments -> deltaColor
                else -> emptyColor
            }
            val x = i * (segW + gap)
            rect.set(x, 0f, x + segW, h)
            canvas.drawRoundRect(rect, 2f, 2f, paint)
        }
    }
}
