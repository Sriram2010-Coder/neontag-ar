package com.neontag.ar.ui

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.neontag.ar.NeonTagApp
import com.neontag.ar.auth.AuthManager
import com.neontag.ar.auth.AuthOutcome
import com.neontag.ar.auth.FirebaseAuthGateway
import com.neontag.ar.data.ProfileRepository
import com.neontag.ar.databinding.ActivityMainBinding
import com.neontag.ar.model.SkinCatalog
import com.neontag.ar.multiplayer.LeaderboardEntry
import com.neontag.ar.multiplayer.RoomManager
import kotlinx.coroutines.launch
import java.time.LocalDate

class MainActivity : AppCompatActivity() {

    private enum class HubSection { HOME, CHOOSE_MODE, STANDINGS, LOOT }

    private lateinit var binding: ActivityMainBinding
    private lateinit var repo: ProfileRepository
    private lateinit var authManager: AuthManager
    private lateinit var roomManager: RoomManager

    private var section: HubSection = HubSection.HOME
    private var safetyAccepted = false
    private var standingsSolo = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        enableImmersiveFullscreen()

        repo = (application as NeonTagApp).profileRepository
        authManager = AuthManager(
            repo,
            FirebaseAuthGateway(this),
            (application as NeonTagApp).cloudProfileSync
        )
        authManager.syncExistingSession()
        roomManager = RoomManager(RoomManager.createDefaultBackend(this))

