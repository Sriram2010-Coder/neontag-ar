package com.neontag.ar.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import com.neontag.ar.R

class TacticalBackdropView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    enum class Style {
        SKYLINE_BLUE,
        ARMORY_TEAL,
        LOBBY_NAVY
    }

    var style: Style = Style.SKYLINE_BLUE
        set(value) {
            field = value
            cachedBg = null
            invalidate()
        }

    private var cachedBg: Bitmap? = null
    private val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 1.6f
    }
    private val bandPath = Path()
    private val srcRect = Rect()
    private val dstRect = RectF()

    private fun getBackdropBitmap(): Bitmap? {
        if (cachedBg == null) {
            val resId = when (style) {
                Style.ARMORY_TEAL -> R.drawable.bg_armory_hangar
                Style.SKYLINE_BLUE, Style.LOBBY_NAVY -> R.drawable.bg_home_skyline
            }
            cachedBg = BitmapFactory.decodeResource(resources, resId)
        }
        return cachedBg
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // 1. Photorealistic center-cropped background art
        val bmp = getBackdropBitmap()
        if (bmp != null) {
            val bmpRatio = bmp.width.toFloat() / bmp.height
            val viewRatio = w / h
            if (bmpRatio > viewRatio) {
                val cropW = (bmp.height * viewRatio).toInt()
                val left = (bmp.width - cropW) / 2
                srcRect.set(left, 0, left + cropW, bmp.height)
            } else {
                val cropH = (bmp.width / viewRatio).toInt()
                val top = (bmp.height - cropH) / 2
                srcRect.set(0, top, bmp.width, top + cropH)
            }
            dstRect.set(0f, 0f, w, h)
            canvas.drawBitmap(bmp, srcRect, dstRect, imgPaint)
        }

        // 2. Subtle atmospheric color grading overlay so UI text pops crisply
        val overlayTop: Int = when (style) {
            Style.SKYLINE_BLUE -> 0x660B152C
            Style.ARMORY_TEAL -> 0x4407181F
            Style.LOBBY_NAVY -> 0x880B1328.toInt()
        }
        val overlayBot: Int = when (style) {
            Style.SKYLINE_BLUE -> 0x88102042.toInt()
            Style.ARMORY_TEAL -> 0x660A1824
            Style.LOBBY_NAVY -> 0xAA0C152B.toInt()
        }
        tintPaint.shader = LinearGradient(0f, 0f, 0f, h, overlayTop, overlayBot, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, tintPaint)

        // 3. Soft hero radial spotlight
        val spotColor: Int = when (style) {
            Style.SKYLINE_BLUE -> 0x332D68F0
            Style.ARMORY_TEAL -> 0x4422C7B8
            Style.LOBBY_NAVY -> 0x264160FF
        }
        tintPaint.shader = RadialGradient(w * 0.44f, h * 0.50f, w * 0.36f, spotColor, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, tintPaint)
        tintPaint.shader = null

        // 4. Translucent slanted diagonal light bands + delicate speed-lines
        val skew = h * 0.42f
        val primaryBandColor = when (style) {
            Style.SKYLINE_BLUE -> 0x331D5EE6
            Style.ARMORY_TEAL -> 0x1E2EE8D6
            Style.LOBBY_NAVY -> 0x183B5BFF
        }
        drawSlantedBand(canvas, w * 0.22f, w * 0.56f, skew, h, primaryBandColor)
        drawSlantedBand(canvas, w * 0.59f, w * 0.65f, skew, h, 0x24388BFF)
        drawSlantedBand(canvas, w * 0.68f, w * 0.72f, skew, h, 0x1A68B5FF)

        linePaint.color = if (style == Style.ARMORY_TEAL) 0x223FE0D0 else 0x2AFFFFFF
        val baseStart = w * 0.46f
        for (i in 0 until 8) {
            val ox = baseStart + i * 16f
            canvas.drawLine(ox + skew, 0f, ox, h, linePaint)
        }
    }

    private fun drawSlantedBand(canvas: Canvas, leftBot: Float, rightBot: Float, skew: Float, h: Float, color: Int) {
        bandPaint.color = color
        bandPath.reset()
        bandPath.moveTo(leftBot + skew, 0f)
        bandPath.lineTo(rightBot + skew, 0f)
        bandPath.lineTo(rightBot, h)
        bandPath.lineTo(leftBot, h)
        bandPath.close()
        canvas.drawPath(bandPath, bandPaint)
    }
}
