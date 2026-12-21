package com.neontag.ar.engine

import com.neontag.ar.model.PowerUpType
import com.neontag.ar.model.SkinCatalog
import com.neontag.ar.model.WeaponType
import com.neontag.ar.model.WeaponUpgrades
import kotlin.math.roundToInt

sealed class FireResult {
    data class Fired(val damage: Int, val remainingAmmo: Int, val heat: Float) : FireResult()
    data object Overheated : FireResult()
    data object EmptyAmmo : FireResult()
    data object Reloading : FireResult()
    data object FireRateCooldown : FireResult()
    data object Blinded : FireResult()
}

data class BlasterState(
    val weapon: WeaponType,
    val ammo: Int,
    val maxAmmo: Int,
    val heat: Float,
    val isOverheated: Boolean,
    val isReloading: Boolean,
    val cooldownDeviceReadyAtMs: Long,
    val flashBangReadyAtMs: Long,
    val blindedUntilMs: Long,
    val evenFootingEnabled: Boolean
)

class BlasterController(
    private var weapon: WeaponType = WeaponType.PULSE_RIFLE,
    private var skinId: String = "neon_cyan",
    private var evenFootingEnabled: Boolean = false,
    private var upgrades: WeaponUpgrades = WeaponUpgrades()
) {
    private var ammo: Int = effectiveMaxAmmo()
    private var heat: Float = 0f
    private var isOverheated: Boolean = false
    private var overheatUntilMs: Long = 0L
    private var lastFireMs: Long = 0L
    private var reloadEndsAtMs: Long = 0L

    private var cooldownDeviceReadyAtMs: Long = 0L
    private var flashBangReadyAtMs: Long = 0L
    private var blindedUntilMs: Long = 0L

    fun configure(
        weapon: WeaponType,
        skinId: String,
        evenFooting: Boolean,
        upgrades: WeaponUpgrades = this.upgrades
    ) {
        this.weapon = weapon
        this.skinId = skinId
        this.evenFootingEnabled = evenFooting
        this.upgrades = upgrades
        this.ammo = effectiveMaxAmmo()
        this.heat = 0f
        this.isOverheated = false
        this.reloadEndsAtMs = 0L
    }

    fun getState(nowMs: Long = System.currentTimeMillis()): BlasterState {
        return BlasterState(
            weapon = weapon,
            ammo = ammo,
            maxAmmo = effectiveMaxAmmo(),
            heat = heat,
            isOverheated = isOverheated,
            isReloading = reloadEndsAtMs > nowMs,
            cooldownDeviceReadyAtMs = cooldownDeviceReadyAtMs,
            flashBangReadyAtMs = flashBangReadyAtMs,
            blindedUntilMs = blindedUntilMs,
            evenFootingEnabled = evenFootingEnabled
        )
    }

    fun effectiveMaxAmmo(): Int {
        if (evenFootingEnabled) return weapon.maxAmmo
        val bonus = (upgrades.gripTier - 1) * if (weapon == WeaponType.PULSE_RIFLE) 4 else 2
        return weapon.maxAmmo + bonus
    }

    fun effectiveDamage(): Int {
        if (evenFootingEnabled) {
            return 25
        }
        val skinBonusPct = SkinCatalog.byId(skinId).damageBonusPct
        val barrelBonus = (upgrades.barrelTier - 1) * 4
        return ((weapon.damage + barrelBonus) * (1f + skinBonusPct / 100f)).roundToInt()
    }

    fun effectiveFireRateMs(): Long {
        if (evenFootingEnabled) return 220L
        val reduction = (upgrades.muzzleTier - 1) * 18L
        return (weapon.fireRateMs - reduction).coerceAtLeast(80L)
    }

    fun effectiveCooldownPerSec(): Float {
        if (evenFootingEnabled) return weapon.cooldownPerSec
        return weapon.cooldownPerSec + (upgrades.coreTier - 1) * 5f
    }

    fun effectiveReticleRadiusPx(): Float {
        if (evenFootingEnabled) return weapon.reticleRadiusPx
        return weapon.reticleRadiusPx + (upgrades.opticTier - 1) * 8f
    }

    fun tryFire(nowMs: Long): FireResult {
        tick(0f, nowMs)
        if (nowMs < blindedUntilMs) {
            return FireResult.Blinded
        }
        if (reloadEndsAtMs > nowMs) {
            return FireResult.Reloading
        }
        if (isOverheated) {
            return FireResult.Overheated
        }
        if (ammo <= 0) {
            return FireResult.EmptyAmmo
        }
        if (nowMs - lastFireMs < effectiveFireRateMs()) {
            return FireResult.FireRateCooldown
        }

        lastFireMs = nowMs
        ammo -= 1
        heat = (heat + weapon.heatPerShot).coerceAtMost(100f)
        if (heat >= 100f) {
            isOverheated = true
            overheatUntilMs = nowMs + weapon.overheatLockoutMs
        }
        return FireResult.Fired(
            damage = effectiveDamage(),
            remainingAmmo = ammo,
            heat = heat
        )
    }

    fun startReload(nowMs: Long): Boolean {
        if (reloadEndsAtMs > nowMs || ammo >= effectiveMaxAmmo()) return false
        reloadEndsAtMs = nowMs + weapon.reloadTimeMs
        return true
    }

    fun triggerCooldownDevice(nowMs: Long): Boolean {
        if (nowMs < cooldownDeviceReadyAtMs) return false
        heat = 0f
        isOverheated = false
        overheatUntilMs = 0L
        cooldownDeviceReadyAtMs = nowMs + PowerUpType.COOLDOWN_DEVICE.cooldownMs
        return true
    }

    fun triggerFlashBang(nowMs: Long): Boolean {
        if (nowMs < flashBangReadyAtMs) return false
        flashBangReadyAtMs = nowMs + PowerUpType.FLASH_BANG.cooldownMs
        return true
    }

    fun applyFlashBangBlind(durationMs: Long = 3000L, nowMs: Long) {
        blindedUntilMs = maxOf(blindedUntilMs, nowMs + durationMs)
    }

    fun tick(deltaSec: Float, nowMs: Long) {
        if (reloadEndsAtMs in 1..nowMs) {
            ammo = effectiveMaxAmmo()
            reloadEndsAtMs = 0L
        }
        if (isOverheated && nowMs >= overheatUntilMs) {
            isOverheated = false
            heat = 40f
        } else if (!isOverheated && deltaSec > 0f && heat > 0f) {
            heat = (heat - effectiveCooldownPerSec() * deltaSec).coerceAtLeast(0f)
        }
    }
}
