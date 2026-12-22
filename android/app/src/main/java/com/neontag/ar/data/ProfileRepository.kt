package com.neontag.ar.data

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.neontag.ar.model.AttachmentSlot
import com.neontag.ar.model.LootBox
import com.neontag.ar.model.LootRarity
import com.neontag.ar.model.MatchHistoryEntry
import com.neontag.ar.model.PlayerProfile
import com.neontag.ar.model.PowerUpType
import com.neontag.ar.model.SkinCatalog
import com.neontag.ar.model.WeaponType
import com.neontag.ar.model.WeaponUpgrades
import java.util.UUID
import kotlin.random.Random

interface ProfileStorage {
    fun load(): PlayerProfile?
    fun save(profile: PlayerProfile)
}

class InMemoryProfileStorage(initial: PlayerProfile? = null) : ProfileStorage {
    private var current: PlayerProfile? = initial
    override fun load(): PlayerProfile? = current
    override fun save(profile: PlayerProfile) {
        current = profile
    }
}

class SharedPreferencesProfileStorage(context: Context) : ProfileStorage {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("neontag_profile_v1", Context.MODE_PRIVATE)
    private val gson = Gson()

    override fun load(): PlayerProfile? {
        val raw = prefs.getString("profile_json", null) ?: return null
        return runCatching {
            val loaded = gson.fromJson(raw, PlayerProfile::class.java) ?: return@runCatching null
            // Defensive migration for older saved profiles when enums/fields evolve (never lose coins/XP/crates!)
            @Suppress("USELESS_ELVIS")
            loaded.copy(
                equippedWeapon = loaded.equippedWeapon ?: WeaponType.AK47,
                unlockedWeaponIds = (loaded.unlockedWeaponIds ?: emptyList())
                    .ifEmpty { listOf("AK47", "M4A1", "MP5", "DEAGLE_50") }
                    .let { (it + listOf("AK47", "M4A1", "MP5", "DEAGLE_50")).distinct() },
                unlockedSkinIds = (loaded.unlockedSkinIds ?: listOf("neon_cyan")).ifEmpty { listOf("neon_cyan") },
                lootBoxes = loaded.lootBoxes ?: emptyList(),
                matchHistory = loaded.matchHistory ?: emptyList(),
                weaponUpgrades = loaded.weaponUpgrades ?: emptyMap(),
                powerUp1 = loaded.powerUp1 ?: PowerUpType.COOLDOWN_DEVICE,
                powerUp2 = loaded.powerUp2 ?: PowerUpType.FLASH_BANG,
                equippedSkinId = loaded.equippedSkinId ?: "neon_cyan",
                displayName = loaded.displayName ?: "NeonRunner",
                uid = loaded.uid ?: "guest_local"
            )
        }.getOrNull()
    }

    override fun save(profile: PlayerProfile) {
        prefs.edit().putString("profile_json", gson.toJson(profile)).apply()
    }
}

data class DailyRewardResult(
    val claimed: Boolean,
    val coinsAwarded: Int,
    val xpAwarded: Int,
    val lootBoxAwarded: LootBox?,
    val streak: Int
)

data class LootOpenResult(
    val box: LootBox,
    val coinsAwarded: Int,
    val unlockedSkinName: String?,
    val isDuplicateSkin: Boolean
)

