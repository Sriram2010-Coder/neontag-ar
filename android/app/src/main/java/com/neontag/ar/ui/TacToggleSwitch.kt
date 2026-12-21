package com.neontag.ar.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View

/**
 * Chamfered tactical toggle switch matching the live console-shooter style:
 * ON  = emerald green track + dark chamfered square knob (right)
 * OFF = slate grey track + crisp white chamfered square knob (left)
 */
class TacToggleSwitch @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var isChecked: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var onCheckedChangeListener: ((Boolean) -> Unit)? = null

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val knobPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    init {
        isClickable = true
        isFocusable = true
        setOnClickListener {
            isChecked = !isChecked
            onCheckedChangeListener?.invoke(isChecked)
        }
    }

    private fun buildChamfer(l: Float, t: Float, r: Float, b: Float, c: Float) {
        path.reset()
        path.moveTo(l + c, t)
        path.lineTo(r, t)
        path.lineTo(r, b - c)
        path.lineTo(r - c, b)
        path.lineTo(l, b)
        path.lineTo(l, t + c)
        path.close()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val c = h * 0.22f
        trackPaint.color = if (isChecked) 0xFF1CC86E.toInt() else 0xFF6B7B93.toInt()
        buildChamfer(0f, 0f, w, h, c)
        canvas.drawPath(path, trackPaint)

        val pad = h * 0.14f
        val knobSize = h - pad * 2f
        val knobLeft = if (isChecked) w - pad - knobSize else pad
        knobPaint.color = if (isChecked) 0xFF101829.toInt() else 0xFFFFFFFF.toInt()
        buildChamfer(knobLeft, pad, knobLeft + knobSize, pad + knobSize, knobSize * 0.18f)
        canvas.drawPath(path, knobPaint)
    }
}
