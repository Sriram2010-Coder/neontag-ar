package com.neontag.ar.multiplayer

import com.neontag.ar.model.RankTier

enum class RoomMode(val displayName: String, val maxPlayers: Int) {
    FFA_2_TO_4("Free-for-All (2-4)", 4),
    TEAMS_3V3("3v3 Teams", 6)
}

enum class MatchState {
    LOBBY,
    ACTIVE,
    FINISHED
}

data class KillFeedEvent(
    val attackerUid: String = "",
    val attackerName: String = "",
    val victimUid: String = "",
    val victimName: String = "",
    val isHeadshot: Boolean = false,
    val isFirstBlood: Boolean = false,
    val timestampMs: Long = 0L
)

data class RoomPlayer(
    val uid: String = "",
    val displayName: String = "",
    val rankBadge: String = RankTier.RECRUIT.badge,
    val team: String = "FFA", // "FFA", "CYAN", or "MAGENTA"
    val hp: Int = 100,
    val shield: Int = 50,
    val kills: Int = 0,
    val deaths: Int = 0,
    val blindedUntilMs: Long = 0L,
    val respawnAtMs: Long = 0L,
    val isHost: Boolean = false,
    val loadedIntoArena: Boolean = false
)

data class RoomState(
    val roomCode: String = "",
    val hostUid: String = "",
    val mode: RoomMode = RoomMode.FFA_2_TO_4,
    val evenFooting: Boolean = false,
    val matchState: MatchState = MatchState.LOBBY,
    val scoreLimit: Int = 10,
    val roundNumber: Int = 1,
    val winnerUid: String? = null,
    val lastSurvivorName: String? = null,
    val killFeed: List<KillFeedEvent> = emptyList(),
    val players: Map<String, RoomPlayer> = emptyMap()
)

data class LeaderboardEntry(
    val uid: String = "",
    val displayName: String = "",
    val rankTitle: String = RankTier.RECRUIT.title,
    val rankBadge: String = RankTier.RECRUIT.badge,
    val xp: Int = 0,
    val soloBestWave: Int = 0,
    val pvpWins: Int = 0
)
