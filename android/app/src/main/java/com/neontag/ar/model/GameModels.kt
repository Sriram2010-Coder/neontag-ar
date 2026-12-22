package com.neontag.ar.model

enum class WeaponCategory(val label: String) {
    ASSAULT("AR"),
    SMG("SMG"),
    SHOTGUN("SG"),
    PISTOL("HG"),
    SNIPER("SR")
}

enum class WeaponType(
    val displayName: String,
    val codeName: String,
    val category: WeaponCategory,
    val priceCoins: Int,
    val damage: Int,
    val fireRateMs: Long,
    val maxAmmo: Int,
    val reloadTimeMs: Long,
    val heatPerShot: Float,
    val cooldownPerSec: Float,
    val overheatLockoutMs: Long,
    val reticleRadiusPx: Float,
    val spriteKey: String
) {
    AK47(
        displayName = "AK-47",
        codeName = "AK-47",
        category = WeaponCategory.ASSAULT,
        priceCoins = 0, // FREE starter!
        damage = 32,
        fireRateMs = 155L,
        maxAmmo = 30,
        reloadTimeMs = 1450L,
        heatPerShot = 7.0f,
        cooldownPerSec = 25f,
        overheatLockoutMs = 1800L,
        reticleRadiusPx = 62f,
        spriteKey = "ak47"
    ),
    M4A1(
        displayName = "M4A1",
        codeName = "M4A1",
        category = WeaponCategory.ASSAULT,
        priceCoins = 0, // FREE starter!
        damage = 25,
        fireRateMs = 130L,
        maxAmmo = 30,
        reloadTimeMs = 1250L,
        heatPerShot = 6.0f,
        cooldownPerSec = 28f,
        overheatLockoutMs = 1600L,
        reticleRadiusPx = 64f,
        spriteKey = "pulse_rifle"
    ),
    MP5(
        displayName = "MP5",
        codeName = "MP5",
        category = WeaponCategory.SMG,
        priceCoins = 0, // FREE starter!
        damage = 19,
        fireRateMs = 95L,
        maxAmmo = 30,
        reloadTimeMs = 1100L,
        heatPerShot = 4.5f,
        cooldownPerSec = 32f,
        overheatLockoutMs = 1400L,
        reticleRadiusPx = 68f,
        spriteKey = "mp5"
    ),
    DEAGLE_50(
        displayName = "Desert Eagle .50",
        codeName = "DEAGLE .50",
        category = WeaponCategory.PISTOL,
        priceCoins = 0, // FREE starter!
        damage = 48,
        fireRateMs = 340L,
        maxAmmo = 7,
        reloadTimeMs = 1150L,
        heatPerShot = 15f,
        cooldownPerSec = 30f,
        overheatLockoutMs = 1600L,
        reticleRadiusPx = 56f,
        spriteKey = "rail_pistol"
    ),
    SPAS_12(
        displayName = "SPAS-12",
        codeName = "SPAS-12",
        category = WeaponCategory.SHOTGUN,
        priceCoins = 300, // F2P-friendly!
        damage = 68,
        fireRateMs = 520L,
        maxAmmo = 8,
        reloadTimeMs = 1600L,
        heatPerShot = 18f,
        cooldownPerSec = 26f,
        overheatLockoutMs = 1900L,
        reticleRadiusPx = 82f,
        spriteKey = "spas12"
    ),
    P90(
        displayName = "FN P90",
        codeName = "P90",
        category = WeaponCategory.SMG,
        priceCoins = 350,
        damage = 17,
        fireRateMs = 82L,
        maxAmmo = 50,
        reloadTimeMs = 1500L,
        heatPerShot = 3.5f,
        cooldownPerSec = 34f,
        overheatLockoutMs = 1400L,
        reticleRadiusPx = 70f,
        spriteKey = "p90"
    ),
    SCAR_H(
        displayName = "SCAR-H",
        codeName = "SCAR-H",
        category = WeaponCategory.ASSAULT,
        priceCoins = 450,
        damage = 38,
        fireRateMs = 175L,
        maxAmmo = 20,
        reloadTimeMs = 1350L,
        heatPerShot = 8.5f,
        cooldownPerSec = 26f,
        overheatLockoutMs = 1750L,
        reticleRadiusPx = 60f,
        spriteKey = "scarh"
    ),
    AWP(
        displayName = "AWP Sniper",
        codeName = "AWP",
        category = WeaponCategory.SNIPER,
        priceCoins = 500,
        damage = 96,
        fireRateMs = 760L,
        maxAmmo = 5,
        reloadTimeMs = 1700L,
        heatPerShot = 24f,
        cooldownPerSec = 24f,
        overheatLockoutMs = 1900L,
        reticleRadiusPx = 46f,
        spriteKey = "awp"
    );

    companion object {
        // Backward compatibility aliases for saved profiles / tests
        val PULSE_RIFLE: WeaponType get() = M4A1
        val RAIL_PISTOL: WeaponType get() = DEAGLE_50
    }
}

