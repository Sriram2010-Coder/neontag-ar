package com.neontag.ar.ui

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.neontag.ar.NeonTagApp
import com.neontag.ar.data.ProfileRepository
import com.neontag.ar.databinding.ActivityLobbyBinding
import com.neontag.ar.multiplayer.MatchState
import com.neontag.ar.multiplayer.RoomManager
import com.neontag.ar.multiplayer.RoomMode
import com.neontag.ar.multiplayer.RoomPlayer
import com.neontag.ar.multiplayer.RoomState
import kotlinx.coroutines.launch

class LobbyActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLobbyBinding
    private lateinit var repo: ProfileRepository
    private lateinit var roomManager: RoomManager
    private var currentRoomCode: String? = null
    private var stopObserving: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLobbyBinding.inflate(layoutInflater)
        setContentView(binding.root)
        enableImmersiveFullscreen()

        repo = (application as NeonTagApp).profileRepository
        roomManager = RoomManager(RoomManager.createDefaultBackend(this))

        binding.lobbyBackdrop.style = TacticalBackdropView.Style.LOBBY_NAVY
        binding.btnStartPvpMatch.background = TacticalDrawables.chamferButtonCobalt(18f)
        binding.btnLobbyBack.setOnClickListener { finish() }

        renderEmptySlots()

        binding.btnCreateRoom.setOnClickListener {
            val mode = if (binding.rbTeams3v3.isChecked) RoomMode.TEAMS_3V3 else RoomMode.FFA_2_TO_4
            val evenFooting = binding.cbEvenFooting.isChecked
            lifecycleScope.launch {
                val room = roomManager.createRoom(repo.getProfile(), mode, evenFooting)
                attachRoomObserver(room.roomCode)
            }
        }

        binding.btnJoinRoom.setOnClickListener {
            val code = binding.etRoomCode.text?.toString().orEmpty()
            lifecycleScope.launch {
                val res = roomManager.joinRoom(code, repo.getProfile())
                res.onSuccess { room ->
                    attachRoomObserver(room.roomCode)
                }.onFailure { err ->
                    Toast.makeText(this@LobbyActivity, err.message ?: "Failed to join room", Toast.LENGTH_SHORT).show()
                }
            }
        }

        binding.btnStartPvpMatch.setOnClickListener {
            val code = currentRoomCode ?: return@setOnClickListener
            lifecycleScope.launch {
                roomManager.startMatch(code, binding.cbEvenFooting.isChecked)
                launchPvpArena(code)
            }
        }

        // Auto-create a ready room on arrival so the squad cards look immediately alive
        lifecycleScope.launch {
            val room = roomManager.createRoom(repo.getProfile(), RoomMode.FFA_2_TO_4, false)
            attachRoomObserver(room.roomCode)
        }
    }

    private fun enableImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun attachRoomObserver(roomCode: String) {
        stopObserving?.invoke()
        currentRoomCode = roomCode
        stopObserving = roomManager.observeRoom(roomCode) { state ->
            runOnUiThread {
                if (state != null) {
                    renderRoom(state)
                    if (state.matchState == MatchState.ACTIVE && !isFinishing) {
                        launchPvpArena(state.roomCode)
                    }
                }
            }
        }
    }

    private fun renderEmptySlots() {
        renderCards(emptyList(), 4)
    }

    private fun renderRoom(room: RoomState) {
        binding.tvRoomCodePill.text = "CODE: ${room.roomCode}"
        binding.tvLobbyModeBadge.text =
            "● ${room.mode.displayName.uppercase()}  •  ${room.players.size}/${room.mode.maxPlayers}"
        val isHost = room.hostUid == repo.getProfile().uid
        binding.btnStartPvpMatch.isEnabled = isHost || room.matchState == MatchState.ACTIVE
        renderCards(room.players.values.toList(), room.mode.maxPlayers.coerceAtMost(4))
    }

    private fun renderCards(players: List<RoomPlayer>, totalSlots: Int) {
        val row = binding.squadCardsRow
        row.removeAllViews()
        val d = resources.displayMetrics.density
        val profile = repo.getProfile()

        for (i in 0 until totalSlots) {
            val p = players.getOrNull(i)
            val isMe = p?.uid == profile.uid
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                background = if (isMe) {
                    ChamferDrawable(0x443B5BFF, 0x22192854, 0xFF6D8CFF.toInt(), 2.5f, 14f, topTrimColor = 0xFF3FE0D0.toInt())
                } else {
                    ChamferDrawable(0x22FFFFFF, 0x12FFFFFF, 0x2EFFFFFF, 1.5f, 14f)
                }
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                    if (i < totalSlots - 1) marginEnd = (12 * d).toInt()
                }
                setPadding((12 * d).toInt(), (16 * d).toInt(), (12 * d).toInt(), (14 * d).toInt())
            }

            if (p != null) {
                card.addView(TextView(this).apply {
                    text = if (p.isHost) "HOST  •  [${p.rankBadge}]" else "[${p.rankBadge}]  •  ${p.team}"
                    setTextColor(if (p.isHost) 0xFFE26A4A.toInt() else 0xFF3FE0D0.toInt())
                    textSize = 11f
                    typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)
                })
                card.addView(TextView(this).apply {
                    text = p.displayName.uppercase()
                    setTextColor(Color.WHITE)
                    textSize = 18f
                    typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD_ITALIC)
                    setPadding(0, (4 * d).toInt(), 0, (10 * d).toInt())
                })
                val gun = WeaponShowcaseView(this).apply {
                    weapon = profile.equippedWeapon
                    skinId = if (isMe) profile.equippedSkinId else "cobalt_strike"
                    bobbing = isMe
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        0,
                        1f
                    )
                }
                card.addView(gun)
            } else {
                card.gravity = Gravity.CENTER
                card.addView(TextView(this).apply {
                    text = "OPEN SLOT"
                    setTextColor(0x558DA0BF)
                    textSize = 13f
                    typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)
                })
            }
            row.addView(card)
        }
    }

    private fun launchPvpArena(roomCode: String) {
        startActivity(Intent(this, ArenaActivity::class.java).apply {
            putExtra(ArenaActivity.EXTRA_MODE, ArenaActivity.MODE_PVP)
            putExtra(ArenaActivity.EXTRA_ROOM_CODE, roomCode)
        })
    }

    override fun onDestroy() {
        super.onDestroy()
        stopObserving?.invoke()
    }
}