        applyCustomDrawables()
        setupTopNav()
        setupHomeAndModeCards()
        setupSettingsModal()
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    binding.modalSafety.visibility == View.VISIBLE -> binding.modalSafety.visibility = View.GONE
                    binding.modalSettings.visibility == View.VISIBLE -> binding.modalSettings.visibility = View.GONE
                    section != HubSection.HOME -> showSection(HubSection.HOME)
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })
        showSection(HubSection.HOME)
        refreshUi()
        playEnterAnimation()
        com.neontag.ar.updater.UpdateDialogHelper.checkSilentlyOnLaunch(this)

        if (authManager.isLiveFirebaseReady() && repo.getProfile().isGuest) {
            lifecycleScope.launch {
                val outcome = authManager.signInWithCredentialManager(
                    activityContext = this@MainActivity,
                    filterByAuthorizedAccounts = true
                )
                if (outcome is AuthOutcome.SignedIn) refreshUi()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        enableImmersiveFullscreen()
        refreshUi()
    }

    /** Crisp tactical fade + gentle slide-up entrance when launching the game. */
    private fun playEnterAnimation() {
        val root = binding.root
        root.alpha = 0f
        root.scaleX = 1.04f
        root.scaleY = 1.04f
        root.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(460L)
            .setInterpolator(android.view.animation.DecelerateInterpolator(2.0f))
            .start()
    }

    private fun enableImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun applyCustomDrawables() {
        binding.backdrop.style = TacticalBackdropView.Style.SKYLINE_BLUE
        binding.btnPlay.background = TacticalDrawables.chamferButtonEmerald(22f)
        binding.btnSafetyAgree.background = TacticalDrawables.chamferButtonEmerald(18f)
        binding.btnClaimDailyInLoot.background = TacticalDrawables.chamferButtonEmerald(16f)
        binding.btnModeCreateRoom.background = TacticalDrawables.chamferButtonEmerald(16f)
        binding.btnModeJoinRoom.background = TacticalDrawables.chamferButtonSlate(14f)
        binding.btnModalGoogleSignIn.background = TacticalDrawables.chamferButtonCobalt(16f)

        binding.safetyCard.background = TacticalDrawables.chamferModal(0xFF3FE0D0.toInt())
        binding.settingsCard.background = TacticalDrawables.chamferModal(0xFF4768FF.toInt())

        binding.cardModeMultiplayer.background = TacticalDrawables.slantedModeCard(
            topColor = 0xD9202D4B.toInt(),
            botColor = 0xE6141D33.toInt(),
            bottomAccent = 0xFF25C975.toInt()
        )
    }

    private fun setupTopNav() {
        binding.tabHome.setOnClickListener { showSection(HubSection.HOME) }
        binding.tabArmory.setOnClickListener {
            startActivity(Intent(this, ArmoryActivity::class.java))
        }
        binding.tabStandings.setOnClickListener {
            showSection(HubSection.STANDINGS)
            loadStandings()
        }
        binding.tabLoot.setOnClickListener {
            showSection(HubSection.LOOT)
            renderLootCards()
        }
        binding.btnTopBack.setOnClickListener {
            showSection(HubSection.HOME)
        }
        binding.coinPill.setOnClickListener {
            showSection(HubSection.LOOT)
            renderLootCards()
        }
        binding.btnAccountSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
    }

    private fun setupHomeAndModeCards() {
        binding.btnPlay.setOnClickListener {
            if (!safetyAccepted) {
                binding.modalSafety.visibility = View.VISIBLE
            } else {
                showSection(HubSection.CHOOSE_MODE)
            }
        }
        binding.btnSafetyBack.setOnClickListener {
            binding.modalSafety.visibility = View.GONE
        }
        binding.btnSafetyAgree.setOnClickListener {
            safetyAccepted = true
            binding.modalSafety.visibility = View.GONE
            showSection(HubSection.CHOOSE_MODE)
        }

        binding.btnDailyStreakCard.setOnClickListener {
            claimDaily()
        }
        binding.btnClaimDailyInLoot.setOnClickListener {
            claimDaily()
        }

        binding.cardModeSolo.setOnClickListener {
            startActivity(Intent(this, ArenaActivity::class.java).apply {
                putExtra(ArenaActivity.EXTRA_MODE, ArenaActivity.MODE_SOLO)
            })
        }
        binding.cardModePractice.setOnClickListener {
            startActivity(Intent(this, ArenaActivity::class.java).apply {
                putExtra(ArenaActivity.EXTRA_MODE, ArenaActivity.MODE_PRACTICE)
            })
        }
        binding.btnModeCreateRoom.setOnClickListener {
            startActivity(Intent(this, LobbyActivity::class.java))
        }
        binding.btnModeJoinRoom.setOnClickListener {
            startActivity(Intent(this, LobbyActivity::class.java))
        }

        binding.btnStandingsSolo.setOnClickListener {
            standingsSolo = true
            loadStandings()
        }
        binding.btnStandingsSquads.setOnClickListener {
            standingsSolo = false
            loadStandings()
        }
        binding.btnRefreshStandings.setOnClickListener {
            loadStandings()
        }
    }

    private fun setupSettingsModal() {
        val teamColors = listOf(
            "Cyan" to 0xFF00E5FF.toInt(),
            "Crimson" to 0xFFFF1744.toInt(),
            "Emerald" to 0xFF00E676.toInt(),
            "Gold" to 0xFFFFD600.toInt()
        )
        val colorAdapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, teamColors.map { it.first })
        colorAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        binding.spinnerTeamColor.adapter = colorAdapter

        val currentProfile = repo.getProfile()
        binding.cbTeamFilter.isChecked = currentProfile.teamFilterEnabled
        val initialIdx = teamColors.indexOfFirst { it.second == currentProfile.teamFilterColorHex }.coerceAtLeast(0)
        binding.spinnerTeamColor.setSelection(initialIdx)

        binding.cbTeamFilter.setOnCheckedChangeListener { _, isChecked ->
            val selectedColor = teamColors[binding.spinnerTeamColor.selectedItemPosition.coerceIn(teamColors.indices)].second
            repo.updateTeamFilter(isChecked, selectedColor)
        }
        binding.spinnerTeamColor.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val selectedColor = teamColors[position.coerceIn(teamColors.indices)].second
                repo.updateTeamFilter(binding.cbTeamFilter.isChecked, selectedColor)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        binding.btnModalGoogleSignIn.setOnClickListener {
            lifecycleScope.launch {
                val outcome = authManager.signInWithCredentialManager(
                    activityContext = this@MainActivity,
                    filterByAuthorizedAccounts = false
                )
                binding.tvAccountStatus.text = when (outcome) {
                    is AuthOutcome.SignedIn -> "Signed in as ${outcome.profile.displayName} (${outcome.profile.uid.take(8)})"
                    is AuthOutcome.GuestFallback -> outcome.reason
                    is AuthOutcome.CancelledOrFailed -> outcome.message
                }
                refreshUi()
            }
        }

        binding.btnSettingsClose.setOnClickListener {
            binding.modalSettings.visibility = View.GONE
        }
    }

    private fun showSection(target: HubSection) {
        section = target
        binding.viewHome.visibility = if (target == HubSection.HOME) View.VISIBLE else View.GONE
        binding.viewChooseMode.visibility = if (target == HubSection.CHOOSE_MODE) View.VISIBLE else View.GONE
        binding.viewStandings.visibility = if (target == HubSection.STANDINGS) View.VISIBLE else View.GONE
        binding.viewLoot.visibility = if (target == HubSection.LOOT) View.VISIBLE else View.GONE

        val showBack = target != HubSection.HOME
        binding.btnTopBack.visibility = if (showBack) View.VISIBLE else View.GONE
        binding.rankBadgeContainer.visibility = if (showBack) View.GONE else View.VISIBLE

        val activeColor = Color.WHITE
        val mutedColor = 0xFF8DA0BF.toInt()
        binding.tvTabHome.setTextColor(if (target == HubSection.HOME || target == HubSection.CHOOSE_MODE) activeColor else mutedColor)
        binding.indTabHome.visibility = if (target == HubSection.HOME || target == HubSection.CHOOSE_MODE) View.VISIBLE else View.INVISIBLE

        binding.tvTabStandings.setTextColor(if (target == HubSection.STANDINGS) activeColor else mutedColor)
        binding.indTabStandings.visibility = if (target == HubSection.STANDINGS) View.VISIBLE else View.INVISIBLE

        binding.tvTabLoot.setTextColor(if (target == HubSection.LOOT) activeColor else mutedColor)
        binding.indTabLoot.visibility = if (target == HubSection.LOOT) View.VISIBLE else View.INVISIBLE
    }

    private fun claimDaily() {
        val result = repo.claimDailyReward(LocalDate.now().toEpochDay())
        if (result.claimed) {
            binding.tvLootResultBanner.text =
                "DAILY DROP CLAIMED (STREAK ${result.streak})  •  +${result.coinsAwarded} COINS  •  +${result.xpAwarded} XP  •  1 ${result.lootBoxAwarded?.rarity?.displayName?.uppercase()} CRATE"
        } else {
            binding.tvLootResultBanner.text = "Daily drop already claimed today (Streak ${result.streak})."
        }
        refreshUi()
        if (section != HubSection.LOOT) {
            showSection(HubSection.LOOT)
        }
        renderLootCards()
    }

    private fun renderLootCards() {
        val container = binding.lootCardsContainer
        container.removeAllViews()
        val boxes = repo.getProfile().lootBoxes
        if (boxes.isEmpty()) {
            val emptyTv = TextView(this).apply {
                text = "NO CRATES YET — CLAIM YOUR DAILY DROP OR DEFEAT A BOSS (WAVE 5, 10, 15...)"
                setTextColor(0xFF8DA0BF.toInt())
                textSize = 14f
                setPadding(24, 24, 24, 24)
            }
            container.addView(emptyTv)
            return
        }

        val density = resources.displayMetrics.density
        for (box in boxes.reversed()) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams((180 * density).toInt(), (190 * density).toInt()).apply {
                    marginEnd = (14 * density).toInt()
                }
                setPadding((14 * density).toInt(), (16 * density).toInt(), (14 * density).toInt(), (14 * density).toInt())
                background = TacticalDrawables.rarityCard(box.rarity.colorHex.toInt(), !box.opened)
            }
            val crateIcon = android.widget.ImageView(this).apply {
                setImageResource(com.neontag.ar.R.drawable.icon_loot_crate)
                layoutParams = LinearLayout.LayoutParams((76 * density).toInt(), (76 * density).toInt())
            }
            val title = TextView(this).apply {
                text = "${box.rarity.displayName.uppercase()} CRATE"
                setTextColor(Color.WHITE)
                textSize = 14f
                typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD_ITALIC)
            }
            val desc = TextView(this).apply {
                text = if (box.opened) box.rewardSummary else "UNOPENED"
                setTextColor(0xFFE0F7FA.toInt())
                textSize = 10f
                gravity = Gravity.CENTER
                setPadding(0, (4 * density).toInt(), 0, (8 * density).toInt())
            }
            card.addView(crateIcon)
            card.addView(title)
            card.addView(desc)

            if (!box.opened) {
                val openBtn = androidx.appcompat.widget.AppCompatButton(this).apply {
                    text = "OPEN"
                    setTextColor(Color.BLACK)
                    background = TacticalDrawables.chamferButtonEmerald(12f)
                    layoutParams = LinearLayout.LayoutParams((120 * density).toInt(), (38 * density).toInt())
                    setOnClickListener {
                        val res = repo.openLootBox(box.id)
                        if (res != null) {
                            binding.tvLootResultBanner.text = "[${res.box.rarity.displayName.uppercase()}] ${res.box.rewardSummary}"
                            refreshUi()
                            renderLootCards()
                        }
                    }
                }
                card.addView(openBtn)
            }
            container.addView(card)
        }
    }

    private fun loadStandings() {
        lifecycleScope.launch {
            roomManager.syncLeaderboard(repo.getProfile())
            val live = roomManager.getLeaderboard(20)
            val display = if (live.size >= 4) live else live + sampleStandings()
            val sorted = if (standingsSolo) {
                display.sortedByDescending { it.soloBestWave }
            } else {
                display.sortedByDescending { it.pvpWins }
            }

            binding.btnStandingsSolo.setBackgroundColor(if (standingsSolo) 0xFF00E676.toInt() else 0x22FFFFFF)
            binding.btnStandingsSolo.setTextColor(if (standingsSolo) 0xFF0D1526.toInt() else Color.WHITE)
            binding.btnStandingsSquads.setBackgroundColor(if (!standingsSolo) 0xFF00E676.toInt() else 0x22FFFFFF)
            binding.btnStandingsSquads.setTextColor(if (!standingsSolo) 0xFF0D1526.toInt() else Color.WHITE)
            binding.tvStandingsHeader.text = if (standingsSolo) "BEST WAVE  /  TOP PLAYERS" else "PVP WINS  /  TOP SQUADS"

            val container = binding.standingsRowsContainer
            container.removeAllViews()
            val d = resources.displayMetrics.density
            sorted.forEachIndexed { idx, entry ->
                val row = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = ChamferDrawable(
                        fillStart = if (entry.uid == repo.getProfile().uid) 0x553B5BFF else 0x441B2B4B,
                        fillEnd = if (entry.uid == repo.getProfile().uid) 0x44253B80 else 0x44142038,
                        borderColor = if (entry.uid == repo.getProfile().uid) 0xFF3FE0D0.toInt() else 0x22FFFFFF,
                        borderWidth = 1.5f,
                        chamferPx = 8f
                    )
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        (44 * d).toInt()
                    ).apply { bottomMargin = (6 * d).toInt() }
                    setPadding((14 * d).toInt(), 0, (16 * d).toInt(), 0)
                }
                val rankTv = TextView(this@MainActivity).apply {
                    text = "${idx + 1}"
                    setTextColor(if (idx < 3) 0xFF00E676.toInt() else 0xFF8DA0BF.toInt())
                    textSize = 15f
                    typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams((32 * d).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT)
                }
                val badgeTv = TextView(this@MainActivity).apply {
                    text = "[${entry.rankBadge}]"
                    setTextColor(0xFFFFD166.toInt())
                    textSize = 12f
                    typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams((44 * d).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT)
                }
                val nameTv = TextView(this@MainActivity).apply {
                    text = entry.displayName.uppercase()
                    setTextColor(Color.WHITE)
                    textSize = 14f
                    typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                val scoreTv = TextView(this@MainActivity).apply {
                    text = if (standingsSolo) "W${entry.soloBestWave}" else "${entry.pvpWins} WINS"
                    setTextColor(Color.WHITE)
                    textSize = 15f
                    typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)
                }
                row.addView(rankTv)
                row.addView(badgeTv)
                row.addView(nameTv)
                row.addView(scoreTv)
                container.addView(row)
            }
        }
    }

    private fun sampleStandings(): List<LeaderboardEntry> = listOf(
        LeaderboardEntry("npc_1", "NOVA", "Apex Legend", "AX", 14200, 42, 31),
        LeaderboardEntry("npc_2", "VEGA", "Cyberlord", "C5", 9100, 35, 24),
        LeaderboardEntry("npc_3", "ECHO", "Phantom", "P4", 4600, 26, 17),
        LeaderboardEntry("npc_4", "KESTREL", "Vanguard", "V3", 2100, 18, 9)
    )

    private fun refreshUi() {
        val profile = repo.getProfile()
        val rank = profile.rankTier
        val weapon = profile.equippedWeapon
        val upgrades = profile.upgradesFor(weapon)
        val skin = SkinCatalog.byId(profile.equippedSkinId)

        binding.tvRankBadgeText.text = "${rank.badge} ${rank.title.uppercase()}"
        binding.tvCoins.text = String.format("%,d", profile.coins)

        binding.tvHomeWeaponName.text = weapon.codeName
        binding.tvHomePlayerSubtitle.text =
            "${profile.displayName.uppercase()}  •  GUN LVL ${upgrades.totalLevel}  •  BEST WAVE ${profile.soloBestWave}"
        binding.homeWeaponShowcase.weapon = weapon
        binding.homeWeaponShowcase.skinId = skin.id
        binding.homeWeaponShowcase.upgrades = upgrades

        binding.viewSkinSwatch.backgroundTintList = android.content.res.ColorStateList.valueOf(skin.primaryColorHex.toInt())
        binding.tvHomeSkinRarity.text = skin.rarity.displayName.uppercase()
        binding.tvHomeSkinName.text = skin.name.uppercase()

        val unopened = profile.lootBoxes.count { !it.opened }
        binding.tvHomeCrateCount.text = "$unopened CRATES"

        val dailyReady = profile.lastDailyClaimEpochDay != LocalDate.now().toEpochDay()
        binding.badgeDailyExclaim.visibility = if (dailyReady) View.VISIBLE else View.GONE
        binding.badgeLootFree.visibility = if (dailyReady || unopened > 0) View.VISIBLE else View.GONE
        binding.badgeLootFree.text = if (unopened > 0) "$unopened NEW" else "FREE"
        binding.tvDailyStreak.text = "STREAK ${profile.dailyStreak}"

        binding.tvAccountStatus.text = if (profile.isGuest) {
            "Mode: Guest / Offline (${profile.uid}). Sign in with Google after adding google-services.json."
        } else {
            "Signed in as ${profile.displayName} • UID ${profile.uid.take(8)}"
        }
    }
}