class ProfileRepository(
    private val storage: ProfileStorage,
    private val random: Random = Random.Default
) {
    private var cached: PlayerProfile = storage.load() ?: PlayerProfile().also { storage.save(it) }

    fun getProfile(): PlayerProfile = cached

    @Synchronized
    fun updateProfile(transform: (PlayerProfile) -> PlayerProfile): PlayerProfile {
        val updated = transform(cached)
        cached = updated
        storage.save(updated)
        return updated
    }

    /**
     * Persists Solo coins, XP, and optional boss chest immediately on kill so exiting mid-match
     * never loses rewards.
     */
    @Synchronized
    fun recordDroneKillImmediate(
        coinsEarned: Int,
        xpEarned: Int,
        chestRarity: LootRarity?,
        nowMs: Long = System.currentTimeMillis()
    ): PlayerProfile {
        return updateProfile { profile ->
            val newBoxes = if (chestRarity != null) {
                profile.lootBoxes + LootBox(
                    id = UUID.randomUUID().toString(),
                    rarity = chestRarity,
                    earnedAtMs = nowMs
                )
            } else {
                profile.lootBoxes
            }
            profile.copy(
                coins = profile.coins + coinsEarned,
                xp = profile.xp + xpEarned,
                lootBoxes = newBoxes
            )
        }
    }

    @Synchronized
    fun recordWaveClearedImmediate(waveNumber: Int): PlayerProfile {
        return updateProfile { profile ->
            if (waveNumber > profile.soloBestWave) {
                profile.copy(soloBestWave = waveNumber)
            } else {
                profile
            }
        }
    }

    @Synchronized
    fun recordPvpWinImmediate(coinsEarned: Int = 200, xpEarned: Int = 250): PlayerProfile {
        return updateProfile { profile ->
            profile.copy(
                pvpWins = profile.pvpWins + 1,
                coins = profile.coins + coinsEarned,
                xp = profile.xp + xpEarned
            )
        }
    }

    @Synchronized
    fun claimDailyReward(epochDay: Long, nowMs: Long = System.currentTimeMillis()): DailyRewardResult {
        val current = cached
        if (current.lastDailyClaimEpochDay == epochDay) {
            return DailyRewardResult(
                claimed = false,
                coinsAwarded = 0,
                xpAwarded = 0,
                lootBoxAwarded = null,
                streak = current.dailyStreak
            )
        }
        val nextStreak = if (current.lastDailyClaimEpochDay == epochDay - 1L) {
            current.dailyStreak + 1
        } else {
            1
        }
        val coins = 100 + (nextStreak.coerceAtMost(7) * 50)
        val xp = 100 + (nextStreak.coerceAtMost(7) * 25)
        val boxRarity = when {
            nextStreak >= 7 -> LootRarity.LEGENDARY
            nextStreak >= 4 -> LootRarity.EPIC
            nextStreak >= 2 -> LootRarity.RARE
            else -> LootRarity.COMMON
        }
        val box = LootBox(
            id = UUID.randomUUID().toString(),
            rarity = boxRarity,
            earnedAtMs = nowMs
        )
        updateProfile { profile ->
            profile.copy(
                coins = profile.coins + coins,
                xp = profile.xp + xp,
                lootBoxes = profile.lootBoxes + box,
                lastDailyClaimEpochDay = epochDay,
                dailyStreak = nextStreak
            )
        }
        return DailyRewardResult(
            claimed = true,
            coinsAwarded = coins,
            xpAwarded = xp,
            lootBoxAwarded = box,
            streak = nextStreak
        )
    }

    @Synchronized
    fun openLootBox(boxId: String): LootOpenResult? {
        val target = cached.lootBoxes.firstOrNull { it.id == boxId && !it.opened } ?: return null
        val candidates = SkinCatalog.allSkins.filter { it.rarity == target.rarity }
            .ifEmpty { SkinCatalog.allSkins }
        val rolledSkin = candidates[random.nextInt(candidates.size)]
        val alreadyOwned = cached.unlockedSkinIds.contains(rolledSkin.id)
        val coins = target.rarity.bonusCoins + if (alreadyOwned) target.rarity.bonusCoins else 0
        val summary = if (alreadyOwned) {
            "${rolledSkin.name} (Duplicate -> +$coins Coins)"
        } else {
            "Unlocked ${rolledSkin.name} + $coins Coins"
        }

        val updatedBox = target.copy(opened = true, rewardSummary = summary)
        updateProfile { profile ->
            profile.copy(
                coins = profile.coins + coins,
                unlockedSkinIds = if (alreadyOwned) profile.unlockedSkinIds else profile.unlockedSkinIds + rolledSkin.id,
                lootBoxes = profile.lootBoxes.map { if (it.id == boxId) updatedBox else it }
            )
        }
        return LootOpenResult(
            box = updatedBox,
            coinsAwarded = coins,
            unlockedSkinName = rolledSkin.name,
            isDuplicateSkin = alreadyOwned
        )
    }

    @Synchronized
    fun updateLoadout(
        weapon: WeaponType,
        skinId: String,
        powerUp1: PowerUpType,
        powerUp2: PowerUpType
    ): PlayerProfile {
        return updateProfile { profile ->
            val validSkin = if (profile.unlockedSkinIds.contains(skinId)) skinId else profile.equippedSkinId
            profile.copy(
                equippedWeapon = weapon,
                equippedSkinId = validSkin,
                powerUp1 = powerUp1,
                powerUp2 = powerUp2
            )
        }
    }

    @Synchronized
    fun updateTeamFilter(enabled: Boolean, colorHex: Int): PlayerProfile {
        return updateProfile { profile ->
            profile.copy(
                teamFilterEnabled = enabled,
                teamFilterColorHex = colorHex
            )
        }
    }

    @Synchronized
    fun setAuthIdentity(
        uid: String,
        displayName: String,
        photoUrl: String?,
        isGuest: Boolean
    ): PlayerProfile {
        return updateProfile { profile ->
            profile.copy(
                uid = uid,
                displayName = displayName,
                photoUrl = photoUrl,
                isGuest = isGuest
            )
        }
    }

    @Synchronized
    fun upgradeWeaponAttachment(weapon: WeaponType, slot: AttachmentSlot): Boolean {
        val current = cached
        val upgrades = current.upgradesFor(weapon)
        val tier = upgrades.tierFor(slot)
        if (tier >= slot.maxTier) return false
        val cost = slot.upgradeCost(tier)
        if (current.coins < cost) return false
        val nextUpgrades = upgrades.withUpgraded(slot)
        updateProfile { profile ->
            profile.copy(
                coins = profile.coins - cost,
                weaponUpgrades = profile.weaponUpgrades + (weapon.name to nextUpgrades)
            )
        }
        return true
    }

    @Synchronized
    fun equipSkin(skinId: String): PlayerProfile {
        return updateProfile { profile ->
            if (profile.unlockedSkinIds.contains(skinId)) {
                profile.copy(equippedSkinId = skinId)
            } else {
                profile
            }
        }
    }

    @Synchronized
    fun equipWeapon(weapon: WeaponType): PlayerProfile {
        return updateProfile { profile ->
            if (profile.isWeaponUnlocked(weapon)) {
                profile.copy(equippedWeapon = weapon)
            } else {
                profile
            }
        }
    }

    @Synchronized
    fun unlockWeapon(weapon: WeaponType): Boolean {
        val current = cached
        if (current.isWeaponUnlocked(weapon)) return true
        if (current.coins < weapon.priceCoins) return false
        updateProfile { profile ->
            profile.copy(
                coins = profile.coins - weapon.priceCoins,
                unlockedWeaponIds = profile.unlockedWeaponIds + weapon.name,
                equippedWeapon = weapon
            )
        }
        return true
    }

    @Synchronized
    fun updateDisplayName(newName: String): PlayerProfile {
        val clean = newName.trim().take(18).ifBlank { "NeonRunner" }
        return updateProfile { profile ->
            profile.copy(displayName = clean)
        }
    }

    @Synchronized
    fun updateSettings(
        hapticsEnabled: Boolean = cached.hapticsEnabled,
        hideFlashes: Boolean = cached.hideFlashes,
        soundEnabled: Boolean = cached.soundEnabled,
        flickToReload: Boolean = cached.flickToReload,
        notificationsEnabled: Boolean = cached.notificationsEnabled,
        diagnosticsEnabled: Boolean = cached.diagnosticsEnabled,
        liteModeEnabled: Boolean = cached.liteModeEnabled,
        invertXAim: Boolean = cached.invertXAim,
        hipSensitivity: Float = cached.hipSensitivity,
        adsSensitivity: Float = cached.adsSensitivity,
        aimHoldMode: Boolean = cached.aimHoldMode
    ): PlayerProfile {
        return updateProfile { profile ->
            profile.copy(
                hapticsEnabled = hapticsEnabled,
                hideFlashes = hideFlashes,
                soundEnabled = soundEnabled,
                flickToReload = flickToReload,
                notificationsEnabled = notificationsEnabled,
                diagnosticsEnabled = diagnosticsEnabled,
                liteModeEnabled = liteModeEnabled,
                invertXAim = invertXAim,
                hipSensitivity = hipSensitivity.coerceIn(0.4f, 2.5f),
                adsSensitivity = adsSensitivity.coerceIn(0.25f, 1.8f),
                aimHoldMode = aimHoldMode
            )
        }
    }

    @Synchronized
    fun recordMatchHistory(
        mode: String,
        summary: String,
        coinsEarned: Int,
        xpEarned: Int,
        weaponUsed: String,
        nowMs: Long = System.currentTimeMillis()
    ): PlayerProfile {
        val entry = MatchHistoryEntry(
            id = UUID.randomUUID().toString(),
            mode = mode,
            summary = summary,
            coinsEarned = coinsEarned,
            xpEarned = xpEarned,
            weaponUsed = weaponUsed,
            timestampMs = nowMs
        )
        return updateProfile { profile ->
            profile.copy(matchHistory = (listOf(entry) + profile.matchHistory).take(30))
        }
    }

    @Synchronized
    fun resetAllProgress(): PlayerProfile {
        val fresh = PlayerProfile()
        cached = fresh
        storage.save(fresh)
        return fresh
    }
}
