package com.neontag.ar

import com.neontag.ar.data.InMemoryProfileStorage
import com.neontag.ar.data.ProfileRepository
import com.neontag.ar.model.LootRarity
import com.neontag.ar.model.RankTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileRepositoryTest {

    @Test
    fun `daily reward increments streak and grants loot box once per day`() {
        val repo = ProfileRepository(InMemoryProfileStorage())
        val day1 = repo.claimDailyReward(100L)
        assertTrue(day1.claimed)
        assertEquals(1, day1.streak)
        assertNotNull(day1.lootBoxAwarded)

        val day1Again = repo.claimDailyReward(100L)
        assertFalse(day1Again.claimed)

        val day2 = repo.claimDailyReward(101L)
        assertTrue(day2.claimed)
        assertEquals(2, day2.streak)
        assertEquals(LootRarity.RARE, day2.lootBoxAwarded?.rarity)
    }

    @Test
    fun `opening loot box unlocks skin or grants duplicate coins`() {
        val repo = ProfileRepository(InMemoryProfileStorage())
        repo.recordDroneKillImmediate(0, 0, LootRarity.LEGENDARY)
        val boxId = repo.getProfile().lootBoxes.first().id

        val openRes = repo.openLootBox(boxId)
        assertNotNull(openRes)
        assertTrue(repo.getProfile().lootBoxes.first().opened)
        assertTrue(repo.getProfile().unlockedSkinIds.contains("gold_sovereign"))
    }

    @Test
    fun `rank tier scales with xp`() {
        assertEquals(RankTier.RECRUIT, RankTier.fromXp(0))
        assertEquals(RankTier.STRIKER, RankTier.fromXp(500))
        assertEquals(RankTier.APEX_LEGEND, RankTier.fromXp(15000))
    }

    @Test
    fun `upgrading weapon attachment spends coins and increases tier`() {
        val repo = ProfileRepository(InMemoryProfileStorage())
        val initialCoins = repo.getProfile().coins // 250
        val ok = repo.upgradeWeaponAttachment(com.neontag.ar.model.WeaponType.PULSE_RIFLE, com.neontag.ar.model.AttachmentSlot.BARREL)
        assertTrue(ok)
        assertEquals(initialCoins - 120, repo.getProfile().coins)
        assertEquals(2, repo.getProfile().upgradesFor(com.neontag.ar.model.WeaponType.PULSE_RIFLE).barrelTier)
    }

    @Test
    fun `unlocking real-name weapon deducts affordable f2p price and equips`() {
        val repo = ProfileRepository(InMemoryProfileStorage())
        assertTrue(repo.getProfile().isWeaponUnlocked(com.neontag.ar.model.WeaponType.AK47))
        assertTrue(repo.getProfile().isWeaponUnlocked(com.neontag.ar.model.WeaponType.MP5))
        assertFalse(repo.getProfile().isWeaponUnlocked(com.neontag.ar.model.WeaponType.SPAS_12))

        repo.recordDroneKillImmediate(coinsEarned = 200, xpEarned = 100, chestRarity = null)
        assertTrue(repo.unlockWeapon(com.neontag.ar.model.WeaponType.SPAS_12))
        assertEquals(com.neontag.ar.model.WeaponType.SPAS_12, repo.getProfile().equippedWeapon)
    }

    @Test
    fun `settings toggles and display name persist immediately`() {
        val storage = InMemoryProfileStorage()
        val repo = ProfileRepository(storage)
        repo.updateDisplayName("ApexNova")
        repo.updateSettings(hapticsEnabled = false, hideFlashes = true, soundEnabled = false, flickToReload = false)
        val saved = storage.load()!!
        assertEquals("ApexNova", saved.displayName)
        assertFalse(saved.hapticsEnabled)
        assertTrue(saved.hideFlashes)
        assertFalse(saved.soundEnabled)
        assertFalse(saved.flickToReload)
    }
}
