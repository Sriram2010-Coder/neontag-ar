package com.neontag.ar.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import com.neontag.ar.R
import com.neontag.ar.model.SkinCatalog
import com.neontag.ar.model.WeaponType
import com.neontag.ar.model.WeaponUpgrades
import kotlin.math.sin

object WeaponArtwork {

    private var ak47Bitmap: Bitmap? = null
    private var m4a1Bitmap: Bitmap? = null
    private var mp5Bitmap: Bitmap? = null
    private var deagleBitmap: Bitmap? = null
    private var droneBitmap: Bitmap? = null
    private var bossDroneBitmap: Bitmap? = null

    fun ensureLoaded(context: Context) {
        if (ak47Bitmap == null) {
            ak47Bitmap = BitmapFactory.decodeResource(context.resources, R.drawable.weapon_ak47)
        }
        if (m4a1Bitmap == null) {
            m4a1Bitmap = BitmapFactory.decodeResource(context.resources, R.drawable.weapon_pulse_rifle)
        }
        if (mp5Bitmap == null) {
            mp5Bitmap = BitmapFactory.decodeResource(context.resources, R.drawable.weapon_mp5)
        }
        if (deagleBitmap == null) {
            deagleBitmap = BitmapFactory.decodeResource(context.resources, R.drawable.weapon_rail_pistol)
        }
        if (droneBitmap == null) {
            droneBitmap = BitmapFactory.decodeResource(context.resources, R.drawable.enemy_drone)
        }
        if (bossDroneBitmap == null) {
            bossDroneBitmap = BitmapFactory.decodeResource(context.resources, R.drawable.enemy_boss_drone)
        }
    }

    fun getDroneBitmap(context: Context, isBoss: Boolean): Bitmap? {
        ensureLoaded(context)
        return if (isBoss) bossDroneBitmap else droneBitmap
    }

    private fun baseBitmapFor(weapon: WeaponType): Bitmap? {
        return when (weapon) {
            WeaponType.AK47 -> ak47Bitmap
            WeaponType.M4A1, WeaponType.SCAR_H, WeaponType.AWP -> m4a1Bitmap
            WeaponType.MP5, WeaponType.P90, WeaponType.SPAS_12 -> mp5Bitmap
            WeaponType.DEAGLE_50 -> deagleBitmap
        }
    }

    /**
     * Gives each real-name weapon variant its signature factory finish
     * (e.g. SCAR-H = FDE Desert Tan, AWP = Arctic Olive Green, SPAS-12 = Gunmetal Steel).
     */
    private fun variantTintHex(weapon: WeaponType): Int? = when (weapon) {
        WeaponType.SCAR_H -> 0xFFD4B07A.toInt()   // FDE Tactical Tan
        WeaponType.AWP -> 0xFF6B8E5B.toInt()      // Arctic Warfare Olive
        WeaponType.SPAS_12 -> 0xFF788496.toInt()  // Heavy Brushed Steel
        WeaponType.P90 -> 0xFF5385A6.toInt()      // Slate Tactical Blue
        else -> null
    }

    fun drawWeaponProfile(
        context: Context,
        canvas: Canvas,
        weapon: WeaponType,
        skinId: String,
        rect: RectF,
        upgrades: WeaponUpgrades = WeaponUpgrades(),
        flipHorizontal: Boolean = false,
        showAura: Boolean = true
    ) {
        ensureLoaded(context)
        val bmp = baseBitmapFor(weapon) ?: return

        val skin = SkinCatalog.byId(skinId)
        val accent = skin.primaryColorHex.toInt()

        // Slight proportion stretch for shotgun/sniper silhouettes
        val aspectAdjust = when (weapon) {
            WeaponType.AWP -> 1.18f
            WeaponType.SPAS_12 -> 1.08f
            WeaponType.P90 -> 0.88f
            else -> 1.0f
        }
        val bmpRatio = (bmp.width.toFloat() / bmp.height.coerceAtLeast(1)) * aspectAdjust
        val rectRatio = rect.width() / rect.height().coerceAtLeast(1f)
        val drawW: Float
        val drawH: Float
        if (bmpRatio > rectRatio) {
            drawW = rect.width()
            drawH = drawW / bmpRatio
        } else {
            drawH = rect.height()
            drawW = drawH * bmpRatio
        }

        val cx = rect.centerX()
        val cy = rect.centerY()
        val dst = RectF(cx - drawW * 0.5f, cy - drawH * 0.5f, cx + drawW * 0.5f, cy + drawH * 0.5f)

        if (showAura) {
            val auraColor = variantTintHex(weapon) ?: accent
            val auraPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    cx,
                    cy,
                    maxOf(drawW, drawH) * 0.45f,
                    (auraColor and 0x00FFFFFF) or 0x38000000,
                    Color.TRANSPARENT,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawCircle(cx, cy, maxOf(drawW, drawH) * 0.45f, auraPaint)
        }

        val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val tintHex = if (skinId != "neon_cyan") accent else variantTintHex(weapon)
        if (tintHex != null) {
            val r = ((tintHex shr 16) and 0xFF) / 255f
            val g = ((tintHex shr 8) and 0xFF) / 255f
            val b = (tintHex and 0xFF) / 255f
            val cm = ColorMatrix(
                floatArrayOf(
                    0.72f + r * 0.48f, 0f, 0f, 0f, 0f,
                    0f, 0.72f + g * 0.48f, 0f, 0f, 0f,
                    0f, 0f, 0.72f + b * 0.48f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            imgPaint.colorFilter = ColorMatrixColorFilter(cm)
        }

        canvas.save()
        if (flipHorizontal) {
            canvas.scale(-1f, 1f, cx, cy)
        }
        canvas.drawBitmap(bmp, null, dst, imgPaint)
        canvas.restore()
    }
}

class WeaponShowcaseView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var weapon: WeaponType = WeaponType.AK47
        set(value) {
            field = value
            invalidate()
        }
    var skinId: String = "neon_cyan"
        set(value) {
            field = value
            invalidate()
        }
    var upgrades: WeaponUpgrades = WeaponUpgrades()
        set(value) {
            field = value
            invalidate()
        }
    var bobbing: Boolean = true
    var flipHorizontal: Boolean = false

    private val rect = RectF()
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val startTime = System.currentTimeMillis()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val phase = (System.currentTimeMillis() - startTime) / 1000f
        val bobY = if (bobbing) sin(phase * 1.9f) * 7f else 0f

        if (bobbing && h > 120f) {
            val spread = 0.28f - bobY * 0.004f
            shadowPaint.shader = RadialGradient(
                w * 0.5f, h * 0.85f, w * spread,
                0x66000000, Color.TRANSPARENT, Shader.TileMode.CLAMP
            )
            canvas.save()
            canvas.scale(1f, 0.22f, w * 0.5f, h * 0.85f)
            canvas.drawCircle(w * 0.5f, h * 0.85f, w * spread, shadowPaint)
            canvas.restore()
        }

        val padX = w * 0.04f
        val padY = h * 0.06f
        rect.set(padX, padY + bobY, w - padX, h - padY + bobY)
        WeaponArtwork.drawWeaponProfile(context, canvas, weapon, skinId, rect, upgrades, flipHorizontal, showAura = bobbing)

        if (bobbing && isAttachedToWindow) {
            postInvalidateDelayed(32L)
        }
    }
}
