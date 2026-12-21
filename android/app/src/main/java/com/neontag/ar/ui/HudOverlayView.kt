package com.neontag.ar.ui

import android.content.Context
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import com.neontag.ar.engine.DroneEntity
import com.neontag.ar.engine.GyroMath
import com.neontag.ar.engine.Orientation3DoF
import com.neontag.ar.engine.Pose6DoF
import com.neontag.ar.model.SkinCatalog
import com.neontag.ar.model.WeaponType
import com.neontag.ar.model.WeaponUpgrades
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

data class HudTargetBox(
    val rect: RectF,
    val label: String,
    val isValidTeamTarget: Boolean,
    val headRect: RectF? = null,
    val torsoRect: RectF? = null
)

private data class SparkParticle(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var life: Float,
    val maxLife: Float,
    val color: Int,
    val size: Float
)

private data class FloatingText(
    var x: Float,
    var y: Float,
    val text: String,
    val color: Int,
    var life: Float,
    val maxLife: Float,
    val textSize: Float = 40f
)

class HudOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val hitFlashFilter = ColorMatrixColorFilter(
        ColorMatrix(
            floatArrayOf(
                1.4f, 0f, 0f, 0f, 70f,
                0f, 1.1f, 0f, 0f, 50f,
                0f, 0f, 1.1f, 0f, 50f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )
    private val reticlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 24f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    }
    private val popupPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFD166.toInt()
        textSize = 42f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC)
        setShadowLayer(8f, 0f, 2f, 0xEE000000.toInt())
    }
    private val meterLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 24f
        textAlign = Paint.Align.LEFT
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        setShadowLayer(5f, 0f, 1f, 0xDD000000.toInt())
    }
    private val beamPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 7f
        strokeCap = Paint.Cap.ROUND
    }
    private val hitMarkerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFD166.toInt()
        strokeWidth = 6f
        strokeCap = Paint.Cap.ROUND
    }
    private val blindPaint = Paint().apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tempRect = RectF()
    private val arrowPath = Path()
    private val camera3d = Camera()
    private val matrix3d = Matrix()

    private val sparks = mutableListOf<SparkParticle>()
    private val popups = mutableListOf<FloatingText>()
    private val startTime = System.currentTimeMillis()
    private var lastFrameMs = startTime
    private var enterScanEndMs = startTime + 680L

    var pose6DoF = Pose6DoF(0f, 0f, 0f)
    var orientation: Orientation3DoF
        get() = pose6DoF.toOrientation()
        set(value) {
            pose6DoF = pose6DoF.copy(yawDeg = value.yawDeg, pitchDeg = value.pitchDeg, rollDeg = value.rollDeg)
        }

    var drones: List<DroneEntity> = emptyList()
    var targetBoxes: List<HudTargetBox> = emptyList()
    var reticleRadiusPx: Float = 64f
    var isAiming: Boolean = false
    var isReloading: Boolean = false
    var equippedWeapon: WeaponType = WeaponType.AK47
    var equippedSkinId: String = "neon_cyan"
    var weaponUpgrades: WeaponUpgrades = WeaponUpgrades()

    var playerHp: Int = 100
    var playerMaxHp: Int = 100
    var playerShield: Int = 50
    var playerMaxShield: Int = 50
    var ammo: Int = 30
    var maxAmmo: Int = 30
    var heat: Float = 0f
    var isOverheated: Boolean = false
    var isEliminated: Boolean = false
    var hideFlashes: Boolean = false
    var liteMode: Boolean = false

    private var aimProgress: Float = 0f
    private var reloadProgress: Float = 0f

    private var beamUntilMs: Long = 0L
    private var hitMarkerUntilMs: Long = 0L
    private var hitMarkerIsHeadshot: Boolean = false
    private var hitMarkerIsKill: Boolean = false
    private var blindUntilMs: Long = 0L
    private var damageEdgeUntilMs: Long = 0L
    private var enemyLaserUntilMs: Long = 0L
    private var fireTimeMs: Long = 0L
    private var victoryBannerText: String? = null
    private var victoryBannerSub: String? = null
    private var victoryBannerUntilMs: Long = 0L

    fun triggerVictoryBanner(title: String, subtitle: String, durationMs: Long = 2200L) {
        victoryBannerText = title
        victoryBannerSub = subtitle
        victoryBannerUntilMs = System.currentTimeMillis() + durationMs
        invalidate()
    }

    fun triggerDamageEdge(damageAmount: Int = 0) {
        val now = System.currentTimeMillis()
        damageEdgeUntilMs = now + 420L
        enemyLaserUntilMs = now + 180L
        if (damageAmount > 0 && width > 0 && height > 0) {
            popups.add(
                FloatingText(
                    x = 128f + Random.nextFloat() * 30f,
                    y = height * 0.25f,
                    text = "-$damageAmount",
                    color = 0xFFFF3D5E.toInt(),
                    life = 0f,
                    maxLife = 0.9f,
                    textSize = 44f
                )
            )
        }
        invalidate()
    }

    fun triggerLaserBeam(skinId: String) {
        equippedSkinId = skinId
        val now = System.currentTimeMillis()
        fireTimeMs = now
        beamUntilMs = now + 95L
        invalidate()
    }

    fun triggerHitMarker(
        damageText: String? = null,
        screenX: Float = width * 0.5f,
        screenY: Float = height * 0.48f,
        isKill: Boolean = false,
        isHeadshot: Boolean = false
    ) {
        hitMarkerIsKill = isKill
        hitMarkerIsHeadshot = isHeadshot
        hitMarkerUntilMs = System.currentTimeMillis() + when {
            isKill -> 280L
            isHeadshot -> 250L
            else -> 180L
        }
        val sparkColor = when {
            isKill -> 0xFFFF6D00.toInt()
            isHeadshot -> 0xFF3FE0D0.toInt()
            else -> 0xFFFFD166.toInt()
        }
        spawnExplosionSparks(
            screenX,
            screenY,
            if (liteMode) (if (isKill) 10 else 5) else (if (isKill || isHeadshot) 28 else 12),
            sparkColor
        )
        if (damageText != null) {
            popups.add(
                FloatingText(
                    x = screenX + (Random.nextFloat() * 64f - 32f),
                    y = screenY - 30f,
                    text = if (isHeadshot && !isKill) "HEADSHOT $damageText" else damageText,
                    color = when {
                        damageText.startsWith("+") -> 0xFF00E676.toInt()
                        isKill -> 0xFFFF3D5E.toInt()
                        isHeadshot -> 0xFF3FE0D0.toInt()
                        else -> 0xFFFFD166.toInt()
                    },
                    life = 0f,
                    maxLife = if (isKill || isHeadshot) 1.0f else 0.72f,
                    textSize = if (isKill || isHeadshot) 48f else 38f
                )
            )
        }
        invalidate()
    }

    fun triggerBlindOverlay(untilMs: Long) {
        blindUntilMs = untilMs
        invalidate()
    }

    private fun spawnExplosionSparks(x: Float, y: Float, count: Int, baseColor: Int) {
        if (hideFlashes) return
        repeat(count) {
            val angle = Random.nextFloat() * 6.283f
            val speed = 130f + Random.nextFloat() * 380f
            val col = if (it % 3 == 0) 0xFFFFFFFF.toInt() else if (it % 2 == 0) 0xFFFFD166.toInt() else baseColor
            sparks.add(
                SparkParticle(
                    x = x,
                    y = y,
                    vx = cos(angle) * speed,
                    vy = sin(angle) * speed,
                    life = 0f,
                    maxLife = 0.28f + Random.nextFloat() * 0.34f,
                    color = col,
                    size = 4f + Random.nextFloat() * 6f
                )
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val now = System.currentTimeMillis()
        val dt = ((now - lastFrameMs).coerceIn(1L, 50L)) / 1000f
        lastFrameMs = now
        val elapsedSec = (now - startTime) / 1000f
        val cx = w * 0.5f
        val cy = h * 0.5f
        val skin = SkinCatalog.byId(equippedSkinId)
        val primaryColor = skin.primaryColorHex.toInt()

        val aimTarget = if (isAiming) 1f else 0f
        aimProgress += (aimTarget - aimProgress) * (dt * 11f).coerceIn(0f, 1f)
        val reloadTarget = if (isReloading) 1f else 0f
        reloadProgress += (reloadTarget - reloadProgress) * (dt * 10f).coerceIn(0f, 1f)

        // Subtle cinematic visor vignette
        vignettePaint.shader = RadialGradient(
            cx, cy, maxOf(w, h) * 0.68f,
            Color.TRANSPARENT, 0x7A060B16.toInt(), Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, vignettePaint)
        vignettePaint.shader = null

        if (isEliminated) {
            fillPaint.color = 0xAA0C111C.toInt()
            canvas.drawRect(0f, 0f, w, h, fillPaint)
        }

        // 1. LARGE 6DoF-Scaled Photorealistic Drones + Off-Screen Directional Threat Arrows
        val fovH = 65f - aimProgress * 22f
        val fovV = 42f - aimProgress * 14f
        var nearestLeftOffscreen = false
        var nearestRightOffscreen = false

        val projectedList = drones.mapIndexed { idx, drone ->
            Triple(
                idx,
                drone,
                GyroMath.project6DoFToScreen(
                    targetYawDeg = drone.yawDeg,
                    targetPitchDeg = drone.pitchDeg,
                    targetDistanceMeters = drone.distanceMeters,
                    pose = pose6DoF,
                    fovHorizontalDeg = fovH,
                    fovVerticalDeg = fovV,
                    screenWidthPx = w,
                    screenHeightPx = h
                )
            )
        }.sortedByDescending { it.third.distanceMeters } // Painter's algorithm: far drones first!

        for ((idx, drone, pt) in projectedList) {
            if (!pt.inFront) {
                if (pt.angleOffsetDeg < 0f) nearestLeftOffscreen = true else nearestRightOffscreen = true
                continue
            }
            val hoverY = sin(elapsedSec * 2.8f + idx * 1.4f) * 10f
            drawRealisticDrone(canvas, pt.x, pt.y + hoverY, pt.distanceMeters, drone, now)

            // Visible red enemy laser bolt firing toward player when attacked!
            if (now < enemyLaserUntilMs && idx == 0 && !hideFlashes) {
                beamPaint.color = 0xFFFF2A6D.toInt()
                beamPaint.strokeWidth = 9f
                beamPaint.alpha = 220
                canvas.drawLine(pt.x, pt.y + hoverY, cx, h * 0.92f, beamPaint)
                beamPaint.strokeWidth = 7f
            }
        }

        // Off-screen directional threat indicators + Light Wars V8.0.4 top-center "| LOOK RIGHT >" pill
        if (nearestLeftOffscreen) drawThreatArrow(canvas, 130f, cy, pointsLeft = true)
        if (nearestRightOffscreen) drawThreatArrow(canvas, w - 130f, cy, pointsLeft = false)
        if (nearestLeftOffscreen || nearestRightOffscreen) {
            val lookLabel = if (nearestLeftOffscreen && !nearestRightOffscreen) "< LOOK LEFT" else "LOOK RIGHT >"
            val pw = 230f
            val ph = 46f
            val px = cx - pw * 0.5f
            val py = 162f
            tempRect.set(px, py, px + pw, py + ph)
            fillPaint.color = 0xCC0E182B.toInt()
            canvas.drawRoundRect(tempRect, 6f, 6f, fillPaint)
            // Emerald left accent bar (signature Light Wars V8.0.4 indicator)
            fillPaint.color = 0xFF1EB963.toInt()
            canvas.drawRect(px, py + 7f, px + 5f, py + ph - 7f, fillPaint)
            textPaint.color = Color.WHITE
            textPaint.textSize = 23f
            canvas.drawText(lookLabel, cx + 2f, py + 31f, textPaint)
        }

        // 2. ML Kit PvP / Practice bounding boxes + anatomical HIT ZONES (HEAD / TORSO)
        for (box in targetBoxes) {
            val color = if (box.isValidTeamTarget) 0xFF00E676.toInt() else 0xAA9E9E9E.toInt()
            drawCornerBrackets(canvas, box.rect, color)
            if (box.isValidTeamTarget) {
                box.headRect?.let { hr ->
                    fillPaint.color = 0x263FE0D0
                    canvas.drawRect(hr, fillPaint)
                    strokePaint.color = 0xDD3FE0D0.toInt()
                    strokePaint.strokeWidth = 2.5f
                    canvas.drawRect(hr, strokePaint)
                }
                box.torsoRect?.let { tr ->
                    fillPaint.color = 0x1EFF3D5E
                    canvas.drawRect(tr, fillPaint)
                    strokePaint.color = 0xCCFF3D5E.toInt()
                    strokePaint.strokeWidth = 2.5f
                    canvas.drawRect(tr, strokePaint)
                }
            }
            // Overhead red chevron triangle + player/target tag
            val tagY = box.rect.top - 14f
            arrowPath.reset()
            arrowPath.moveTo(box.rect.centerX(), tagY + 8f)
            arrowPath.lineTo(box.rect.centerX() - 9f, tagY - 4f)
            arrowPath.lineTo(box.rect.centerX() + 9f, tagY - 4f)
            arrowPath.close()
            fillPaint.color = if (box.isValidTeamTarget) 0xFFFF2A6D.toInt() else 0x999E9E9E.toInt()
            canvas.drawPath(arrowPath, fillPaint)
            textPaint.color = color
            textPaint.textSize = 22f
            canvas.drawText(box.label, box.rect.centerX(), tagY - 12f, textPaint)
        }

        // 3. Dual-core laser beam shooting straight forward from barrel tip to reticle
        val recoilAge = now - fireTimeMs
        val recoilNorm = if (recoilAge in 0L..140L) (1f - recoilAge / 140f) else 0f
        val muzzleX = cx + (1f - aimProgress) * (w * 0.055f)
        val muzzleY = lerpFloat(h * 0.63f, cy + 8f, aimProgress)
        if (now < beamUntilMs) {
            beamPaint.color = primaryColor
            beamPaint.alpha = if (hideFlashes) 130 else 235
            canvas.drawLine(muzzleX, muzzleY, cx, cy, beamPaint)
            beamPaint.color = Color.WHITE
            beamPaint.strokeWidth = 3f
            canvas.drawLine(muzzleX, muzzleY, cx, cy, beamPaint)
            beamPaint.strokeWidth = 7f
        }

        // 4. First-Person Gloved Hands & Down-The-Barrel Weapon Viewmodel (Hip + ADS + Reload!)
        FirstPersonWeaponRenderer.draw(
            canvas = canvas,
            w = w,
            h = h,
            weapon = equippedWeapon,
            accentColor = primaryColor,
            aimProgress = aimProgress,
            reloadProgress = reloadProgress,
            recoilNorm = recoilNorm,
            elapsedSec = elapsedSec,
            gyroRollDeg = pose6DoF.rollDeg,
            isMuzzleFlashing = now < beamUntilMs,
            hideFlashes = hideFlashes
        )

        // 5. Crisp ADS Sight Alignment Ring (weapon already carries its own 3D sight/optic!)
        if (aimProgress > 0.35f) {
            drawAdsOpticOverlay(canvas, cx, cy, aimProgress)
        }

        // 6. Sparks & floating damage numbers
        val iter = sparks.iterator()
        while (iter.hasNext()) {
            val s = iter.next()
            s.life += dt
            if (s.life >= s.maxLife) {
                iter.remove()
                continue
            }
            s.x += s.vx * dt
            s.y += s.vy * dt
            s.vy += 320f * dt
            val a = ((1f - s.life / s.maxLife) * 255).toInt()
            fillPaint.color = s.color
            fillPaint.alpha = a
            canvas.drawCircle(s.x, s.y, s.size * (1f - s.life / s.maxLife * 0.5f), fillPaint)
        }
        fillPaint.alpha = 255

        val pIter = popups.iterator()
        while (pIter.hasNext()) {
            val p = pIter.next()
            p.life += dt
            if (p.life >= p.maxLife) {
                pIter.remove()
                continue
            }
            p.y -= 95f * dt
            val a = ((1f - p.life / p.maxLife) * 255).toInt()
            popupPaint.textSize = p.textSize
            popupPaint.color = p.color
            popupPaint.alpha = a
            canvas.drawText(p.text, p.x, p.y, popupPaint)
        }
        popupPaint.alpha = 255

        // 7. Crisp center reticle
        val fireSpread = if (recoilAge in 0L..140L) (1f - recoilAge / 140f) * 14f else 0f
        val r = (if (isAiming) reticleRadiusPx * 0.58f else reticleRadiusPx) + fireSpread
        reticlePaint.color = if (isAiming) 0xFFFF3D5E.toInt() else primaryColor
        reticlePaint.alpha = if (isAiming) 245 else 215
        canvas.drawCircle(cx, cy, r, reticlePaint)
        val tick = if (isAiming) 12f else 14f
        canvas.drawLine(cx - r - tick, cy, cx - r + 7f, cy, reticlePaint)
        canvas.drawLine(cx + r - 7f, cy, cx + r + tick, cy, reticlePaint)
        canvas.drawLine(cx, cy - r - tick, cx, cy - r + 7f, reticlePaint)
        canvas.drawLine(cx, cy + r - 7f, cx, cy + r + tick, reticlePaint)
        fillPaint.color = 0xFFFF2A6D.toInt()
        canvas.drawCircle(cx, cy, if (isAiming) 5.5f else 4.5f, fillPaint)

        // 8. Upgraded Diagonal Hit marker X (White body / Cyan-Gold Headshot / Crimson Kill)
        if (now < hitMarkerUntilMs) {
            val d = when {
                hitMarkerIsKill -> 36f
                hitMarkerIsHeadshot -> 34f
                else -> 28f
            }
            val inner = 8f
            hitMarkerPaint.strokeWidth = if (hitMarkerIsKill || hitMarkerIsHeadshot) 8f else 6f
            hitMarkerPaint.color = when {
                hitMarkerIsKill -> 0xFFFF2A6D.toInt()
                hitMarkerIsHeadshot -> 0xFF3FE0D0.toInt()
                else -> 0xFFFFFFFF.toInt()
            }
            canvas.drawLine(cx - d, cy - d, cx - inner, cy - inner, hitMarkerPaint)
            canvas.drawLine(cx + d, cy - d, cx + inner, cy - inner, hitMarkerPaint)
            canvas.drawLine(cx - d, cy + d, cx - inner, cy + inner, hitMarkerPaint)
            canvas.drawLine(cx + d, cy + d, cx + inner, cy + inner, hitMarkerPaint)
        }

        // 8b. Diegetic centered LOW AMMO callout beside weapon
        val lowAmmoNow = ammo <= (maxAmmo * 0.25f).toInt().coerceAtLeast(2) && !isReloading
        if (lowAmmoNow) {
            val pulse = 0.65f + 0.35f * sin(elapsedSec * 9f)
            meterLabelPaint.textAlign = Paint.Align.CENTER
            meterLabelPaint.textSize = 26f
            meterLabelPaint.color = if (ammo == 0) 0xFFFF2A6D.toInt() else 0xFFFFD166.toInt()
            meterLabelPaint.alpha = (pulse * 255).toInt()
            canvas.drawText(if (ammo == 0) "RELOAD!" else "LOW AMMO", cx, h * 0.66f, meterLabelPaint)
            meterLabelPaint.alpha = 255
            meterLabelPaint.textAlign = Paint.Align.LEFT
        }

        // 9. Bold Left Health & Shield Bars + Right Segmented Ammo/Heat Bars
        drawLeftHealthShieldMeters(canvas, h, now)
        drawRightAmmoHeatMeters(canvas, w, h)

        // 9b. Tactical Yellow Victory / Wave Cleared Banner
        val bannerTitle = victoryBannerText
        if (bannerTitle != null && now < victoryBannerUntilMs) {
            val remain = (victoryBannerUntilMs - now).toFloat()
            val alpha = ((remain / 350f).coerceIn(0f, 1f) * 255).toInt()
            val bw = (w * 0.38f).coerceIn(320f, 540f)
            val bh = 74f
            val by = h * 0.14f
            tempRect.set(cx - bw * 0.5f, by, cx + bw * 0.5f, by + bh)
            fillPaint.color = 0xE6F4C430.toInt()
            fillPaint.alpha = (alpha * 0.94f).toInt()
            canvas.drawRoundRect(tempRect, 8f, 8f, fillPaint)
            strokePaint.color = 0xFFFFF3B0.toInt()
            strokePaint.strokeWidth = 3f
            strokePaint.alpha = alpha
            canvas.drawRoundRect(tempRect, 8f, 8f, strokePaint)
            textPaint.color = 0xFF0A101C.toInt()
            textPaint.alpha = alpha
            textPaint.textSize = 36f
            canvas.drawText(bannerTitle, cx, by + 44f, textPaint)
            victoryBannerSub?.let { sub ->
                textPaint.color = 0xFF1E293B.toInt()
                textPaint.textSize = 18f
                canvas.drawText(sub, cx, by + 65f, textPaint)
            }
            textPaint.alpha = 255
            fillPaint.alpha = 255
            strokePaint.alpha = 255
        }

        // 10. Edge-only directional damage vignette (never obscures center view)
        if (now < damageEdgeUntilMs && !hideFlashes) {
            val strength = ((damageEdgeUntilMs - now) / 420f).coerceIn(0f, 1f)
            val edgeAlpha = (strength * 185).toInt()
            val edgeColor = (edgeAlpha shl 24) or 0x00FF1E42
            vignettePaint.shader = RadialGradient(
                cx, cy, maxOf(w, h) * 0.54f,
                Color.TRANSPARENT, edgeColor, Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w, h, vignettePaint)
            vignettePaint.shader = null
        }

        // 11. Flashbang blind overlay
        if (now < blindUntilMs) {
            val alpha = (((blindUntilMs - now).coerceAtMost(3000L) / 3000f) * 238).toInt()
            blindPaint.color = if (hideFlashes) 0xFF0A0E18.toInt() else Color.WHITE
            blindPaint.alpha = alpha
            canvas.drawRect(0f, 0f, w, h, blindPaint)
        }

        // 12. Subtle visor power-on scanline sweep entering the arena
        if (now < enterScanEndMs && !hideFlashes) {
            val p = 1f - ((enterScanEndMs - now) / 680f).coerceIn(0f, 1f)
            val scanY = h * p
            val fadeAlpha = ((1f - p) * 165).toInt()
            fillPaint.color = 0xFF3FE0D0.toInt()
            fillPaint.alpha = fadeAlpha
            canvas.drawRect(0f, scanY - 3f, w, scanY + 3f, fillPaint)
            fillPaint.alpha = (fadeAlpha * 0.25f).toInt()
            canvas.drawRect(0f, (scanY - 34f).coerceAtLeast(0f), w, scanY, fillPaint)
            fillPaint.alpha = 255
        }
    }

    private fun drawThreatArrow(canvas: Canvas, x: Float, y: Float, pointsLeft: Boolean) {
        val dir = if (pointsLeft) -1f else 1f
        arrowPath.reset()
        arrowPath.moveTo(x + dir * 20f, y)
        arrowPath.lineTo(x - dir * 8f, y - 20f)
        arrowPath.lineTo(x - dir * 8f, y + 20f)
        arrowPath.close()
        fillPaint.color = 0xCCFF2A6D.toInt()
        canvas.drawPath(arrowPath, fillPaint)
        strokePaint.color = 0xEEFFFFFF.toInt()
        strokePaint.strokeWidth = 2f
        canvas.drawPath(arrowPath, strokePaint)
    }

    private fun drawFirstPersonViewmodel(
        canvas: Canvas,
        w: Float,
        h: Float,
        elapsedSec: Float,
        recoilKick: Float
    ) {
        val isPistol = equippedWeapon == WeaponType.DEAGLE_50
        val breathY = sin(elapsedSec * 2.1f) * 5f
        val breathX = cos(elapsedSec * 1.1f) * 3f

        val hipX = if (isPistol) w * 0.66f else w * 0.74f
        val hipY = if (isPistol) h * 0.84f else h * 0.88f
        val adsX = w * 0.50f
        val adsY = if (isPistol) h * 0.76f else h * 0.78f

        val px = hipX + (adsX - hipX) * aimProgress + breathX + recoilKick * 0.45f
        val py = hipY + (adsY - hipY) * aimProgress + breathY + recoilKick * 0.85f + reloadProgress * 36f

        canvas.save()
        canvas.translate(px, py)

        matrix3d.reset()
        camera3d.save()
        camera3d.setLocation(0f, 0f, -9.5f)
        val yawDeg = (if (isPistol) -34f else -54f) * (1f - aimProgress * 0.18f)
        val pitchDeg = 12f - recoilKick * 0.35f + reloadProgress * 54f
        val rollDeg = -18f * (1f - aimProgress * 0.82f) + reloadProgress * 22f
        camera3d.rotateY(yawDeg)
        camera3d.rotateX(pitchDeg)
        camera3d.rotateZ(rollDeg)
        camera3d.getMatrix(matrix3d)
        camera3d.restore()

        val gunScale = (if (isPistol) 1.18f else 1.56f) * (1f + aimProgress * 0.12f)
        canvas.concat(matrix3d)
        canvas.scale(gunScale, gunScale)

        tempRect.set(-430f, -195f, 340f, 165f)
        WeaponArtwork.drawWeaponProfile(
            context,
            canvas,
            equippedWeapon,
            equippedSkinId,
            tempRect,
            weaponUpgrades,
            flipHorizontal = true,
            showAura = false
        )
        canvas.restore()
    }

    private fun lerpFloat(a: Float, b: Float, t: Float): Float = a + (b - a) * t.coerceIn(0f, 1f)

    private fun drawAdsOpticOverlay(canvas: Canvas, cx: Float, cy: Float, alphaFactor: Float) {
        val isSniper = equippedWeapon == WeaponType.AWP
        if (isSniper) {
            val r = minOf(width, height) * 0.28f
            strokePaint.color = 0xFF141821.toInt()
            strokePaint.strokeWidth = 10f
            strokePaint.alpha = (alphaFactor * 225).toInt()
            canvas.drawCircle(cx, cy, r, strokePaint)
            strokePaint.color = 0xAAFFFFFF.toInt()
            strokePaint.strokeWidth = 1.8f
            canvas.drawLine(cx - r, cy, cx + r, cy, strokePaint)
            canvas.drawLine(cx, cy - r, cx, cy + r, strokePaint)
            strokePaint.alpha = 255
            return
        }
        // Minimal holographic vignette ring so the weapon's own rear sight / reflex hood stays crystal clear
        val boxW = 200f
        val boxH = 128f
        tempRect.set(cx - boxW * 0.5f, cy - boxH * 0.5f, cx + boxW * 0.5f, cy + boxH * 0.5f)
        strokePaint.color = 0xFF6B85A8.toInt()
        strokePaint.strokeWidth = 2f
        strokePaint.alpha = (alphaFactor * 110).toInt()
        canvas.drawRoundRect(tempRect, 14f, 14f, strokePaint)
        strokePaint.alpha = 255
    }

    /**
     * Draws LARGE, imposing 6DoF-scaled drones with bold HP bars, hit flash, and attack charge glow!
     */
    private fun drawRealisticDrone(
        canvas: Canvas,
        x: Float,
        y: Float,
        distanceMeters: Float,
        drone: DroneEntity,
        nowMs: Long
    ) {
        val bmp = WeaponArtwork.getDroneBitmap(context, drone.isBoss) ?: return
        // True 6DoF perspective scale (bigger when closer!)
        val distScale = (4.0f / distanceMeters.coerceAtLeast(1.8f)).coerceIn(0.75f, 1.55f)
        val drawW = (if (drone.isBoss) 560f else 390f) * distScale
        val drawH = drawW * (bmp.height.toFloat() / bmp.width.coerceAtLeast(1))

        val isFlashingHit = (nowMs - drone.lastHitTimeMs) in 0L..120L

        // Dramatic eye/turbine aura (bright orange-red when charging attack!)
        val glowColor = when {
            isFlashingHit -> 0xAAFFFFFF.toInt()
            drone.isChargingAttack -> 0x99FF1744.toInt()
            drone.isBoss -> 0x66FF6D00
            else -> 0x4DFF1744
        }
        fillPaint.shader = RadialGradient(x, y, drawW * 0.48f, glowColor, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        canvas.drawCircle(x, y, drawW * 0.48f, fillPaint)
        fillPaint.shader = null

        imgPaint.colorFilter = if (isFlashingHit) hitFlashFilter else null
        tempRect.set(x - drawW * 0.5f, y - drawH * 0.5f, x + drawW * 0.5f, y + drawH * 0.5f)
        canvas.drawBitmap(bmp, null, tempRect, imgPaint)
        imgPaint.colorFilter = null

        // Bold, high-contrast Drone HP Bar above EVERY drone!
        val barW = (drawW * 0.58f).coerceIn(130f, 340f)
        val barH = 14f
        val barY = y - drawH * 0.5f - 26f
        val hpRatio = (drone.hp.toFloat() / drone.maxHp.coerceAtLeast(1)).coerceIn(0f, 1f)

        // Outer dark pill frame
        fillPaint.color = 0xCC0A101C.toInt()
        tempRect.set(x - barW * 0.5f - 3f, barY - 3f, x + barW * 0.5f + 3f, barY + barH + 3f)
        canvas.drawRoundRect(tempRect, 6f, 6f, fillPaint)

        // Crimson/Gold health fill
        fillPaint.color = when {
            isFlashingHit -> Color.WHITE
            drone.isBoss -> 0xFFFFD166.toInt()
            hpRatio < 0.35f -> 0xFFFF1744.toInt()
            else -> 0xFFFF2A6D.toInt()
        }
        tempRect.set(x - barW * 0.5f, barY, x - barW * 0.5f + barW * hpRatio, barY + barH)
        canvas.drawRoundRect(tempRect, 4f, 4f, fillPaint)

        // Overhead red target triangle chevron above drone HP bar
        arrowPath.reset()
        arrowPath.moveTo(x, barY - 28f)
        arrowPath.lineTo(x - 10f, barY - 42f)
        arrowPath.lineTo(x + 10f, barY - 42f)
        arrowPath.close()
        fillPaint.color = if (drone.isBoss) 0xFFFFD166.toInt() else 0xFFFF2A6D.toInt()
        canvas.drawPath(arrowPath, fillPaint)

        // Crisp numeric HP + distance label above bar
        textPaint.color = Color.WHITE
        textPaint.textSize = 22f
        val distLabel = String.format("%.1fm", distanceMeters)
        val tag = if (drone.isBoss) "WARDEN • ${drone.hp} HP" else "${drone.hp}/${drone.maxHp}  •  $distLabel"
        canvas.drawText(tag, x, barY - 8f, textPaint)
    }

    private fun drawCornerBrackets(canvas: Canvas, r: RectF, color: Int) {
        strokePaint.color = color
        strokePaint.strokeWidth = 4f
        val len = minOf(r.width(), r.height()) * 0.22f
        canvas.drawLine(r.left, r.top, r.left + len, r.top, strokePaint)
        canvas.drawLine(r.left, r.top, r.left, r.top + len, strokePaint)
        canvas.drawLine(r.right, r.top, r.right - len, r.top, strokePaint)
        canvas.drawLine(r.right, r.top, r.right, r.top + len, strokePaint)
        canvas.drawLine(r.left, r.bottom, r.left + len, r.bottom, strokePaint)
        canvas.drawLine(r.left, r.bottom, r.left, r.bottom - len, strokePaint)
        canvas.drawLine(r.right, r.bottom, r.right - len, r.bottom, strokePaint)
        canvas.drawLine(r.right, r.bottom, r.right, r.bottom - len, strokePaint)
    }

    private fun drawLeftHealthShieldMeters(canvas: Canvas, h: Float, nowMs: Long) {
        val barTop = h * 0.25f
        val barBottom = h * 0.60f
        val barH = barBottom - barTop
        val shakeX = if (nowMs < damageEdgeUntilMs) sin(nowMs * 0.08f) * 6f else 0f
        val xHp = 38f + shakeX
        val xShield = 64f + shakeX

        // Clear numeric HP & Shield labels above bars
        meterLabelPaint.color = if (playerHp < 35) 0xFFFF2A6D.toInt() else Color.WHITE
        meterLabelPaint.textSize = 24f
        canvas.drawText("HP $playerHp", xHp - 6f, barTop - 36f, meterLabelPaint)
        meterLabelPaint.color = 0xFF3FE0D0.toInt()
        meterLabelPaint.textSize = 18f
        canvas.drawText("SH $playerShield", xHp - 6f, barTop - 12f, meterLabelPaint)

        // HP Bar (bold 16px capsule)
        fillPaint.color = 0x7709101C
        tempRect.set(xHp, barTop, xHp + 16f, barBottom)
        canvas.drawRoundRect(tempRect, 8f, 8f, fillPaint)
        val hpRatio = (playerHp.toFloat() / playerMaxHp.coerceAtLeast(1)).coerceIn(0f, 1f)
        fillPaint.color = when {
            nowMs < damageEdgeUntilMs -> 0xFFFF3D5E.toInt()
            playerHp < 35 -> 0xFFFF2A6D.toInt()
            else -> Color.WHITE
        }
        tempRect.set(xHp, barBottom - barH * hpRatio, xHp + 16f, barBottom)
        canvas.drawRoundRect(tempRect, 8f, 8f, fillPaint)

        // Shield Bar (bold 10px electric cyan capsule)
        fillPaint.color = 0x6609101C
        tempRect.set(xShield, barTop, xShield + 10f, barBottom)
        canvas.drawRoundRect(tempRect, 5f, 5f, fillPaint)
        val shRatio = (playerShield.toFloat() / playerMaxShield.coerceAtLeast(1)).coerceIn(0f, 1f)
        fillPaint.color = 0xFF3FE0D0.toInt()
        tempRect.set(xShield, barBottom - barH * shRatio, xShield + 10f, barBottom)
        canvas.drawRoundRect(tempRect, 5f, 5f, fillPaint)
    }

    private fun drawRightAmmoHeatMeters(canvas: Canvas, w: Float, h: Float) {
        val barTop = h * 0.22f
        val barBottom = h * 0.56f
        val barH = barBottom - barTop
        val xAmmo = w - 54f
        val xHeat = w - 68f
        val lowAmmo = ammo <= (maxAmmo * 0.25f).toInt().coerceAtLeast(2)

        meterLabelPaint.textAlign = Paint.Align.RIGHT
        meterLabelPaint.color = if (lowAmmo) 0xFFFF2A6D.toInt() else Color.WHITE
        meterLabelPaint.textSize = 26f
        canvas.drawText("$ammo/$maxAmmo", w - 36f, barTop - 16f, meterLabelPaint)
        meterLabelPaint.textAlign = Paint.Align.LEFT

        val segs = maxAmmo.coerceIn(6, 18)
        val gap = 4f
        val segH = (barH - gap * (segs - 1)) / segs
        val filledSegs = ((ammo.toFloat() / maxAmmo.coerceAtLeast(1)) * segs).toInt().coerceIn(0, segs)
        strokePaint.strokeWidth = 1.5f
        for (i in 0 until segs) {
            val yBot = barBottom - i * (segH + gap)
            val yTop = yBot - segH
            tempRect.set(xAmmo, yTop, xAmmo + 13f, yBot)
            if (i < filledSegs) {
                fillPaint.color = when {
                    lowAmmo && ammo <= 2 -> 0xFFFF2A6D.toInt()
                    lowAmmo -> 0xFFFFD166.toInt()
                    else -> Color.WHITE
                }
                canvas.drawRoundRect(tempRect, 2f, 2f, fillPaint)
            } else {
                strokePaint.color = 0x44FFFFFF
                canvas.drawRoundRect(tempRect, 2f, 2f, strokePaint)
            }
        }

        fillPaint.color = 0x4409101C
        tempRect.set(xHeat, barTop, xHeat + 6f, barBottom)
        canvas.drawRoundRect(tempRect, 3f, 3f, fillPaint)
        val heatRatio = (heat / 100f).coerceIn(0f, 1f)
        fillPaint.color = when {
            isOverheated -> 0xFFFF2A6D.toInt()
            heat > 70f -> 0xFFFF9100.toInt()
            else -> 0xFFFFD166.toInt()
        }
        tempRect.set(xHeat, barBottom - barH * heatRatio, xHeat + 6f, barBottom)
        canvas.drawRoundRect(tempRect, 3f, 3f, fillPaint)
    }
}
