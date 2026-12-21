package com.neontag.ar

import com.neontag.ar.vision.BoundingBox
import com.neontag.ar.vision.DetectedHuman
import com.neontag.ar.vision.HitDetectionEngine
import com.neontag.ar.vision.TeamColorFilter
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HitDetectionEngineTest {

    @Test
    fun `reticle intersects human bounding box with forgiveness`() {
        val human = DetectedHuman(
            id = "p1",
            box = BoundingBox(left = 580f, top = 300f, right = 720f, bottom = 600f),
            torsoColorRgb = 0xFF00E5FF.toInt(),
            confidence = 0.92f
        )
        // Reticle at (540, 360) with radius 30 + forgiveness 20 = 50 -> reaches x=580
        val hit = HitDetectionEngine.checkReticleHit(
            humans = listOf(human),
            reticleCenterX = 540f,
            reticleCenterY = 360f,
            reticleRadiusPx = 30f,
            forgivenessPx = 20f
        )
        assertTrue(hit.hit)
        assertNotNull(hit.target)

        // With 0 forgiveness, radius 30 does not reach x=580 (distance 40)
        val miss = HitDetectionEngine.checkReticleHit(
            humans = listOf(human),
            reticleCenterX = 540f,
            reticleCenterY = 360f,
            reticleRadiusPx = 30f,
            forgivenessPx = 0f
        )
        assertFalse(miss.hit)
    }

    @Test
    fun `team shirt color filter blocks bystanders wearing different shirt color`() {
        val bystander = DetectedHuman(
            id = "bystander",
            box = BoundingBox(left = 480f, top = 260f, right = 600f, bottom = 520f),
            torsoColorRgb = 0xFFFF1744.toInt(), // Red shirt
            confidence = 0.95f
        )
        val enemy = DetectedHuman(
            id = "enemy",
            box = BoundingBox(left = 480f, top = 260f, right = 600f, bottom = 520f),
            torsoColorRgb = 0xFF00D8FF.toInt(), // Cyan-blue shirt
            confidence = 0.95f
        )

        val bystanderResult = HitDetectionEngine.checkReticleHit(
            humans = listOf(bystander),
            reticleCenterX = 540f,
            reticleCenterY = 360f,
            reticleRadiusPx = 40f,
            teamFilterEnabled = true,
            teamColorRgb = 0xFF00E5FF.toInt() // Filtering for Cyan team
        )
        assertFalse(bystanderResult.hit)
        assertTrue(bystanderResult.filteredOutByTeamColor)

        val enemyResult = HitDetectionEngine.checkReticleHit(
            humans = listOf(enemy),
            reticleCenterX = 540f,
            reticleCenterY = 360f,
            reticleRadiusPx = 40f,
            teamFilterEnabled = true,
            teamColorRgb = 0xFF00E5FF.toInt()
        )
        assertTrue(enemyResult.hit)
        assertFalse(enemyResult.filteredOutByTeamColor)
    }

    @Test
    fun `hsv matcher handles hue wraparound near red`() {
        assertTrue(TeamColorFilter.matchesTeamColor(0xFFFF0510.toInt(), 0xFFFF1030.toInt()))
        assertFalse(TeamColorFilter.matchesTeamColor(0xFF00FF00.toInt(), 0xFFFF0000.toInt()))
    }

    @Test
    fun `hit zone classification awards 2x headshot, 1x torso, and 0_75x limb`() {
        val human = DetectedHuman(
            id = "target",
            box = BoundingBox(left = 400f, top = 100f, right = 600f, bottom = 700f),
            torsoColorRgb = 0xFF00E5FF.toInt(),
            confidence = 0.96f,
            headBox = BoundingBox(left = 450f, top = 100f, right = 550f, bottom = 210f),
            torsoBox = BoundingBox(left = 430f, top = 210f, right = 570f, bottom = 460f)
        )
        val headHit = HitDetectionEngine.checkReticleHit(
            humans = listOf(human),
            reticleCenterX = 500f,
            reticleCenterY = 150f,
            reticleRadiusPx = 12f,
            forgivenessPx = 0f
        )
        assertTrue(headHit.hit)
        assertTrue(headHit.hitZone == com.neontag.ar.vision.HitZone.HEAD)
        assertTrue(headHit.damageMultiplier == 2.0f)

        val torsoHit = HitDetectionEngine.checkReticleHit(
            humans = listOf(human),
            reticleCenterX = 500f,
            reticleCenterY = 320f,
            reticleRadiusPx = 12f,
            forgivenessPx = 0f
        )
        assertTrue(torsoHit.hit)
        assertTrue(torsoHit.hitZone == com.neontag.ar.vision.HitZone.TORSO)
        assertTrue(torsoHit.damageMultiplier == 1.0f)

        val limbHit = HitDetectionEngine.checkReticleHit(
            humans = listOf(human),
            reticleCenterX = 500f,
            reticleCenterY = 620f,
            reticleRadiusPx = 12f,
            forgivenessPx = 0f
        )
        assertTrue(limbHit.hit)
        assertTrue(limbHit.hitZone == com.neontag.ar.vision.HitZone.LIMB)
        assertTrue(limbHit.damageMultiplier == 0.75f)
    }

    @Test
    fun `obstacle occlusion blocks shot passing through pole or wall`() {
        val target = DetectedHuman(
            id = "venkat",
            box = BoundingBox(left = 480f, top = 200f, right = 600f, bottom = 600f),
            torsoColorRgb = 0xFF00E5FF.toInt(),
            confidence = 0.95f
        )
        val blocked = HitDetectionEngine.checkReticleHit(
            humans = listOf(target),
            reticleCenterX = 540f,
            reticleCenterY = 360f,
            reticleRadiusPx = 30f,
            isObstacleOccluded = true
        )
        assertFalse(blocked.hit)
        assertTrue(blocked.blockedByObstacle)
    }
}
