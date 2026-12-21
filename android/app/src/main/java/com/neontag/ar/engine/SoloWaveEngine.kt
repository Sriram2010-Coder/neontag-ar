package com.neontag.ar.engine

import com.neontag.ar.data.ProfileRepository
import com.neontag.ar.model.LootRarity
import kotlin.math.hypot
import kotlin.random.Random

data class DroneEntity(
    val id: String,
    val wave: Int,
    val isBoss: Boolean,
    var hp: Int,
    val maxHp: Int,
    var yawDeg: Float,
    var pitchDeg: Float,
    val distanceMeters: Float,
    val angularSpeedDegPerSec: Float,
    val coinReward: Int,
    val xpReward: Int,
    val lootRarity: LootRarity?,
    var lastHitTimeMs: Long = 0L,
    var isChargingAttack: Boolean = false
)

data class DroneKillEvent(
    val drone: DroneEntity,
    val coinsEarned: Int,
    val xpEarned: Int,
    val chestRarity: LootRarity?
)

data class ShotHitEvent(
    val drone: DroneEntity,
    val damageDealt: Int,
    val killed: Boolean,
    val coinsEarned: Int,
    val xpEarned: Int,
    val chestRarity: LootRarity?,
    val screenX: Float,
    val screenY: Float,
    val isHeadshot: Boolean = false,
    val waveCleared: Int? = null
)

data class PlayerDamageEvent(
    val attackerId: String,
    val attackerScreenX: Float,
    val attackerScreenY: Float,
    val damageDealt: Int,
    val newHp: Int,
    val newShield: Int
)

data class SoloWaveSnapshot(
    val wave: Int,
    val drones: List<DroneEntity>,
    val playerHp: Int,
    val playerShield: Int,
    val isGameOver: Boolean
)

