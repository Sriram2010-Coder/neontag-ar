package com.neontag.ar.ui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.StateListDrawable

class ChamferDrawable(
    private val fillStart: Int,
    private val fillEnd: Int = fillStart,
    private val borderColor: Int = 0x33FFFFFF,
    private val borderWidth: Float = 2f,
    private val chamferPx: Float = 18f,
    private val bottomLipColor: Int = 0,
    private val bottomLipHeight: Float = 0f,
    private val topTrimColor: Int = 0,
    private val bottomAccentColor: Int = 0,
    private val topLeftChamfer: Boolean = true,
    private val bottomRightChamfer: Boolean = true,
    private val diagonalStripesColor: Int = 0
) : Drawable() {

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = borderWidth
        color = borderColor
    }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    private fun buildPath(l: Float, t: Float, r: Float, b: Float, c: Float) {
        path.reset()
        if (topLeftChamfer) {
            path.moveTo(l + c, t)
        } else {
            path.moveTo(l, t)
        }
        path.lineTo(r, t)
        if (bottomRightChamfer) {
            path.lineTo(r, b - c)
            path.lineTo(r - c, b)
        } else {
            path.lineTo(r, b)
        }
        path.lineTo(l, b)
        if (topLeftChamfer) {
            path.lineTo(l, t + c)
        }
        path.close()
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val l = b.left.toFloat()
        val t = b.top.toFloat()
        val r = b.right.toFloat()
        val bt = b.bottom.toFloat()

        if (bottomLipHeight > 0f && bottomLipColor != 0) {
            buildPath(l, t + bottomLipHeight, r, bt, chamferPx)
            fillPaint.shader = null
            fillPaint.color = bottomLipColor
            canvas.drawPath(path, fillPaint)
        }

        val faceBottom = bt - bottomLipHeight
        buildPath(l, t, r, faceBottom, chamferPx)
        fillPaint.shader = if (fillStart != fillEnd) {
            LinearGradient(l, t, l, faceBottom, fillStart, fillEnd, Shader.TileMode.CLAMP)
        } else {
            null
        }
        fillPaint.color = fillStart
        canvas.drawPath(path, fillPaint)

        // Optional diagonal corner stripes (for rarity weapon/skin cards!)
        if (diagonalStripesColor != 0) {
            canvas.save()
            canvas.clipPath(path)
            accentPaint.color = diagonalStripesColor
            accentPaint.strokeWidth = 6f
            val sx = r - 48f
            for (i in 0 until 3) {
                canvas.drawLine(sx + i * 14f, t - 4f, sx + i * 14f - 26f, t + 56f, accentPaint)
            }
            canvas.restore()
        }

        if (topTrimColor != 0) {
            accentPaint.color = topTrimColor
            canvas.drawRect(l + if (topLeftChamfer) chamferPx else 0f, t, r, t + 4.5f, accentPaint)
        }

        if (bottomAccentColor != 0) {
            accentPaint.color = bottomAccentColor
            canvas.drawRect(l, faceBottom - 5f, r - if (bottomRightChamfer) chamferPx else 0f, faceBottom, accentPaint)
        }

        if (borderWidth > 0f && borderColor != 0) {
            canvas.drawPath(path, borderPaint)
        }
    }

    override fun setAlpha(alpha: Int) {
        fillPaint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

object TacticalDrawables {

    fun chamferButtonEmerald(chamferPx: Float = 20f): StateListDrawable {
        return StateListDrawable().apply {
            addState(
                intArrayOf(-android.R.attr.state_enabled),
                ChamferDrawable(0xFF28344A.toInt(), 0xFF202A3B.toInt(), 0x22FFFFFF, 1.5f, chamferPx)
            )
            addState(
                intArrayOf(android.R.attr.state_pressed),
                ChamferDrawable(0xFF33E088.toInt(), 0xFF1CAE64.toInt(), 0x99FFFFFF.toInt(), 2f, chamferPx)
            )
            addState(
                intArrayOf(),
                ChamferDrawable(
                    fillStart = 0xFF25C975.toInt(),
                    fillEnd = 0xFF199E59.toInt(),
                    borderColor = 0x55FFFFFF,
                    borderWidth = 1.5f,
                    chamferPx = chamferPx,
                    bottomLipColor = 0xFF0E6838.toInt(),
                    bottomLipHeight = 6f
                )
            )
        }
    }

    fun chamferButtonCobalt(chamferPx: Float = 18f): StateListDrawable {
        return StateListDrawable().apply {
            addState(
                intArrayOf(-android.R.attr.state_enabled),
                ChamferDrawable(0xFF28344A.toInt(), 0xFF202A3B.toInt(), 0x22FFFFFF, 1.5f, chamferPx)
            )
            addState(
                intArrayOf(android.R.attr.state_pressed),
                ChamferDrawable(0xFF5A79FF.toInt(), 0xFF3E5CE8.toInt(), 0x99FFFFFF.toInt(), 2f, chamferPx)
            )
            addState(
                intArrayOf(),
                ChamferDrawable(
                    fillStart = 0xFF4768FF.toInt(),
                    fillEnd = 0xFF3351F0.toInt(),
                    borderColor = 0x55FFFFFF,
                    borderWidth = 1.5f,
                    chamferPx = chamferPx,
                    bottomLipColor = 0xFF2137A8.toInt(),
                    bottomLipHeight = 6f
                )
            )
        }
    }

    fun chamferButtonSlate(chamferPx: Float = 14f): StateListDrawable {
        return StateListDrawable().apply {
            addState(
                intArrayOf(android.R.attr.state_pressed),
                ChamferDrawable(0x44FFFFFF, 0x28FFFFFF, 0xFF3FE0D0.toInt(), 2f, chamferPx)
            )
            addState(
                intArrayOf(),
                ChamferDrawable(0x2AFFFFFF, 0x18FFFFFF, 0x44FFFFFF, 1.5f, chamferPx)
            )
        }
    }

    fun chamferModal(topTrimColor: Int = 0xFF3FE0D0.toInt()): ChamferDrawable {
        return ChamferDrawable(
            fillStart = 0xEE18243E.toInt(),
            fillEnd = 0xEE121B30.toInt(),
            borderColor = 0x33FFFFFF,
            borderWidth = 1.5f,
            chamferPx = 22f,
            topTrimColor = topTrimColor
        )
    }

    fun rarityCard(rarityColor: Int, selected: Boolean): ChamferDrawable {
        val topTint = (rarityColor and 0x00FFFFFF) or (0x44 shl 24)
        val botTint = (rarityColor and 0x00FFFFFF) or (0xCC shl 24)
        return ChamferDrawable(
            fillStart = topTint,
            fillEnd = botTint,
            borderColor = if (selected) 0xFFFFFFFF.toInt() else 0x55FFFFFF,
            borderWidth = if (selected) 3.5f else 1.5f,
            chamferPx = 12f,
            diagonalStripesColor = 0x88FFFFFF.toInt(),
            topLeftChamfer = false,
            bottomRightChamfer = true
        )
    }

    fun slantedModeCard(topColor: Int, botColor: Int, bottomAccent: Int): ChamferDrawable {
        return ChamferDrawable(
            fillStart = topColor,
            fillEnd = botColor,
            borderColor = 0x33FFFFFF,
            borderWidth = 1.5f,
            chamferPx = 0f,
            bottomAccentColor = bottomAccent,
            topLeftChamfer = false,
            bottomRightChamfer = false
        )
    }
}
