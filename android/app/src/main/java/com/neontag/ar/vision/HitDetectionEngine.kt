package com.neontag.ar.vision

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class BoundingBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    fun centerX(): Float = (left + right) * 0.5f
    fun centerY(): Float = (top + bottom) * 0.5f
}

enum class HitZone(val label: String, val damageMultiplier: Float) {
    HEAD("HEADSHOT", 2.0f),
    TORSO("BODY", 1.0f),
    LIMB("LIMB", 0.75f)
}

data class DetectedHuman(
    val id: String,
    val box: BoundingBox,
    val torsoColorRgb: Int,
    val confidence: Float,
    val headBox: BoundingBox? = null,
    val torsoBox: BoundingBox? = null
)

data class HitCheckResult(
    val hit: Boolean,
    val target: DetectedHuman?,
    val filteredOutByTeamColor: Boolean,
    val hitZone: HitZone = HitZone.TORSO,
    val damageMultiplier: Float = 1.0f,
    val blockedByObstacle: Boolean = false
)

object TeamColorFilter {
    /**
     * Converts 0xAARRGGBB or 0xRRGGBB into [H (0..360), S (0..1), V (0..1)].
     */
    fun rgbToHsv(rgb: Int): FloatArray {
        val r = ((rgb shr 16) and 0xFF) / 255f
        val g = ((rgb shr 8) and 0xFF) / 255f
        val b = (rgb and 0xFF) / 255f

        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC

        val h = when {
            delta == 0f -> 0f
            maxC == r -> 60f * (((g - b) / delta) % 6f)
            maxC == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }

        val s = if (maxC == 0f) 0f else delta / maxC
        val v = maxC
        return floatArrayOf(h, s, v)
    }

    /**
     * Returns true if the sampled torso color matches the target team shirt color
     * within hue and saturation/value tolerances.
     */
    fun matchesTeamColor(
        sampledRgb: Int,
        targetTeamRgb: Int,
        maxHueDiffDeg: Float = 38f,
        minSaturation: Float = 0.20f
    ): Boolean {
        val sampleHsv = rgbToHsv(sampledRgb)
        val targetHsv = rgbToHsv(targetTeamRgb)

        // If target is near-achromatic (e.g., white/black jersey), compare value & low saturation
        if (targetHsv[1] < minSaturation) {
            return sampleHsv[1] < 0.30f && abs(sampleHsv[2] - targetHsv[2]) < 0.35f
        }

        if (sampleHsv[1] < minSaturation || sampleHsv[2] < 0.12f) {
            return false
        }

        val rawDiff = abs(sampleHsv[0] - targetHsv[0])
        val hueDiff = min(rawDiff, 360f - rawDiff)
        return hueDiff <= maxHueDiffDeg
    }
}

object HitDetectionEngine {

    /**
     * Checks whether any detected human bounding box intersects the center reticle circle
     * (expanded by [forgivenessPx]). If [teamFilterEnabled] is true, bystanders/reflections
     * whose torso color does not match [teamColorRgb] are ignored.
     */
    fun checkReticleHit(
        humans: List<DetectedHuman>,
        reticleCenterX: Float,
        reticleCenterY: Float,
        reticleRadiusPx: Float,
        forgivenessPx: Float = 18f,
        teamFilterEnabled: Boolean = false,
        teamColorRgb: Int = 0xFF00E5FF.toInt(),
        isObstacleOccluded: Boolean = false
    ): HitCheckResult {
        if (isObstacleOccluded) {
            return HitCheckResult(
                hit = false,
                target = null,
                filteredOutByTeamColor = false,
                blockedByObstacle = true
            )
        }
        val effectiveRadius = (reticleRadiusPx + forgivenessPx).coerceAtLeast(1f)
        var filteredOut = false
        var bestTarget: DetectedHuman? = null
        var bestDist = Float.MAX_VALUE

        for (human in humans) {
            if (!circleIntersectsBox(reticleCenterX, reticleCenterY, effectiveRadius, human.box)) {
                continue
            }
            if (teamFilterEnabled && !TeamColorFilter.matchesTeamColor(human.torsoColorRgb, teamColorRgb)) {
                filteredOut = true
                continue
            }
            val dx = human.box.centerX() - reticleCenterX
            val dy = human.box.centerY() - reticleCenterY
            val dist = sqrt(dx * dx + dy * dy)
            if (dist < bestDist) {
                bestDist = dist
                bestTarget = human
            }
        }

        val zone = bestTarget?.let { classifyHitZone(it, reticleCenterX, reticleCenterY, effectiveRadius) } ?: HitZone.TORSO
        return HitCheckResult(
            hit = bestTarget != null,
            target = bestTarget,
            filteredOutByTeamColor = bestTarget == null && filteredOut,
            hitZone = zone,
            damageMultiplier = zone.damageMultiplier
        )
    }

    /**
     * Classifies reticle impact into HEAD (2.0x), TORSO (1.0x), or LIMB (0.75x) using ML Kit
     * pose-derived sub-boxes, or proportional upper-body fallback when sub-boxes are absent.
     */
    fun classifyHitZone(
        human: DetectedHuman,
        reticleCenterX: Float,
        reticleCenterY: Float,
        forgivenessRadiusPx: Float = 16f
    ): HitZone {
        val head = human.headBox ?: BoundingBox(
            left = human.box.left + human.box.width * 0.25f,
            top = human.box.top,
            right = human.box.right - human.box.width * 0.25f,
            bottom = human.box.top + human.box.height * 0.22f
        )
        if (circleIntersectsBox(reticleCenterX, reticleCenterY, forgivenessRadiusPx * 0.65f, head)) {
            return HitZone.HEAD
        }
        val torso = human.torsoBox ?: BoundingBox(
            left = human.box.left + human.box.width * 0.15f,
            top = human.box.top + human.box.height * 0.22f,
            right = human.box.right - human.box.width * 0.15f,
            bottom = human.box.top + human.box.height * 0.60f
        )
        if (circleIntersectsBox(reticleCenterX, reticleCenterY, forgivenessRadiusPx * 0.5f, torso)) {
            return HitZone.TORSO
        }
        return HitZone.LIMB
    }

    fun circleIntersectsBox(cx: Float, cy: Float, radius: Float, box: BoundingBox): Boolean {
        val closestX = cx.coerceIn(box.left, box.right)
        val closestY = cy.coerceIn(box.top, box.bottom)
        val dx = cx - closestX
        val dy = cy - closestY
        return (dx * dx + dy * dy) <= (radius * radius)
    }
}