class SoloWaveEngine(
    private val profileRepository: ProfileRepository,
    private val random: Random = Random.Default
) {
    var currentWave: Int = 1
        private set
    var playerHp: Int = 100
        private set
    var playerShield: Int = 50
        private set
    var isGameOver: Boolean = false
        private set

    private val drones = mutableListOf<DroneEntity>()
    private var droneAttackTimerSec = 0f

    fun startNewRun() {
        currentWave = 1
        playerHp = 100
        playerShield = 50
        isGameOver = false
        droneAttackTimerSec = 0f
        spawnWave(1)
    }

    fun getDrones(): List<DroneEntity> = drones.toList()

    fun spawnWave(wave: Int) {
        currentWave = wave
        drones.clear()
        val isBossWave = wave % 5 == 0
        val count = if (isBossWave) 2 + (wave / 5) else 3 + wave.coerceAtMost(8)
        for (i in 0 until count) {
            val isBoss = isBossWave && i == 0
            val maxHp = if (isBoss) 280 + wave * 40 else 85 + wave * 18
            val chest = when {
                isBoss && wave >= 15 -> LootRarity.LEGENDARY
                isBoss && wave >= 10 -> LootRarity.EPIC
                isBoss -> LootRarity.RARE
                else -> null
            }
            drones += DroneEntity(
                id = "w${wave}_d$i",
                wave = wave,
                isBoss = isBoss,
                hp = maxHp,
                maxHp = maxHp,
                yawDeg = ((i * (360f / count)) + random.nextFloat() * 18f) % 360f,
                pitchDeg = (random.nextFloat() * 24f) - 10f,
                // Closer distances so drones look imposing and dramatic in 6DoF AR!
                distanceMeters = if (isBoss) 4.2f else 3.2f + random.nextFloat() * 2.2f,
                angularSpeedDegPerSec = (if (i % 2 == 0) 1 else -1) * (8f + wave * 1.1f),
                coinReward = if (isBoss) 180 + wave * 15 else 30 + wave * 5,
                xpReward = if (isBoss) 250 + wave * 20 else 40 + wave * 6,
                lootRarity = chest
            )
        }
    }

    /**
     * Updates drone movement & attacks. Returns a [PlayerDamageEvent] whenever a drone shoots the player
     * so the HUD can render the red laser bolt, damage number, and health bar shake!
     */
    fun update(deltaSec: Float, playerBlinded: Boolean = false): PlayerDamageEvent? {
        if (isGameOver) return null
        for (d in drones) {
            d.yawDeg = (d.yawDeg + d.angularSpeedDegPerSec * deltaSec + 360f) % 360f
        }
        droneAttackTimerSec += deltaSec
        val attackInterval = (3.4f - currentWave * 0.1f).coerceAtLeast(1.4f)
        val chargeWindow = attackInterval - 0.65f
        val attacker = drones.firstOrNull()
        for (d in drones) {
            d.isChargingAttack = (d == attacker && droneAttackTimerSec >= chargeWindow && !playerBlinded)
        }
        if (droneAttackTimerSec >= attackInterval && attacker != null && !playerBlinded) {
            droneAttackTimerSec = 0f
            attacker.isChargingAttack = false
            val dmg = 10 + currentWave * 2
            applyIncomingDamage(dmg)
            return PlayerDamageEvent(
                attackerId = attacker.id,
                attackerScreenX = 0f,
                attackerScreenY = 0f,
                damageDealt = dmg,
                newHp = playerHp,
                newShield = playerShield
            )
        }
        return null
    }

    private fun applyIncomingDamage(amount: Int) {
        var remaining = amount
        if (playerShield > 0) {
            val absorbed = minOf(playerShield, remaining)
            playerShield -= absorbed
            remaining -= absorbed
        }
        if (remaining > 0) {
            playerHp = (playerHp - remaining).coerceAtLeast(0)
            if (playerHp == 0) {
                isGameOver = true
            }
        }
    }

    /**
     * Checks 6DoF hit intersection against all drones and returns a [ShotHitEvent] on EVERY hit
     * (not just kills!), so health bars, floating damage numbers, and sparks always respond!
     */
    fun fireAtReticle6DoF(
        pose: Pose6DoF,
        fovHorizontalDeg: Float,
        fovVerticalDeg: Float,
        screenWidthPx: Float,
        screenHeightPx: Float,
        damage: Int,
        reticleRadiusPx: Float,
        nowMs: Long = System.currentTimeMillis()
    ): ShotHitEvent? {
        if (isGameOver || drones.isEmpty()) return null
        val centerX = screenWidthPx / 2f
        val centerY = screenHeightPx / 2f

        var hitDrone: DroneEntity? = null
        var hitPt: ProjectedPoint? = null
        var bestDist = Float.MAX_VALUE
        for (d in drones) {
            val projected = GyroMath.project6DoFToScreen(
                targetYawDeg = d.yawDeg,
                targetPitchDeg = d.pitchDeg,
                targetDistanceMeters = d.distanceMeters,
                pose = pose,
                fovHorizontalDeg = fovHorizontalDeg,
                fovVerticalDeg = fovVerticalDeg,
                screenWidthPx = screenWidthPx,
                screenHeightPx = screenHeightPx
            )
            if (!projected.inFront) continue
            val dist = hypot(projected.x - centerX, projected.y - centerY)
            // Scale hitbox proportionally with large 3D drone size!
            val distScale = (4.0f / projected.distanceMeters).coerceIn(0.65f, 1.8f)
            val effectiveRadius = reticleRadiusPx + (if (d.isBoss) 140f else 90f) * distScale
            if (dist <= effectiveRadius && dist < bestDist) {
                bestDist = dist
                hitDrone = d
                hitPt = projected
            }
        }

        val target = hitDrone ?: return null
        val pt = hitPt ?: return null
        // Critical HEADSHOT / sensor-core zone: tight center reticle lock deals 2.0x damage!
        val distScale = (4.0f / pt.distanceMeters).coerceIn(0.65f, 1.8f)
        val critRadius = (if (target.isBoss) 42f else 28f) * distScale
        val isHeadshot = bestDist <= critRadius
        val finalDamage = if (isHeadshot) (damage * 2) else damage

        target.hp = (target.hp - finalDamage).coerceAtLeast(0)
        target.lastHitTimeMs = nowMs

        if (target.hp == 0) {
            drones.remove(target)
            profileRepository.recordDroneKillImmediate(
                coinsEarned = target.coinReward,
                xpEarned = target.xpReward,
                chestRarity = target.lootRarity
            )
            var clearedWave: Int? = null
            if (drones.isEmpty()) {
                clearedWave = currentWave
                profileRepository.recordWaveClearedImmediate(currentWave)
                spawnWave(currentWave + 1)
            }
            return ShotHitEvent(
                drone = target,
                damageDealt = finalDamage,
                killed = true,
                coinsEarned = target.coinReward,
                xpEarned = target.xpReward,
                chestRarity = target.lootRarity,
                screenX = pt.x,
                screenY = pt.y,
                isHeadshot = isHeadshot,
                waveCleared = clearedWave
            )
        }
        return ShotHitEvent(
            drone = target,
            damageDealt = finalDamage,
            killed = false,
            coinsEarned = 0,
            xpEarned = 0,
            chestRarity = null,
            screenX = pt.x,
            screenY = pt.y,
            isHeadshot = isHeadshot,
            waveCleared = null
        )
    }

    /**
     * Legacy helper kept for existing unit tests.
     */
    fun fireAtReticle(
        playerYawDeg: Float,
        playerPitchDeg: Float,
        fovHorizontalDeg: Float,
        fovVerticalDeg: Float,
        screenWidthPx: Float,
        screenHeightPx: Float,
        damage: Int,
        reticleRadiusPx: Float
    ): DroneKillEvent? {
        val hit = fireAtReticle6DoF(
            pose = Pose6DoF(playerYawDeg, playerPitchDeg, 0f),
            fovHorizontalDeg = fovHorizontalDeg,
            fovVerticalDeg = fovVerticalDeg,
            screenWidthPx = screenWidthPx,
            screenHeightPx = screenHeightPx,
            damage = damage,
            reticleRadiusPx = reticleRadiusPx
        )
        return if (hit != null && hit.killed) {
            DroneKillEvent(hit.drone, hit.coinsEarned, hit.xpEarned, hit.chestRarity)
        } else {
            null
        }
    }

    fun stunAllDrones(durationSec: Float = 2.0f) {
        droneAttackTimerSec = -durationSec
        drones.forEach { it.isChargingAttack = false }
    }

    fun snapshot(): SoloWaveSnapshot {
        return SoloWaveSnapshot(
            wave = currentWave,
            drones = drones.toList(),
            playerHp = playerHp,
            playerShield = playerShield,
            isGameOver = isGameOver
        )
    }
}
