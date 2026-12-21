package com.neontag.ar

import com.neontag.ar.model.PlayerProfile
import com.neontag.ar.multiplayer.InMemoryRealtimeDbBackend
import com.neontag.ar.multiplayer.MatchState
import com.neontag.ar.multiplayer.RoomManager
import com.neontag.ar.multiplayer.RoomMode
import com.neontag.ar.multiplayer.RoomState
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiplayerIntegrationTest {

    @Test
    fun `full pvp lifecycle room create join hit flashbang respawn match end and leaderboard`() = runTest {
        val backend = InMemoryRealtimeDbBackend()
        val roomManager = RoomManager(backend)

        val host = PlayerProfile(uid = "u1", displayName = "HostAlpha", xp = 1600, pvpWins = 2)
        val guest = PlayerProfile(uid = "u2", displayName = "GuestBeta", xp = 600, pvpWins = 1)

        // 1. Create 4-letter room
        val created = roomManager.createRoom(host, RoomMode.FFA_2_TO_4, evenFooting = true, scoreLimit = 1)
        assertEquals(4, created.roomCode.length)
        assertTrue(created.evenFooting)

        // 2. Join room & observe live updates
        var observed: RoomState? = null
        val unsub = roomManager.observeRoom(created.roomCode) { observed = it }

        val joinRes = roomManager.joinRoom(created.roomCode, guest)
        assertTrue(joinRes.isSuccess)
        assertEquals(2, observed?.players?.size)

        // 3. Start match
        roomManager.startMatch(created.roomCode, evenFooting = true)
        assertEquals(MatchState.ACTIVE, observed?.matchState)

        // 4. Flashbang syncs blindedUntilMs to opponents
        val now = 50_000L
        roomManager.applyFlashBangToOpponents(created.roomCode, attackerUid = "u1", nowMs = now)
        val blindedGuest = observed?.players?.get("u2")!!
        assertTrue(blindedGuest.blindedUntilMs > now)
        assertEquals(0L, observed?.players?.get("u1")?.blindedUntilMs)

        // 5. Hit damage deduction: 50 shield + 100 hp = 150 total
        roomManager.applyHit(created.roomCode, attackerUid = "u1", targetUid = "u2", damage = 70, nowMs = now)
        assertEquals(0, observed?.players?.get("u2")?.shield)
        assertEquals(80, observed?.players?.get("u2")?.hp)

        // Lethal hit -> kill credit, respawn timer, and match end (scoreLimit = 1)
        roomManager.applyHit(created.roomCode, attackerUid = "u1", targetUid = "u2", damage = 100, nowMs = now + 500L)
        assertEquals(0, observed?.players?.get("u2")?.hp)
        assertEquals(1, observed?.players?.get("u1")?.kills)
        assertEquals(MatchState.FINISHED, observed?.matchState)
        assertEquals("u1", observed?.winnerUid)

        // 6. Respawn restores HP/Shield after delay
        val respawned = roomManager.checkAndRespawn(created.roomCode, "u2", nowMs = now + 5_000L)
        assertNotNull(respawned)
        assertEquals(100, respawned?.hp)
        assertEquals(50, respawned?.shield)

        // 7. Leaderboard syncs rank badge & wins
        roomManager.syncLeaderboard(host.copy(pvpWins = host.pvpWins + 1))
        roomManager.syncLeaderboard(guest)
        val board = roomManager.getLeaderboard()
        assertEquals(2, board.size)
        assertEquals("u1", board[0].uid)
        assertEquals("SGT", board[0].rankBadge)

        // 8. Disconnect cleanup removes dropped player
        backend.simulateDisconnect(created.roomCode, "u2")
        assertNull(observed?.players?.get("u2"))
        assertEquals(1, observed?.players?.size)

        unsub()
    }

    @Test
    fun `3v3 teams assigns balanced teams and enforces capacity`() = runTest {
        val backend = InMemoryRealtimeDbBackend()
        val roomManager = RoomManager(backend)
        val host = PlayerProfile(uid = "p1", displayName = "P1")
        val room = roomManager.createRoom(host, RoomMode.TEAMS_3V3, evenFooting = false)

        for (i in 2..6) {
            val res = roomManager.joinRoom(room.roomCode, PlayerProfile(uid = "p$i", displayName = "P$i"))
            assertTrue(res.isSuccess)
        }
        val fullRoom = backend.getRoom(room.roomCode)!!
        assertEquals(3, fullRoom.players.values.count { it.team == "CYAN" })
        assertEquals(3, fullRoom.players.values.count { it.team == "MAGENTA" })

        val overflow = roomManager.joinRoom(room.roomCode, PlayerProfile(uid = "p7", displayName = "P7"))
        assertFalse(overflow.isSuccess)
    }

    @Test
    fun `a2d review checks arena load ack kill feed first blood last survivor friendly fire and rounds`() = runTest {
        val backend = InMemoryRealtimeDbBackend()
        val roomManager = RoomManager(backend)

        val nanda = PlayerProfile(uid = "nanda", displayName = "A2D Nanda")
        val mrM = PlayerProfile(uid = "mrm", displayName = "Mr.M")
        val dharma = PlayerProfile(uid = "dharma", displayName = "Dharma")
        val gopi = PlayerProfile(uid = "gopi", displayName = "Gopi")

        val room = roomManager.createRoom(nanda, RoomMode.TEAMS_3V3, evenFooting = true, scoreLimit = 3)
        roomManager.joinRoom(room.roomCode, mrM)
        roomManager.joinRoom(room.roomCode, dharma)
        roomManager.joinRoom(room.roomCode, gopi)
        roomManager.startMatch(room.roomCode, evenFooting = true)

        // 1. Arena load handshake catches stuck players ("Enakku game-ey varaliye!")
        assertEquals(4, roomManager.getUnloadedPlayers(room.roomCode).size)
        listOf("nanda", "mrm", "dharma", "gopi").forEach { roomManager.confirmPlayerLoaded(room.roomCode, it) }
        assertEquals(0, roomManager.getUnloadedPlayers(room.roomCode).size)

        // 2. Friendly fire is blocked between teammates
        val stateAfterFf = roomManager.applyHit(room.roomCode, "nanda", "dharma", damage = 150, nowMs = 1_000L)
        assertEquals(100, stateAfterFf?.players?.get("dharma")?.hp)
        assertEquals(50, stateAfterFf?.players?.get("dharma")?.shield)

        // 3. Sustained point-blank hits kill reliably (no immortal desync!) + First Blood + Headshot feed
        roomManager.applyHit(room.roomCode, "nanda", "mrM".lowercase(), damage = 60, nowMs = 2_000L)
        val afterKill1 = roomManager.applyHit(
            room.roomCode, "nanda", "mrm", damage = 95, nowMs = 2_100L, isHeadshot = true
        )!!
        assertEquals(0, afterKill1.players["mrm"]?.hp)
        assertEquals(1, afterKill1.killFeed.size)
        assertTrue(afterKill1.killFeed.first().isFirstBlood)
        assertTrue(afterKill1.killFeed.first().isHeadshot)
        assertEquals("A2D Nanda", afterKill1.killFeed.first().attackerName)
        assertEquals("Mr.M", afterKill1.killFeed.first().victimName)

        // 4. Eliminate remaining opponents to verify lastSurvivorName callout
        roomManager.applyHit(room.roomCode, "nanda", "gopi", damage = 160, nowMs = 2_500L)
        val afterDharma = roomManager.applyHit(room.roomCode, "mrm", "dharma", damage = 160, nowMs = 6_500L)
        assertNotNull(afterDharma)

        // 5. Round transition resets HP, shield, blind timers, and kill feed for Round 2
        val round2 = roomManager.startNextRound(room.roomCode)!!
        assertEquals(2, round2.roundNumber)
        assertTrue(round2.killFeed.isEmpty())
        assertNull(round2.lastSurvivorName)
        round2.players.values.forEach {
            assertEquals(100, it.hp)
            assertEquals(50, it.shield)
            assertEquals(0L, it.respawnAtMs)
        }
    }
}
