package com.neontag.ar.multiplayer

import com.google.firebase.FirebaseApp
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import com.neontag.ar.model.PlayerProfile
import kotlinx.coroutines.tasks.await
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

interface RealtimeDbBackend {
    suspend fun createOrUpdateRoom(room: RoomState)
    suspend fun getRoom(roomCode: String): RoomState?
    suspend fun joinPlayer(roomCode: String, player: RoomPlayer)
    suspend fun removePlayer(roomCode: String, uid: String)
    suspend fun updatePlayer(roomCode: String, player: RoomPlayer)
    suspend fun updateRoomMetadata(roomCode: String, matchState: MatchState, evenFooting: Boolean, winnerUid: String?)
    fun observeRoom(roomCode: String, onUpdate: (RoomState?) -> Unit): () -> Unit
    suspend fun upsertLeaderboard(entry: LeaderboardEntry)
    suspend fun fetchLeaderboard(limit: Int = 20): List<LeaderboardEntry>
}

class InMemoryRealtimeDbBackend : RealtimeDbBackend {
    private val rooms = ConcurrentHashMap<String, RoomState>()
    private val listeners = ConcurrentHashMap<String, MutableList<(RoomState?) -> Unit>>()
    private val leaderboard = ConcurrentHashMap<String, LeaderboardEntry>()

    private fun notify(roomCode: String) {
        val state = rooms[roomCode]
        listeners[roomCode]?.toList()?.forEach { it(state) }
    }

    override suspend fun createOrUpdateRoom(room: RoomState) {
        rooms[room.roomCode] = room
        notify(room.roomCode)
    }

    override suspend fun getRoom(roomCode: String): RoomState? = rooms[roomCode]

    override suspend fun joinPlayer(roomCode: String, player: RoomPlayer) {
        val current = rooms[roomCode] ?: return
        rooms[roomCode] = current.copy(players = current.players + (player.uid to player))
        notify(roomCode)
    }

    override suspend fun removePlayer(roomCode: String, uid: String) {
        val current = rooms[roomCode] ?: return
        rooms[roomCode] = current.copy(players = current.players - uid)
        notify(roomCode)
    }

    override suspend fun updatePlayer(roomCode: String, player: RoomPlayer) {
        val current = rooms[roomCode] ?: return
        if (!current.players.containsKey(player.uid)) return
        rooms[roomCode] = current.copy(players = current.players + (player.uid to player))
        notify(roomCode)
    }

    override suspend fun updateRoomMetadata(
        roomCode: String,
        matchState: MatchState,
        evenFooting: Boolean,
        winnerUid: String?
    ) {
        val current = rooms[roomCode] ?: return
        rooms[roomCode] = current.copy(
            matchState = matchState,
            evenFooting = evenFooting,
            winnerUid = winnerUid
        )
        notify(roomCode)
    }

    override fun observeRoom(roomCode: String, onUpdate: (RoomState?) -> Unit): () -> Unit {
        val list = listeners.getOrPut(roomCode) { mutableListOf() }
        list.add(onUpdate)
        onUpdate(rooms[roomCode])
        return {
            listeners[roomCode]?.remove(onUpdate)
        }
    }

    override suspend fun upsertLeaderboard(entry: LeaderboardEntry) {
        leaderboard[entry.uid] = entry
    }

    override suspend fun fetchLeaderboard(limit: Int): List<LeaderboardEntry> {
        return leaderboard.values
            .sortedWith(compareByDescending<LeaderboardEntry> { it.pvpWins }.thenByDescending { it.xp })
            .take(limit)
    }

    /** Simulates Firebase onDisconnect().removeValue() in tests */
    suspend fun simulateDisconnect(roomCode: String, uid: String) {
        removePlayer(roomCode, uid)
    }
}

class FirebaseRealtimeDbBackend : RealtimeDbBackend {
    private val db by lazy { FirebaseDatabase.getInstance().reference }