enum class AttachmentSlot(
    val label: String,
    val statLabel: String,
    val maxTier: Int,
    val unit: String,
    val baseCost: Int
) {
    MUZZLE("MUZZLE", "Fire Rate", 3, "MS", 100),
    BARREL("BARREL", "Damage", 3, "DMG", 120),
    OPTIC("OPTIC", "Reticle Lock", 3, "PX", 90),
    CORE("CORE", "Cooling", 3, "/S", 110),
    GRIP("GRIP", "Mag Capacity", 3, "RDS", 80);

    fun upgradeCost(currentTier: Int): Int = baseCost * currentTier.coerceAtLeast(1)
}

data class WeaponUpgrades(
    val muzzleTier: Int = 1,
    val barrelTier: Int = 1,
    val opticTier: Int = 1,
    val coreTier: Int = 1,
    val gripTier: Int = 1
) {
    fun tierFor(slot: AttachmentSlot): Int = when (slot) {
        AttachmentSlot.MUZZLE -> muzzleTier
        AttachmentSlot.BARREL -> barrelTier
        AttachmentSlot.OPTIC -> opticTier
        AttachmentSlot.CORE -> coreTier
        AttachmentSlot.GRIP -> gripTier
    }

    fun withUpgraded(slot: AttachmentSlot): WeaponUpgrades = when (slot) {
        AttachmentSlot.MUZZLE -> copy(muzzleTier = (muzzleTier + 1).coerceAtMost(slot.maxTier))
        AttachmentSlot.BARREL -> copy(barrelTier = (barrelTier + 1).coerceAtMost(slot.maxTier))
        AttachmentSlot.OPTIC -> copy(opticTier = (opticTier + 1).coerceAtMost(slot.maxTier))
        AttachmentSlot.CORE -> copy(coreTier = (coreTier + 1).coerceAtMost(slot.maxTier))
        AttachmentSlot.GRIP -> copy(gripTier = (gripTier + 1).coerceAtMost(slot.maxTier))
    }

    val totalLevel: Int get() = muzzleTier + barrelTier + opticTier + coreTier + gripTier - 4
}

enum class PowerUpType(
    val displayName: String,
    val description: String,
    val cooldownMs: Long
) {
    COOLDOWN_DEVICE(
        displayName = "Cooldown Device",
        description = "Instantly vents 100% weapon heat and clears overheat.",
        cooldownMs = 10_000L
    ),
    FLASH_BANG(
        displayName = "Flash Bang",
        description = "Blinds and disrupts targeted opponents for 3.0s.",
        cooldownMs = 14_000L
    )
}

enum class LootRarity(
    val displayName: String,
    val colorHex: Long,
    val bonusCoins: Int
) {
    COMMON("Common", 0xFF9E9E9E, 50),
    RARE("Rare", 0xFF00E5FF, 150),
    EPIC("Epic", 0xFFD500F9, 350),
    LEGENDARY("Legendary", 0xFFFFD600, 800)
}

data class WeaponSkin(
    val id: String,
    val name: String,
    val rarity: LootRarity,
    val primaryColorHex: Long,
    val accentColorHex: Long,
    val damageBonusPct: Int = 0
)

