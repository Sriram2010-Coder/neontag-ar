package com.neontag.ar.data

import com.google.firebase.FirebaseApp
import com.google.firebase.database.FirebaseDatabase
import com.google.gson.Gson
import com.neontag.ar.model.PlayerProfile
import kotlinx.coroutines.tasks.await
import java.util.concurrent.ConcurrentHashMap

interface CloudProfileBackend {
    suspend fun pushProfileJson(uid: String, profileJson: String)
    suspend fun fetchProfileJson(uid: String): String?
}

class InMemoryCloudProfileBackend : CloudProfileBackend {
    private val store = ConcurrentHashMap<String, String>()
    override suspend fun pushProfileJson(uid: String, profileJson: String) {
        store[uid] = profileJson
    }
    override suspend fun fetchProfileJson(uid: String): String? = store[uid]
}

class FirebaseCloudProfileBackend : CloudProfileBackend {
    private val db by lazy { FirebaseDatabase.getInstance().reference }

    override suspend fun pushProfileJson(uid: String, profileJson: String) {
        db.child("users").child(uid).child("profileJson").setValue(profileJson).await()
    }

    override suspend fun fetchProfileJson(uid: String): String? {
        val snap = db.child("users").child(uid).child("profileJson").get().await()
        return snap.getValue(String::class.java)
    }
}

class CloudProfileSync(
    private val backend: CloudProfileBackend,
    private val isLiveFirebaseAvailable: () -> Boolean
) {
    private val gson = Gson()

    suspend fun pushProfile(profile: PlayerProfile): Boolean {
        if (profile.isGuest || profile.uid.startsWith("guest_") || !isLiveFirebaseAvailable()) {
            return false
        }
        return runCatching {
            backend.pushProfileJson(profile.uid, gson.toJson(profile))
            true
        }.getOrDefault(false)
    }

    /**
     * Fetches cloud save for [uid] and merges with [localProfile] so neither
     * local guest progress nor existing cloud progress is ever lost.
     */
    suspend fun pullAndMerge(uid: String, localProfile: PlayerProfile): PlayerProfile {
        if (!isLiveFirebaseAvailable()) return localProfile
        val raw = runCatching { backend.fetchProfileJson(uid) }.getOrNull() ?: return localProfile
        val cloud = runCatching { gson.fromJson(raw, PlayerProfile::class.java) }.getOrNull()
            ?: return localProfile

        val mergedHistory = (cloud.matchHistory + localProfile.matchHistory)
            .distinctBy { it.id.ifBlank { "${it.timestampMs}_${it.summary}" } }
            .sortedByDescending { it.timestampMs }
            .take(30)

        return localProfile.copy(
            xp = maxOf(localProfile.xp, cloud.xp),
            coins = maxOf(localProfile.coins, cloud.coins),
            soloBestWave = maxOf(localProfile.soloBestWave, cloud.soloBestWave),
            pvpWins = maxOf(localProfile.pvpWins, cloud.pvpWins),
            unlockedSkinIds = (cloud.unlockedSkinIds + localProfile.unlockedSkinIds).distinct(),
            unlockedWeaponIds = (cloud.unlockedWeaponIds + localProfile.unlockedWeaponIds).distinct(),
            lootBoxes = (cloud.lootBoxes + localProfile.lootBoxes).distinctBy { it.id },
            matchHistory = mergedHistory,
            dailyStreak = maxOf(localProfile.dailyStreak, cloud.dailyStreak),
            lastDailyClaimEpochDay = maxOf(localProfile.lastDailyClaimEpochDay, cloud.lastDailyClaimEpochDay)
        )
    }

    companion object {
        fun createDefault(context: android.content.Context): CloudProfileSync {
            return CloudProfileSync(
                backend = FirebaseCloudProfileBackend(),
                isLiveFirebaseAvailable = { FirebaseApp.getApps(context).isNotEmpty() }
            )
        }
    }
}