    override suspend fun createOrUpdateRoom(room: RoomState) {
        db.child("rooms").child(room.roomCode).setValue(room).await()
        val hostPlayer = room.players[room.hostUid]
        if (hostPlayer != null) {
            db.child("rooms").child(room.roomCode).child("players").child(hostPlayer.uid)
                .onDisconnect().removeValue()
        }
    }

    override suspend fun getRoom(roomCode: String): RoomState? {
        val snap = db.child("rooms").child(roomCode).get().await()
        return snap.getValue(RoomState::class.java)
    }

    override suspend fun joinPlayer(roomCode: String, player: RoomPlayer) {
        val playerRef = db.child("rooms").child(roomCode).child("players").child(player.uid)
        playerRef.onDisconnect().removeValue()
        playerRef.setValue(player).await()
    }

    override suspend fun removePlayer(roomCode: String, uid: String) {
        db.child("rooms").child(roomCode).child("players").child(uid).removeValue().await()
    }

    override suspend fun updatePlayer(roomCode: String, player: RoomPlayer) {
        db.child("rooms").child(roomCode).child("players").child(player.uid).setValue(player).await()
    }

    override suspend fun updateRoomMetadata(
        roomCode: String,
        matchState: MatchState,
        evenFooting: Boolean,
        winnerUid: String?
    ) {
        val updates = mapOf(
            "matchState" to matchState.name,
            "evenFooting" to evenFooting,
            "winnerUid" to winnerUid
        )
        db.child("rooms").child(roomCode).updateChildren(updates).await()
    }

    override fun observeRoom(roomCode: String, onUpdate: (RoomState?) -> Unit): () -> Unit {
        val ref = db.child("rooms").child(roomCode)
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                onUpdate(snapshot.getValue(RoomState::class.java))
            }
            override fun onCancelled(error: DatabaseError) = Unit
        }
        ref.addValueEventListener(listener)
        return { ref.removeEventListener(listener) }
    }

    override suspend fun upsertLeaderboard(entry: LeaderboardEntry) {
        db.child("leaderboard").child(entry.uid).setValue(entry).await()
    }

    override suspend fun fetchLeaderboard(limit: Int): List<LeaderboardEntry> {
        val snap = db.child("leaderboard").get().await()
        return snap.children.mapNotNull { it.getValue(LeaderboardEntry::class.java) }
            .sortedWith(compareByDescending<LeaderboardEntry> { it.pvpWins }.thenByDescending { it.xp })
            .take(limit)
    }
}