object SkinCatalog {
    val allSkins: List<WeaponSkin> = listOf(
        WeaponSkin("neon_cyan", "Factory Spec", LootRarity.COMMON, 0xFF00F0FF, 0xFF0066FF, 0),
        WeaponSkin("cobalt_strike", "Cobalt Strike", LootRarity.COMMON, 0xFF2979FF, 0xFF82B1FF, 0),
        WeaponSkin("emerald_grid", "Emerald Grid", LootRarity.RARE, 0xFF00E676, 0xFF69F0AE, 4),
        WeaponSkin("solar_flare", "Solar Flare", LootRarity.RARE, 0xFFFF6D00, 0xFFFFAB40, 5),
        WeaponSkin("void_purple", "Void Purple", LootRarity.EPIC, 0xFFD500F9, 0xFFEA80FC, 8),
        WeaponSkin("crimson_apex", "Crimson Apex", LootRarity.EPIC, 0xFFFF1744, 0xFFFF8A80, 10),
        WeaponSkin("gold_sovereign", "Gold Sovereign", LootRarity.LEGENDARY, 0xFFFFD600, 0xFFFFFF8D, 15)
    )

    fun byId(id: String): WeaponSkin = allSkins.firstOrNull { it.id == id } ?: allSkins.first()
}

data class LootBox(
    val id: String,
    val rarity: LootRarity,
    val earnedAtMs: Long,
    val opened: Boolean = false,
    val rewardSummary: String = ""
)

/**
 * Military / Army Rank Ladder (directly fulfilling player review requests).
 */
enum class RankTier(
    val title: String,
    val badge: String,
    val minXp: Int,
    val colorHex: Long
) {
    RECRUIT("Private", "PVT", 0, 0xFF90A4AE),
    STRIKER("Corporal", "CPL", 500, 0xFF00E5FF),
    VANGUARD("Sergeant", "SGT", 1500, 0xFF00E676),
    PHANTOM("Lieutenant", "LT", 3500, 0xFF4768FF),
    CYBERLORD("Major", "MAJ", 7000, 0xFFFF6D00),
    APEX_LEGEND("General", "GEN", 12000, 0xFFFFD600);

    companion object {
        fun fromXp(xp: Int): RankTier {
            return entries.lastOrNull { xp >= it.minXp } ?: RECRUIT
        }
    }
}

data class MatchHistoryEntry(
    val id: String = "",
    val mode: String = "SOLO",
    val summary: String = "",
    val coinsEarned: Int = 0,
    val xpEarned: Int = 0,
    val weaponUsed: String = "AK-47",
    val timestampMs: Long = 0L
)

data class PlayerProfile(
    val uid: String = "guest_local",
    val displayName: String = "NeonRunner",
    val photoUrl: String? = null,
    val isGuest: Boolean = true,
    val xp: Int = 0,
    val coins: Int = 250,
    val soloBestWave: Int = 0,
    val pvpWins: Int = 0,
    val unlockedSkinIds: List<String> = listOf("neon_cyan"),
    val unlockedWeaponIds: List<String> = listOf("AK47", "M4A1", "MP5", "DEAGLE_50"),
    val lootBoxes: List<LootBox> = emptyList(),
    val matchHistory: List<MatchHistoryEntry> = emptyList(),
    val equippedWeapon: WeaponType = WeaponType.AK47,
    val equippedSkinId: String = "neon_cyan",
    val powerUp1: PowerUpType = PowerUpType.COOLDOWN_DEVICE,
    val powerUp2: PowerUpType = PowerUpType.FLASH_BANG,
    val lastDailyClaimEpochDay: Long = -1L,
    val dailyStreak: Int = 0,
    val teamFilterEnabled: Boolean = false,
    val teamFilterColorHex: Int = 0xFF00E5FF.toInt(),
    val weaponUpgrades: Map<String, WeaponUpgrades> = emptyMap(),
    val hapticsEnabled: Boolean = true,
    val hideFlashes: Boolean = false,
    val soundEnabled: Boolean = true,
    val flickToReload: Boolean = true,
    val notificationsEnabled: Boolean = false,
    val diagnosticsEnabled: Boolean = false,
    val liteModeEnabled: Boolean = false,
    val invertXAim: Boolean = false,
    val hipSensitivity: Float = 1.0f,
    val adsSensitivity: Float = 0.65f,
    val aimHoldMode: Boolean = false
) {
    val rankTier: RankTier get() = RankTier.fromXp(xp)

    fun upgradesFor(weapon: WeaponType): WeaponUpgrades {
        return weaponUpgrades[weapon.name] ?: WeaponUpgrades()
    }

    fun isWeaponUnlocked(weapon: WeaponType): Boolean {
        return weapon.priceCoins == 0 || unlockedWeaponIds.contains(weapon.name)
    }
}
