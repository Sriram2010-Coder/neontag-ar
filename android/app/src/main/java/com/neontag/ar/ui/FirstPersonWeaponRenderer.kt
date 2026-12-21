package com.neontag.ar.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.neontag.ar.model.WeaponType
import kotlin.math.cos
import kotlin.math.sin

/**
 * Renders true first-person, bottom-center anchored tactical gloved hands gripping
 * every weapon straight down the barrel toward the center reticle — matching the
 * framing, thumb/knuckle armor plates, rear-sight ADS alignment, recoil blowback,
 * and reload tilt of Light Wars AR V8.0.4.
 */
object FirstPersonWeaponRenderer {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val path = Path()
    private val rect = RectF()

    fun draw(
        canvas: Canvas,
        w: Float,
        h: Float,
        weapon: WeaponType,
        accentColor: Int,
        aimProgress: Float,
        reloadProgress: Float,
        recoilNorm: Float, // 1f right at shot, decays to 0f
        elapsedSec: Float,
        gyroRollDeg: Float,
        isMuzzleFlashing: Boolean,
        hideFlashes: Boolean
    ) {
        val isPistol = weapon == WeaponType.DEAGLE_50
        val isSniper = weapon == WeaponType.AWP
        val isAk = weapon == WeaponType.AK47
        val isTan = weapon == WeaponType.SCAR_H
        val isShotgun = weapon == WeaponType.SPAS_12
        val isCompact = weapon == WeaponType.MP5 || weapon == WeaponType.P90

        // Gentle breathing sway + gyroscope roll counter-tilt
        val breathScale = 1f - aimProgress * 0.72f
        val swayX = sin(elapsedSec * 1.45f) * 7f * breathScale
        val swayY = cos(elapsedSec * 2.9f) * 5.5f * breathScale
        val tiltFromGyro = (gyroRollDeg * 0.22f).coerceIn(-6f, 6f) * (1f - aimProgress * 0.65f)

        // Hip-fire sits slightly right of center; ADS locks dead-center onto the reticle!
        val cx = w * 0.5f
        val cy = h * 0.5f
        val hipX = if (isPistol) cx + w * 0.055f else cx + w * 0.085f
        val hipY = h * 0.99f
        val adsX = cx
        val adsY = if (isPistol) cy + h * 0.305f else cy + h * 0.335f

        val reloadDipY = reloadProgress * h * 0.24f
        val reloadRollDeg = reloadProgress * -28f
        val recoilPushY = recoilNorm * (if (isShotgun) 52f else if (isSniper) 62f else if (isPistol) 34f else 24f)
        val recoilPitchDeg = recoilNorm * (if (isPistol) 4.2f else 2.2f)

        val anchorX = lerp(hipX, adsX, aimProgress) + swayX
        val anchorY = lerp(hipY, adsY, aimProgress) + swayY + reloadDipY + recoilPushY

        val baseUnit = minOf(w, h) / 720f
        val scale = baseUnit * lerp(if (isPistol) 1.14f else 1.24f, if (isPistol) 1.32f else 1.38f, aimProgress) *
            (1f + recoilNorm * 0.055f)

        // Color palette per weapon
        val metalDark = when {
            isTan -> 0xFF6B5D46.toInt()
            isSniper -> 0xFF2B3732.toInt()
            else -> 0xFF1D222B.toInt()
        }
        val metalMid = when {
            isTan -> 0xFF9C8966.toInt()
            isAk -> 0xFF3A404B.toInt()
            isSniper -> 0xFF3F5249.toInt()
            else -> 0xFF323946.toInt()
        }
        val metalHi = when {
            isTan -> 0xFFCDB991.toInt()
            else -> 0xFF6E7A8E.toInt()
        }
        val woodOrTrim = when {
            isAk -> 0xFF7C4422.toInt()
            isPistol -> 0xFFD99852.toInt() // Iconic copper-gold hammer/trim
            else -> accentColor
        }

        // 1. Subtle muzzle flash illuminating behind/above the barrel tip
        if (isMuzzleFlashing && !hideFlashes) {
            val flashY = if (isPistol) anchorY - 300f * scale else anchorY - 365f * scale
            val flashX = anchorX
            val flashR = (if (isShotgun) 150f else 108f) * scale
            fill.shader = RadialGradient(
                flashX, flashY, flashR,
                intArrayOf(0xFFFFFFFF.toInt(), 0xCCFFD97D.toInt(), 0x44FF7B00.toInt(), Color.TRANSPARENT),
                floatArrayOf(0f, 0.25f, 0.6f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(flashX, flashY, flashR, fill)
            fill.shader = null
        }

        canvas.save()
        canvas.translate(anchorX, anchorY)
        canvas.rotate(tiltFromGyro + reloadRollDeg + recoilPitchDeg * 0.25f)
        canvas.scale(scale, scale)

        // 2. Forearm / Wrist Cuffs & Rear Support Shadows
        drawLeftSupportArm(canvas, isPistol, reloadProgress, isMuzzleFlashing && !hideFlashes)
        drawRightFiringForearm(canvas, isMuzzleFlashing && !hideFlashes)

        // 3. Weapon Rear-Perspective Body (pointing dead-forward into the screen!)
        if (isPistol) {
            drawRearPistol(canvas, metalDark, metalMid, metalHi, woodOrTrim, recoilNorm, accentColor, aimProgress)
        } else {
            drawRearRifle(
                canvas = canvas,
                metalDark = metalDark,
                metalMid = metalMid,
                metalHi = metalHi,
                trimColor = woodOrTrim,
                accentColor = accentColor,
                isAk = isAk,
                isSniper = isSniper,
                isCompact = isCompact,
                isShotgun = isShotgun,
                recoilNorm = recoilNorm,
                aimProgress = aimProgress
            )
        }

        // 4. Foreground Tactical Gloved Hands (anatomical grip wrapping the weapon!)
        drawRightGlovedHand(canvas, isPistol, isMuzzleFlashing && !hideFlashes)
        if (!isPistol) {
            drawLeftGripHand(canvas, reloadProgress, isMuzzleFlashing && !hideFlashes)
        } else {
            drawLeftCuppingHand(canvas, reloadProgress, isMuzzleFlashing && !hideFlashes)
        }

        canvas.restore()
    }

    private fun drawRearPistol(
        canvas: Canvas,
        dark: Int,
        mid: Int,
        hi: Int,
        copper: Int,
        recoilNorm: Float,
        accent: Int,
        aimProgress: Float
    ) {
        val slideKick = recoilNorm * 26f

        // Lower polymer grip frame
        fill.shader = LinearGradient(-44f, -150f, 44f, 40f, mid, dark, Shader.TileMode.CLAMP)
        path.reset()
        path.moveTo(-36f, -195f)
        path.lineTo(36f, -195f)
        path.lineTo(44f, -100f)
        path.lineTo(38f, 95f)
        path.lineTo(-38f, 95f)
        path.lineTo(-44f, -100f)
        path.close()
        canvas.drawPath(path, fill)
        fill.shader = null

        // Dog-tag charm hanging on left rail (classic tactical touch)
        canvas.save()
        canvas.translate(-52f, -208f)
        canvas.rotate(-14f + recoilNorm * 18f)
        fill.color = 0xFF8C97A8.toInt()
        rect.set(-10f, 0f, 10f, 30f)
        canvas.drawRoundRect(rect, 3f, 3f, fill)
        stroke.color = 0xFF3E4654.toInt()
        stroke.strokeWidth = 2f
        canvas.drawRoundRect(rect, 3f, 3f, stroke)
        canvas.restore()

        // Forward barrel / muzzle tapering into 1-point perspective toward reticle
        fill.shader = LinearGradient(-28f, -355f, 28f, -230f, hi, dark, Shader.TileMode.CLAMP)
        path.reset()
        path.moveTo(-18f, -365f + slideKick * 0.4f)
        path.lineTo(18f, -365f + slideKick * 0.4f)
        path.lineTo(34f, -225f + slideKick * 0.7f)
        path.lineTo(-34f, -225f + slideKick * 0.7f)
        path.close()
        canvas.drawPath(path, fill)
        fill.shader = null

        // Rear heavy chamfered slide body (kicks back sharply on shot!)
        val sy = slideKick
        fill.shader = LinearGradient(0f, -295f + sy, 0f, -170f + sy, mid, dark, Shader.TileMode.CLAMP)
        path.reset()
        path.moveTo(-31f, -278f + sy)
        path.lineTo(31f, -278f + sy)
        path.lineTo(42f, -245f + sy)
        path.lineTo(42f, -168f + sy)
        path.lineTo(-42f, -168f + sy)
        path.lineTo(-42f, -245f + sy)
        path.close()
        canvas.drawPath(path, fill)
        fill.shader = null

        // Crisp beveled top edge highlight
        stroke.color = hi
        stroke.strokeWidth = 2.4f
        path.reset()
        path.moveTo(-30f, -276f + sy)
        path.lineTo(30f, -276f + sy)
        path.lineTo(41f, -245f + sy)
        canvas.drawPath(path, stroke)

        // Slide serration ribs (left & right)
        stroke.color = 0xFF0E1117.toInt()
        stroke.strokeWidth = 2.5f
        for (i in 0..4) {
            val ry = -238f + i * 11f + sy
            canvas.drawLine(-41f, ry, -29f, ry + 3f, stroke)
            canvas.drawLine(29f, ry + 3f, 41f, ry, stroke)
        }

        // Slide backplate recess + striker channel
        fill.color = 0xFF10131A.toInt()
        rect.set(-24f, -238f + sy, 24f, -184f + sy)
        canvas.drawRoundRect(rect, 4f, 4f, fill)
        fill.color = 0xFF2E3542.toInt()
        canvas.drawCircle(0f, -206f + sy, 6.5f, fill)

        // Iconic copper-gold hammer & beavertail spur (matches Light Wars V8.0.4!)
        fill.shader = LinearGradient(-16f, -186f + sy, 16f, -110f + sy, 0xFFF2BC7A.toInt(), copper, Shader.TileMode.CLAMP)
        path.reset()
        path.moveTo(-14f, -186f + sy)
        path.lineTo(14f, -186f + sy)
        path.lineTo(18f, -126f + sy)
        path.lineTo(-18f, -126f + sy)
        path.close()
        canvas.drawPath(path, fill)
        fill.shader = null
        // Beavertail shadow seam
        stroke.color = 0xFF5E3916.toInt()
        stroke.strokeWidth = 2f
        canvas.drawLine(-13f, -162f + sy, 13f, -162f + sy, stroke)

        // Rear U-notch iron sight (left/right ears + glowing tritium dots!)
        fill.color = 0xFF151922.toInt()
        // Left ear
        rect.set(-34f, -294f + sy, -10f, -268f + sy)
        canvas.drawRoundRect(rect, 3f, 3f, fill)
        // Right ear
        rect.set(10f, -294f + sy, 34f, -268f + sy)
        canvas.drawRoundRect(rect, 3f, 3f, fill)
        // Tritium sight dots (subtle aqua/white)
        fill.color = if (aimProgress > 0.5f) 0xFF69F0AE.toInt() else 0xFFD9E6F2.toInt()
        canvas.drawCircle(-22f, -281f + sy, 3.3f, fill)
        canvas.drawCircle(22f, -281f + sy, 3.3f, fill)
        // Front sight post centered inside notch
        fill.color = accent
        rect.set(-3.5f, -350f + sy * 0.4f, 3.5f, -330f + sy * 0.4f)
        canvas.drawRect(rect, fill)
    }

    private fun drawRearRifle(
        canvas: Canvas,
        metalDark: Int,
        metalMid: Int,
        metalHi: Int,
        trimColor: Int,
        accentColor: Int,
        isAk: Boolean,
        isSniper: Boolean,
        isCompact: Boolean,
        isShotgun: Boolean,
        recoilNorm: Float,
        aimProgress: Float
    ) {
        val kick = recoilNorm * 22f

        // Forward barrel & handguard tapering straight into center reticle
        val barrelTopY = if (isCompact) -345f else if (isSniper) -420f else -390f
        fill.shader = LinearGradient(-48f, barrelTopY, 48f, -210f, metalHi, metalDark, Shader.TileMode.CLAMP)
        path.reset()
        path.moveTo(-22f, barrelTopY + kick * 0.4f)
        path.lineTo(22f, barrelTopY + kick * 0.4f)
        path.lineTo(52f, -215f + kick * 0.7f)
        path.lineTo(-52f, -215f + kick * 0.7f)
        path.close()
        canvas.drawPath(path, fill)
        fill.shader = null

        // Warm wood handguard panels on AK-47
        if (isAk) {
            fill.color = trimColor
            path.reset()
            path.moveTo(-26f, -338f + kick * 0.5f)
            path.lineTo(26f, -338f + kick * 0.5f)
            path.lineTo(44f, -255f + kick * 0.7f)
            path.lineTo(-44f, -255f + kick * 0.7f)
            path.close()
            canvas.drawPath(path, fill)
        }

        // Converging Picatinny top rail ribs
        fill.color = 0xFF141820.toInt()
        path.reset()
        path.moveTo(-12f, barrelTopY + 12f + kick * 0.4f)
        path.lineTo(12f, barrelTopY + 12f + kick * 0.4f)
        path.lineTo(28f, -210f + kick * 0.75f)
        path.lineTo(-28f, -210f + kick * 0.75f)
        path.close()
        canvas.drawPath(path, fill)
        stroke.color = metalHi
        stroke.strokeWidth = 2f
        for (i in 0..6) {
            val t = i / 6f
            val ry = lerp(barrelTopY + 18f, -218f, t) + kick * 0.55f
            val hw = lerp(11f, 27f, t)
            canvas.drawLine(-hw, ry, hw, ry, stroke)
        }

        // Upper receiver block
        fill.shader = LinearGradient(0f, -255f + kick, 0f, -120f + kick, metalMid, metalDark, Shader.TileMode.CLAMP)
        path.reset()
        path.moveTo(-48f, -250f + kick)
        path.lineTo(48f, -250f + kick)
        path.lineTo(56f, -125f + kick)
        path.lineTo(-56f, -125f + kick)
        path.close()
        canvas.drawPath(path, fill)
        fill.shader = null

        // Receiver bevel highlight & dust cover contour
        stroke.color = metalHi
        stroke.strokeWidth = 2.5f
        canvas.drawLine(-46f, -248f + kick, 46f, -248f + kick, stroke)

        // Charging handle T-latch / rear bolt detail
        fill.color = 0xFF11151D.toInt()
        rect.set(-34f, -216f + kick, 34f, -196f + kick)
        canvas.drawRoundRect(rect, 5f, 5f, fill)

        // Buttstock comb / shoulder weld peaking at bottom
        fill.color = if (isAk) trimColor else metalDark
        path.reset()
        path.moveTo(-44f, -148f + kick)
        path.lineTo(44f, -148f + kick)
        path.lineTo(66f, 80f)
        path.lineTo(-66f, 80f)
        path.close()
        canvas.drawPath(path, fill)

        // Accent trim stripe along receiver
        fill.color = accentColor
        fill.alpha = 185
        canvas.drawRect(-42f, -162f + kick, -34f, -128f + kick, fill)
        canvas.drawRect(34f, -162f + kick, 42f, -128f + kick, fill)
        fill.alpha = 255

        // Mounted Optic / Reflex Sight Housing (aligns cleanly in ADS!)
        if (isSniper) {
            // Circular tactical sniper scope bell
            stroke.color = 0xFF171B24.toInt()
            stroke.strokeWidth = 14f
            canvas.drawCircle(0f, -290f + kick, 48f, stroke)
            stroke.color = metalHi
            stroke.strokeWidth = 2.5f
            canvas.drawCircle(0f, -290f + kick, 53f, stroke)
            fill.color = 0x331B3A4B
            canvas.drawCircle(0f, -290f + kick, 42f, fill)
        } else {
            // Compact holographic / reflex hood on top rail
            val hw = if (isShotgun) 38f else 44f
            val hh = 34f
            val oy = -275f + kick
            rect.set(-hw, oy - hh, hw, oy + 6f)
            fill.color = 0x22143248
            canvas.drawRoundRect(rect, 8f, 8f, fill)
            stroke.color = 0xFF191E29.toInt()
            stroke.strokeWidth = 8.5f
            canvas.drawRoundRect(rect, 8f, 8f, stroke)
            stroke.color = metalHi
            stroke.strokeWidth = 1.8f
            canvas.drawRoundRect(rect, 8f, 8f, stroke)
            // Tiny crisp red reflex dot inside lens (visible when aiming)
            if (aimProgress > 0.2f) {
                fill.color = 0xFFFF2A6D.toInt()
                fill.alpha = (aimProgress * 240).toInt()
                canvas.drawCircle(0f, oy - hh * 0.46f, 4.2f, fill)
                fill.alpha = 255
            }
        }
    }

    private fun drawRightFiringForearm(canvas: Canvas, flashLight: Boolean) {
        val sleeveTop = if (flashLight) 0xFF3E4554.toInt() else 0xFF20252E.toInt()
        fill.shader = LinearGradient(25f, -30f, 155f, 180f, sleeveTop, 0xFF0E1117.toInt(), Shader.TileMode.CLAMP)
        path.reset()
        path.moveTo(22f, -15f)
        path.lineTo(132f, 20f)
        path.lineTo(220f, 230f)
        path.lineTo(68f, 230f)
        path.close()
        canvas.drawPath(path, fill)
        fill.shader = null
    }

    private fun drawLeftSupportArm(canvas: Canvas, isPistol: Boolean, reloadProgress: Float, flashLight: Boolean) {
        val dipY = reloadProgress * 120f
        val sleeveTop = if (flashLight) 0xFF39414E.toInt() else 0xFF1C212A.toInt()
        val startX = if (isPistol) -28f else -46f
        fill.shader = LinearGradient(-160f, -20f + dipY, -25f, 180f + dipY, sleeveTop, 0xFF0D1016.toInt(), Shader.TileMode.CLAMP)
        path.reset()
        path.moveTo(startX, -28f + dipY)
        path.lineTo(-148f, 10f + dipY)
        path.lineTo(-240f, 230f + dipY)
        path.lineTo(-82f, 230f + dipY)
        path.close()
        canvas.drawPath(path, fill)
        fill.shader = null
    }

    /**
     * Right tactical glove wrapping around the pistol grip with signature gunmetal
     * thumb/knuckle armor plate (matching Light Wars V8.0.4!).
     */
    private fun drawRightGlovedHand(canvas: Canvas, isPistol: Boolean, flashLight: Boolean) {
        val baseDark = if (flashLight) 0xFF2D333F.toInt() else 0xFF171B22.toInt()
        val baseLight = if (flashLight) 0xFF566073.toInt() else 0xFF303642.toInt()

        // Main palm & wrapped fingers mass
        fill.shader = LinearGradient(-10f, -185f, 118f, 65f, baseLight, baseDark, Shader.TileMode.CLAMP)
        path.reset()
        path.moveTo(-24f, -158f)
        path.cubicTo(32f, -172f, 82f, -142f, 102f, -72f)
        path.cubicTo(118f, -12f, 112f, 52f, 82f, 115f)
        path.lineTo(-22f, 115f)
        path.cubicTo(-42f, 40f, -38f, -68f, -24f, -158f)
        path.close()
        canvas.drawPath(path, fill)
        fill.shader = null

        // Leather glove stitch seam & knuckle contour lines
        stroke.color = 0xFF475061.toInt()
        stroke.strokeWidth = 2.2f
        canvas.drawLine(14f, -110f, 68f, -78f, stroke)
        canvas.drawLine(18f, -64f, 76f, -34f, stroke)
        canvas.drawLine(24f, -16f, 82f, 10f, stroke)

        // Metallic brushed titanium knuckle plate (iconic Light Wars V8.0.4 detail!)
        fill.shader = LinearGradient(28f, -138f, 76f, -84f, 0xFFBAC6D9.toInt(), 0xFF4F5A6E.toInt(), Shader.TileMode.CLAMP)
        path.reset()
        path.moveTo(22f, -128f)
        path.lineTo(62f, -118f)
        path.lineTo(74f, -78f)
        path.lineTo(36f, -70f)
        path.lineTo(18f, -98f)
        path.close()
        canvas.drawPath(path, fill)
        fill.shader = null
        stroke.color = 0xFF232934.toInt()
        stroke.strokeWidth = 2f
        canvas.drawPath(path, stroke)

        // Right thumb curving up beside the slide / receiver
        fill.shader = LinearGradient(-14f, -182f, 18f, -126f, baseLight, baseDark, Shader.TileMode.CLAMP)
        rect.set(-4f, -184f, 26f, -116f)
        canvas.drawRoundRect(rect, 12f, 12f, fill)
        fill.shader = null
        stroke.color = 0xFF4A5366.toInt()
        stroke.strokeWidth = 1.6f
        canvas.drawRoundRect(rect, 12f, 12f, stroke)

        // Subtle rim highlight along top of glove when firing
        if (flashLight && !isPistol) {
            stroke.color = 0xCCFFD97D.toInt()
            stroke.strokeWidth = 3f
            canvas.drawLine(-10f, -162f, 52f, -146f, stroke)
        }
    }

    /**
     * Left tactical glove cupping underneath the pistol grip (classic two-handed Weaver/isosceles grip).
     */
    private fun drawLeftCuppingHand(canvas: Canvas, reloadProgress: Float, flashLight: Boolean) {
        val dipY = reloadProgress * 135f
        val baseDark = if (flashLight) 0xFF282E3A.toInt() else 0xFF151920.toInt()
        val baseLight = if (flashLight) 0xFF535D70.toInt() else 0xFF2E3440.toInt()

        fill.shader = LinearGradient(-115f, -148f + dipY, -6f, 80f + dipY, baseLight, baseDark, Shader.TileMode.CLAMP)
        path.reset()
        path.moveTo(-18f, -146f + dipY)
        path.cubicTo(-64f, -158f + dipY, -106f, -124f + dipY, -118f, -54f + dipY)
        path.cubicTo(-128f, 4f + dipY, -114f, 65f + dipY, -82f, 120f + dipY)
        path.lineTo(-10f, 120f + dipY)
        path.cubicTo(-2f, 40f + dipY, -6f, -68f + dipY, -18f, -146f + dipY)
        path.close()
        canvas.drawPath(path, fill)
        fill.shader = null

        // Brushed steel left thumb-armor plate (iconic left-hand reflection!)
        fill.shader = LinearGradient(-86f, -138f + dipY, -34f, -72f + dipY, 0xFFB8C4D8.toInt(), 0xFF475266.toInt(), Shader.TileMode.CLAMP)
        path.reset()
        path.moveTo(-78f, -126f + dipY)
        path.lineTo(-34f, -138f + dipY)
        path.lineTo(-28f, -86f + dipY)
        path.lineTo(-68f, -72f + dipY)
        path.close()
        canvas.drawPath(path, fill)
        fill.shader = null
        stroke.color = 0xFF212630.toInt()
        stroke.strokeWidth = 2f
        canvas.drawPath(path, stroke)

        // Left thumb resting forward along receiver edge
        fill.shader = LinearGradient(-46f, -192f + dipY, -14f, -120f + dipY, baseLight, baseDark, Shader.TileMode.CLAMP)
        rect.set(-48f, -192f + dipY, -20f, -122f + dipY)
        canvas.drawRoundRect(rect, 11f, 11f, fill)
        fill.shader = null
    }

    /**
     * Left support glove cupping under a rifle/SMG/shotgun handguard.
     */
    private fun drawLeftGripHand(canvas: Canvas, reloadProgress: Float, flashLight: Boolean) {
        val dipY = reloadProgress * 150f
        val baseDark = if (flashLight) 0xFF29303C.toInt() else 0xFF151920.toInt()
        val baseLight = if (flashLight) 0xFF566175.toInt() else 0xFF2E3542.toInt()

        fill.shader = LinearGradient(-122f, -190f + dipY, -20f, 35f + dipY, baseLight, baseDark, Shader.TileMode.CLAMP)
        path.reset()
        path.moveTo(-40f, -196f + dipY)
        path.cubicTo(-82f, -204f + dipY, -120f, -168f + dipY, -126f, -96f + dipY)
        path.cubicTo(-130f, -20f + dipY, -108f, 45f + dipY, -74f, 105f + dipY)
        path.lineTo(-28f, 105f + dipY)
        path.cubicTo(-26f, 20f + dipY, -26f, -108f + dipY, -40f, -196f + dipY)
        path.close()
        canvas.drawPath(path, fill)
        fill.shader = null

        // Gunmetal knuckle pad on support hand
        fill.shader = LinearGradient(-92f, -165f + dipY, -46f, -110f + dipY, 0xFFB0BCD0.toInt(), 0xFF455064.toInt(), Shader.TileMode.CLAMP)
        rect.set(-88f, -158f + dipY, -46f, -112f + dipY)
        canvas.drawRoundRect(rect, 10f, 10f, fill)
        fill.shader = null
        stroke.color = 0xFF212630.toInt()
        stroke.strokeWidth = 2f
        canvas.drawRoundRect(rect, 10f, 10f, stroke)

        // Thumb wrapping C-clamp over side of handguard
        fill.color = baseLight
        rect.set(-56f, -214f + dipY, -28f, -160f + dipY)
        canvas.drawRoundRect(rect, 10f, 10f, fill)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t.coerceIn(0f, 1f)
}