class RoomManager(
    private val backend: RealtimeDbBackend,
    private val random: Random = Random.Default
) {
    companion object {
        private const val CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ"
        const val RESPAWN_DELAY_MS = 4_000L
        const val FLASHBANG_DURATION_MS = 3_000L

        fun createDefaultBackend(context: android.content.Context): RealtimeDbBackend {
            return if (FirebaseApp.getApps(context).isNotEmpty()) {
                FirebaseRealtimeDbBackend()
            } else {
                sharedMockBackend
            }
        }

        val sharedMockBackend = InMemoryRealtimeDbBackend()
    }

    fun generateRoomCode(): String {
        return (1..4).map { CODE_CHARS[random.nextInt(CODE_CHARS.length)] }.joinToString("")
    }

    suspend fun createRoom(
        host: PlayerProfile,
        mode: RoomMode,
        evenFooting: Boolean,
        scoreLimit: Int = 10
    ): RoomState {
        val code = generateRoomCode()
        val team = if (mode == RoomMode.TEAMS_3V3) "CYAN" else "FFA"
        val hostPlayer = RoomPlayer(
            uid = host.uid,
            displayName = host.displayName,
            rankBadge = host.rankTier.badge,
            team = team,
            isHost = true
        )
        val room = RoomState(
            roomCode = code,
            hostUid = host.uid,
            mode = mode,
            evenFooting = evenFooting,
            matchState = MatchState.LOBBY,
            scoreLimit = scoreLimit,
            players = mapOf(host.uid to hostPlayer)
        )
        backend.createOrUpdateRoom(room)
        return room
    }

    suspend fun joinRoom(roomCode: String, profile: PlayerProfile): Result<RoomState> {
        val normalized = roomCode.trim().uppercase()
        if (normalized.length != 4) {
            return Result.failure(IllegalArgumentException("Room code must be 4 letters."))
        }
        val room = backend.getRoom(normalized)
            ?: return Result.failure(IllegalStateException("Room $normalized not found."))
        if (room.players.size >= room.mode.maxPlayers && !room.players.containsKey(profile.uid)) {
            return Result.failure(IllegalStateException("Room $normalized is full (${room.mode.maxPlayers} max)."))
        }

        val team = if (room.mode == RoomMode.TEAMS_3V3) {
            val cyanCount = room.players.values.count { it.team == "CYAN" }
            val magentaCount = room.players.values.count { it.team == "MAGENTA" }
            if (cyanCount <= magentaCount) "CYAN" else "MAGENTA"
        } else {
            "FFA"
        }

        val player = RoomPlayer(
            uid = profile.uid,
            displayName = profile.displayName,
            rankBadge = profile.rankTier.badge,
            team = team,
            isHost = profile.uid == room.hostUid
        )
        backend.joinPlayer(normalized, player)
        return Result.success(backend.getRoom(normalized) ?: room)
    }

    suspend fun startMatch(roomCode: String, evenFooting: Boolean) {
        val current = backend.getRoom(roomCode)
        if (current != null) {
            val resetPlayers = current.players.mapValues { (_, p) ->
                p.copy(hp = 100, shield = 50, respawnAtMs = 0L, blindedUntilMs = 0L, loadedIntoArena = false)
            }
            backend.createOrUpdateRoom(
                current.copy(
                    matchState = MatchState.ACTIVE,
                    evenFooting = evenFooting,
                    winnerUid = null,
                    lastSurvivorName = null,
                    killFeed = emptyList(),
                    players = resetPlayers
                )
            )
        } else {
            backend.updateRoomMetadata(roomCode, MatchState.ACTIVE, evenFooting, null)
        }
    }

    /**
     * Explicit arena-load acknowledgement to prevent stuck players ("Enakku game-ey varaliye!").
     */
    suspend fun confirmPlayerLoaded(roomCode: String, uid: String): RoomState? {
        val room = backend.getRoom(roomCode) ?: return null
        val player = room.players[uid] ?: return room
        backend.updatePlayer(roomCode, player.copy(loadedIntoArena = true))
        return backend.getRoom(roomCode)
    }

    suspend fun getUnloadedPlayers(roomCode: String): List<RoomPlayer> {
        val room = backend.getRoom(roomCode) ?: return emptyList()
        return room.players.values.filter { !it.loadedIntoArena }
    }

    /**
     * Cleanly resets HP, shield, blind timers, and kill feed for Round 2 / Final Round.
     */
    suspend fun startNextRound(roomCode: String): RoomState? {
        val room = backend.getRoom(roomCode) ?: return null
        val resetPlayers = room.players.mapValues { (_, p) ->
            p.copy(hp = 100, shield = 50, respawnAtMs = 0L, blindedUntilMs = 0L)
        }
        val next = room.copy(
            matchState = MatchState.ACTIVE,
            roundNumber = room.roundNumber + 1,
            winnerUid = null,
            lastSurvivorName = null,
            killFeed = emptyList(),
            players = resetPlayers
        )
        backend.createOrUpdateRoom(next)
        return next
    }

    suspend fun setEvenFooting(roomCode: String, evenFooting: Boolean) {
        val room = backend.getRoom(roomCode) ?: return
        backend.updateRoomMetadata(roomCode, room.matchState, evenFooting, room.winnerUid)
    }

    suspend fun applyHit(
        roomCode: String,
        attackerUid: String,
        targetUid: String,
        damage: Int,
        nowMs: Long = System.currentTimeMillis(),
        isHeadshot: Boolean = false
    ): RoomState? {
        val room = backend.getRoom(roomCode) ?: return null
        if (room.matchState != MatchState.ACTIVE) return room
        val target = room.players[targetUid] ?: return room
        val attacker = room.players[attackerUid] ?: return room
        if (attackerUid == targetUid) return room
        if (target.respawnAtMs > nowMs) return room // Still respawning
        if (room.mode == RoomMode.TEAMS_3V3 && attacker.team == target.team) return room

        var remaining = damage.coerceAtLeast(1)
        var newShield = target.shield.coerceAtLeast(0)
        var newHp = target.hp.coerceAtLeast(0)
        if (newShield > 0) {
            val absorbed = minOf(newShield, remaining)
            newShield -= absorbed
            remaining -= absorbed
        }
        if (remaining > 0) {
            newHp = (newHp - remaining).coerceAtLeast(0)
        }

        if (newHp == 0) {
            val updatedTarget = target.copy(
                hp = 0,
                shield = 0,
                deaths = target.deaths + 1,
                blindedUntilMs = 0L,
                respawnAtMs = nowMs + RESPAWN_DELAY_MS
            )
            val updatedAttacker = attacker.copy(kills = attacker.kills + 1)
            val updatedPlayers = room.players + (targetUid to updatedTarget) + (attackerUid to updatedAttacker)

            val isFirstBlood = room.killFeed.isEmpty()
            val event = KillFeedEvent(
                attackerUid = attacker.uid,
                attackerName = attacker.displayName,
                victimUid = target.uid,
                victimName = target.displayName,
                isHeadshot = isHeadshot,
                isFirstBlood = isFirstBlood,
                timestampMs = nowMs
            )
            val newFeed = (room.killFeed + event).takeLast(12)
            val alivePlayers = updatedPlayers.values.filter { it.hp > 0 }
            val lastSurvivor = if (alivePlayers.size == 1) alivePlayers.first().displayName else null
            val reachedLimit = updatedAttacker.kills >= room.scoreLimit

            backend.createOrUpdateRoom(
                room.copy(
                    matchState = if (reachedLimit) MatchState.FINISHED else room.matchState,
                    winnerUid = if (reachedLimit) updatedAttacker.uid else room.winnerUid,
                    lastSurvivorName = lastSurvivor,
                    killFeed = newFeed,
                    players = updatedPlayers
                )
            )
        } else {
            backend.updatePlayer(roomCode, target.copy(hp = newHp, shield = newShield))
        }
        return backend.getRoom(roomCode)
    }

    suspend fun applyFlashBangToOpponents(
        roomCode: String,
        attackerUid: String,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val room = backend.getRoom(roomCode) ?: return
        val attacker = room.players[attackerUid] ?: return
        for (p in room.players.values) {
            if (p.uid == attackerUid) continue
            if (room.mode == RoomMode.TEAMS_3V3 && p.team == attacker.team) continue
            backend.updatePlayer(roomCode, p.copy(blindedUntilMs = nowMs + FLASHBANG_DURATION_MS))
        }
    }

    suspend fun checkAndRespawn(roomCode: String, uid: String, nowMs: Long = System.currentTimeMillis()): RoomPlayer? {
        val room = backend.getRoom(roomCode) ?: return null
        val player = room.players[uid] ?: return null
        if (player.hp == 0 && player.respawnAtMs in 1..nowMs) {
            val respawned = player.copy(hp = 100, shield = 50, respawnAtMs = 0L)
            backend.updatePlayer(roomCode, respawned)
            return respawned
        }
        return player
    }

    suspend fun leaveRoom(roomCode: String, uid: String) {
        backend.removePlayer(roomCode, uid)
    }

    fun observeRoom(roomCode: String, onUpdate: (RoomState?) -> Unit): () -> Unit {
        return backend.observeRoom(roomCode, onUpdate)
    }

    suspend fun syncLeaderboard(profile: PlayerProfile) {
        backend.upsertLeaderboard(
            LeaderboardEntry(
                uid = profile.uid,
                displayName = profile.displayName,
                rankTitle = profile.rankTier.title,
                rankBadge = profile.rankTier.badge,
                xp = profile.xp,
                soloBestWave = profile.soloBestWave,
                pvpWins = profile.pvpWins
            )
        )
    }

    suspend fun getLeaderboard(limit: Int = 20): List<LeaderboardEntry> {
        return backend.fetchLeaderboard(limit)
    }
}
