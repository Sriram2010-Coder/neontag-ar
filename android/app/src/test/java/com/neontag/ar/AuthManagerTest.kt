package com.neontag.ar

import com.neontag.ar.auth.AuthGateway
import com.neontag.ar.auth.AuthIdentity
import com.neontag.ar.auth.AuthManager
import com.neontag.ar.auth.AuthOutcome
import com.neontag.ar.data.CloudProfileSync
import com.neontag.ar.data.InMemoryCloudProfileBackend
import com.neontag.ar.data.InMemoryProfileStorage
import com.neontag.ar.data.ProfileRepository
import com.neontag.ar.model.LootRarity
import com.neontag.ar.model.PlayerProfile
import com.google.gson.Gson
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeAuthGateway(
    var configured: Boolean,
    var current: AuthIdentity? = null
) : AuthGateway {
    override fun isFirebaseConfigured(): Boolean = configured
    override suspend fun signInWithGoogleIdToken(idToken: String): AuthIdentity? {
        if (!configured || idToken.isBlank()) return null
        current = AuthIdentity(
            uid = "uid_google_123",
            displayName = "Aria Neon",
            photoUrl = "https://example.com/aria.png"
        )
        return current
    }
    override suspend fun signInWithEmail(email: String, password: String): AuthIdentity? {
        if (!configured || email.isBlank() || password.length < 6) return null
        current = AuthIdentity(uid = "uid_email_1", displayName = email.substringBefore("@"), photoUrl = null)
        return current
    }
    override suspend fun createAccountWithEmail(email: String, password: String): AuthIdentity? {
        return signInWithEmail(email, password)
    }
    override suspend fun sendPasswordResetEmail(email: String): Boolean = configured && email.contains("@")
    override fun currentIdentity(): AuthIdentity? = current
    override fun signOut() {
        current = null
    }
}

class AuthManagerTest {

    @Test
    fun `guest fallback activates cleanly when google-services json is absent`() = runTest {
        val repo = ProfileRepository(InMemoryProfileStorage())
        val auth = AuthManager(repo, FakeAuthGateway(configured = false))

        val outcome = auth.completeSignInWithTokenForTest("any_token")
        assertTrue(outcome is AuthOutcome.GuestFallback)
        val profile = repo.getProfile()
        assertTrue(profile.isGuest)
        assertTrue(profile.uid.startsWith("guest_"))
    }

    @Test
    fun `google sign-in preserves earned xp coins and loot boxes while updating identity`() = runTest {
        val storage = InMemoryProfileStorage()
        val repo = ProfileRepository(storage)
        repo.recordDroneKillImmediate(coinsEarned = 300, xpEarned = 600, chestRarity = LootRarity.EPIC)

        val auth = AuthManager(repo, FakeAuthGateway(configured = true))
        val outcome = auth.completeSignInWithTokenForTest("valid_google_id_token")
        assertTrue(outcome is AuthOutcome.SignedIn)

        val profile = storage.load()!!
        assertFalse(profile.isGuest)
        assertEquals("uid_google_123", profile.uid)
        assertEquals("Aria Neon", profile.displayName)
        assertEquals("https://example.com/aria.png", profile.photoUrl)
        assertEquals(550, profile.coins)
        assertEquals(600, profile.xp)
        assertEquals(1, profile.lootBoxes.size)
    }

    @Test
    fun `gmail sign-in restores cloud save and merges match history`() = runTest {
        val backend = InMemoryCloudProfileBackend()
        val cloudProfile = PlayerProfile(
            uid = "uid_google_123",
            displayName = "Aria Neon",
            isGuest = false,
            xp = 2400,
            coins = 900,
            soloBestWave = 14
        )
        backend.pushProfileJson("uid_google_123", Gson().toJson(cloudProfile))

        val storage = InMemoryProfileStorage()
        val repo = ProfileRepository(storage)
        repo.recordMatchHistory("SOLO", "Wave 3", 80, 120, "AK-47")

        val cloudSync = CloudProfileSync(backend) { true }
        val auth = AuthManager(repo, FakeAuthGateway(configured = true), cloudSync)
        val outcome = auth.completeSignInWithTokenForTest("valid_google_id_token")
        assertTrue(outcome is AuthOutcome.SignedIn)

        val merged = storage.load()!!
        assertEquals(900, merged.coins)
        assertEquals(2400, merged.xp)
        assertEquals(14, merged.soloBestWave)
        assertEquals(1, merged.matchHistory.size)
    }
}
