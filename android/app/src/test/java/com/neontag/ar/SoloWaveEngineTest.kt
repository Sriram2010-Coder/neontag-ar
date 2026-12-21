package com.neontag.ar

import com.neontag.ar.data.InMemoryProfileStorage
import com.neontag.ar.data.ProfileRepository
import com.neontag.ar.engine.GyroMath
import com.neontag.ar.engine.SoloWaveEngine
import com.neontag.ar.model.LootRarity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SoloWaveEngineTest {

    @Test
    fun `killing drone persists coins xp and boss chest immediately`() {
        val storage = InMemoryProfileStorage()
        val repo = ProfileRepository(storage)
        val engine = SoloWaveEngine(repo)

        engine.spawnWave(5) // Boss wave!
        val boss = engine.getDrones().first { it.isBoss }
        assertEquals(LootRarity.RARE, boss.lootRarity)

        // Aim directly at boss and deal lethal damage
        val kill = engine.fireAtReticle(
            playerYawDeg = boss.yawDeg,
            playerPitchDeg = boss.pitchDeg,
            fovHorizontalDeg = 65f,
            fovVerticalDeg = 42f,
            screenWidthPx = 1080f,
            screenHeightPx = 720f,
            damage = boss.hp,
            reticleRadiusPx = 64f
        )

        assertNotNull(kill)
        // Verify storage was updated immediately without needing match end
        val saved = storage.load()!!
        assertEquals(250 + boss.coinReward, saved.coins)
        assertEquals(boss.xpReward, saved.xp)
        assertEquals(1, saved.lootBoxes.size)
        assertEquals(LootRarity.RARE, saved.lootBoxes.first().rarity)
    }

    @Test
    fun `spherical projection wraps 360 degrees cleanly`() {
        val pt = GyroMath.projectSphericalToScreen(
            targetYawDeg = 5f,
            targetPitchDeg = 0f,
            playerYawDeg = 355f,
            playerPitchDeg = 0f,
            fovHorizontalDeg = 60f,
            fovVerticalDeg = 40f,
            screenWidthPx = 1000f,
            screenHeightPx = 500f
        )
        assertTrue(pt.inFront)
        assertTrue(pt.x > 500f)
    }

    @Test
    fun `camera forward vector orientation handles level and wrapped smoothing`() {
        // Rear camera looking straight along world +Y (level horizon): fx=0, fy=1, fz=0 => -Z=(0,-1,0)
        val levelMatrix = floatArrayOf(
            1f, 0f, 0f,
            0f, 0f, -1f,
            0f, 1f, 0f
        )
        val o = GyroMath.computeCameraForwardOrientation(levelMatrix)
        assertEquals(0f, o.yawDeg, 0.5f)
        assertEquals(0f, o.pitchDeg, 0.5f)

        val smoothed = GyroMath.smoothAngleDeg(355f, 5f, 0.5f)
        assertEquals(0f, smoothed, 0.5f)
    }

    @Test
    fun `6dof projection produces parallax and non-lethal hit returns damage event`() {
        val center = GyroMath.project6DoFToScreen(
            targetYawDeg = 0f,
            targetPitchDeg = 0f,
            targetDistanceMeters = 4f,
            pose = com.neontag.ar.engine.Pose6DoF(0f, 0f, 0f, posX = 0f),
            fovHorizontalDeg = 60f,
            fovVerticalDeg = 40f,
            screenWidthPx = 1000f,
            screenHeightPx = 500f
        )
        val steppedRight = GyroMath.project6DoFToScreen(
            targetYawDeg = 0f,
            targetPitchDeg = 0f,
            targetDistanceMeters = 4f,
            pose = com.neontag.ar.engine.Pose6DoF(0f, 0f, 0f, posX = 1.0f),
            fovHorizontalDeg = 60f,
            fovVerticalDeg = 40f,
            screenWidthPx = 1000f,
            screenHeightPx = 500f
        )
        // Stepping right shifts a stationary drone to the LEFT of the screen (true 6DoF parallax!)
        assertTrue(steppedRight.x < center.x)

        val repo = ProfileRepository(InMemoryProfileStorage())
        val engine = SoloWaveEngine(repo)
        engine.spawnWave(1)
        val drone = engine.getDrones().first()
        val initialHp = drone.hp
        val hit = engine.fireAtReticle6DoF(
            pose = com.neontag.ar.engine.Pose6DoF(drone.yawDeg, drone.pitchDeg, 0f),
            fovHorizontalDeg = 65f,
            fovVerticalDeg = 42f,
            screenWidthPx = 1080f,
            screenHeightPx = 720f,
            damage = 25,
            reticleRadiusPx = 64f
        )
        assertNotNull(hit)
        // Direct center lock on drone sensor core triggers 2x headshot crit (25 * 2 = 50)
        assertTrue(hit!!.isHeadshot)
        assertEquals(50, hit.damageDealt)
        assertEquals(initialHp - 50, drone.hp)
    }
}
