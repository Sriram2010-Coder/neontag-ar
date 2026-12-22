package com.neontag.ar.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.RectF
import android.hardware.camera2.CaptureRequest
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Size
import android.view.MotionEvent
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.neontag.ar.NeonTagApp
import com.neontag.ar.audio.SoundSynth
import com.neontag.ar.data.ProfileRepository
import com.neontag.ar.databinding.ActivityArenaBinding
import com.neontag.ar.engine.BlasterController
import com.neontag.ar.engine.FireResult
import com.neontag.ar.engine.GyroTracker
import com.neontag.ar.engine.SoloWaveEngine
import com.neontag.ar.model.WeaponType
import com.neontag.ar.multiplayer.MatchState
import com.neontag.ar.multiplayer.RoomManager
import com.neontag.ar.multiplayer.RoomState
import com.neontag.ar.vision.DetectedHuman
import com.neontag.ar.vision.HitDetectionEngine
import com.neontag.ar.vision.PoseHitAnalyzer
import com.neontag.ar.vision.TeamColorFilter
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class ArenaActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_MODE = "extra_mode"
        const val EXTRA_ROOM_CODE = "extra_room_code"
        const val MODE_SOLO = "solo"
        const val MODE_PRACTICE = "practice"
        const val MODE_PVP = "pvp"
    }

    private lateinit var binding: ActivityArenaBinding
    private lateinit var repo: ProfileRepository
    private lateinit var blaster: BlasterController
    private lateinit var soloEngine: SoloWaveEngine
    private lateinit var gyroTracker: GyroTracker
    private val soundSynth = SoundSynth()

    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastTickMs = System.currentTimeMillis()
    private var matchStartMs = System.currentTimeMillis()
    private var mode: String = MODE_SOLO

    private val analysisExecutor = Executors.newSingleThreadExecutor()
    private var poseHitAnalyzer: PoseHitAnalyzer? = null
    @Volatile
    private var latestHumans: List<DetectedHuman> = emptyList()
    private var practiceHits: Int = 0

    private var roomManager: RoomManager? = null
    private var roomCode: String? = null
    private var currentRoomState: RoomState? = null
    private var stopRoomObserver: (() -> Unit)? = null

    private var prevPitchDeg: Float? = null
    private var lastFlickReloadMs: Long = 0L
    private var lastKnownPlayerHp: Int = 100
    private var killFeedBannerText: String? = null
    private var killFeedUntilMs: Long = 0L
    private var latestAdjustedOrientation = com.neontag.ar.engine.Orientation3DoF(0f, 0f, 0f)
    private var latestAdjustedPose = com.neontag.ar.engine.Pose6DoF(0f, 0f, 0f)

    private var boundCamera: Camera? = null
    private var lowLightBoostOn: Boolean = false
    private var torchEnabled: Boolean = false
    private var isFireHeld: Boolean = false
    private var lastOverheatToastMs: Long = 0L
    private var fireDragLastX: Float = 0f
    private var fireDragLastY: Float = 0f
    private var touchYawOffsetDeg: Float = 0f
    private var touchPitchOffsetDeg: Float = 0f

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startCamera()
        } else {
            Toast.makeText(this, "Camera permission is required for AR HUD", Toast.LENGTH_LONG).show()
        }
    }

    private val gameLoop = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            val deltaSec = ((now - lastTickMs).coerceIn(1L, 100L)) / 1000f
            lastTickMs = now

            val elapsedSec = ((now - matchStartMs) / 1000L).coerceAtLeast(0L)
            val mm = elapsedSec / 60L
            val ss = elapsedSec % 60L
            binding.tvMatchTimer.text = String.format("%02d:%02d", mm, ss)

            blaster.tick(deltaSec, now)
            if (isFireHeld && !binding.hudOverlay.isEliminated) {
                performFire(now)
            }
            val state = blaster.getState(now)
            val isBlinded = now < state.blindedUntilMs

            val profileNow = repo.getProfile()
            gyroTracker.sensitivityMultiplier = if (binding.hudOverlay.isAiming) {
                profileNow.adsSensitivity
            } else {
                profileNow.hipSensitivity
            }

            binding.hudOverlay.ammo = state.ammo
            binding.hudOverlay.maxAmmo = state.maxAmmo
            binding.hudOverlay.heat = state.heat
            binding.hudOverlay.isOverheated = state.isOverheated
            binding.hudOverlay.isReloading = state.isReloading
            binding.weaponGlView.isReloading = state.isReloading
            binding.weaponGlView.isEliminated = binding.hudOverlay.isEliminated

            if (mode == MODE_SOLO) {
                val dmgEvent = soloEngine.update(deltaSec, playerBlinded = isBlinded)
                if (dmgEvent != null) {
                    binding.hudOverlay.triggerDamageEdge(dmgEvent.damageDealt)
                    vibrate(45L)
                }
                val drones = soloEngine.getDrones()
                binding.hudOverlay.drones = drones
                binding.hudOverlay.playerHp = soloEngine.playerHp
                binding.hudOverlay.playerShield = soloEngine.playerShield
                binding.hudOverlay.isEliminated = soloEngine.isGameOver
                lastKnownPlayerHp = soloEngine.playerHp

                val boss = drones.firstOrNull { it.isBoss }
                if (boss != null) {
                    binding.bossBarContainer.visibility = View.VISIBLE
                    binding.pbBossHp.progress = ((boss.hp * 100f) / boss.maxHp.coerceAtLeast(1)).roundToInt()
                } else {
                    binding.bossBarContainer.visibility = View.GONE
                }

                binding.tvWaveMode.text = if (now < killFeedUntilMs && killFeedBannerText != null) {
                    killFeedBannerText!!
                } else {
                    "WAVE ${soloEngine.currentWave}  •  ${drones.size} DRONES"
                }
                if (soloEngine.isGameOver) {
                    binding.callingCardOverlay.visibility = View.VISIBLE
                    binding.tvCallingCardTitle.text = "DEFEATED  •  WAVE ${soloEngine.currentWave}"
                    binding.tvCallingCardSub.text = "COINS, XP & CRATES SAVED IMMEDIATELY"
                } else {
                    binding.callingCardOverlay.visibility = View.GONE
                }
            } else if (mode == MODE_PRACTICE) {
                binding.bossBarContainer.visibility = View.GONE
                binding.tvWaveMode.text = "PRACTICE RANGE  •  HITS $practiceHits"
                val profile = repo.getProfile()
                binding.hudOverlay.targetBoxes = latestHumans.map { human ->
                    val valid = !profile.teamFilterEnabled ||
                        TeamColorFilter.matchesTeamColor(human.torsoColorRgb, profile.teamFilterColorHex)
                    HudTargetBox(
                        rect = RectF(human.box.left, human.box.top, human.box.right, human.box.bottom),
                        label = if (valid) "TARGET" else "FILTERED",
                        isValidTeamTarget = valid,
                        headRect = human.headBox?.let { RectF(it.left, it.top, it.right, it.bottom) },
                        torsoRect = human.torsoBox?.let { RectF(it.left, it.top, it.right, it.bottom) }
                    )
                }
            } else if (mode == MODE_PVP) {
                binding.bossBarContainer.visibility = View.GONE
                val room = currentRoomState
                val myUid = repo.getProfile().uid
                val me = room?.players?.get(myUid)
                if (me != null) {
                    binding.hudOverlay.playerHp = me.hp
                    binding.hudOverlay.playerShield = me.shield
                    binding.hudOverlay.isEliminated = me.hp == 0
                    val lastKill = room.killFeed.lastOrNull()
                    binding.tvWaveMode.text = when {
                        lastKill != null && now - lastKill.timestampMs < 2500L -> {
                            val tag = if (lastKill.isFirstBlood) "FIRST BLOOD" else if (lastKill.isHeadshot) "HEADSHOT" else "ELIM"
                            "$tag  •  ${lastKill.attackerName} → ${lastKill.victimName}"
                        }
                        room.lastSurvivorName != null -> "LAST STANDING  •  ${room.lastSurvivorName}"
                        else -> "R${room.roundNumber} ${room.roomCode}  •  KILLS ${me.kills}"
                    }
                    if (me.blindedUntilMs > now) {
                        blaster.applyFlashBangBlind(me.blindedUntilMs - now, now)
                        binding.hudOverlay.triggerBlindOverlay(me.blindedUntilMs)
                    }
                    if (me.hp == 0 && me.respawnAtMs in 1..now) {
                        val code = roomCode
                        if (code != null) {
                            lifecycleScope.launch { roomManager?.checkAndRespawn(code, myUid, now) }
                        }
                    }
                }
                val profile = repo.getProfile()
                binding.hudOverlay.targetBoxes = latestHumans.map { human ->
                    val valid = !profile.teamFilterEnabled ||
                        TeamColorFilter.matchesTeamColor(human.torsoColorRgb, profile.teamFilterColorHex)
                    HudTargetBox(
                        rect = RectF(human.box.left, human.box.top, human.box.right, human.box.bottom),
                        label = if (valid) "TARGET" else "FILTERED",
                        isValidTeamTarget = valid,
                        headRect = human.headBox?.let { RectF(it.left, it.top, it.right, it.bottom) },
                        torsoRect = human.torsoBox?.let { RectF(it.left, it.top, it.right, it.bottom) }
                    )
                }
            }

            // Cooldown badges
            val cdVentSec = ((state.cooldownDeviceReadyAtMs - now).coerceAtLeast(0L) / 1000L)
            binding.tvVentBadge.text = if (cdVentSec > 0) "${cdVentSec}s" else "RDY"
            binding.btnCooldownDevice.isEnabled = cdVentSec == 0L

            val cdFlashSec = ((state.flashBangReadyAtMs - now).coerceAtLeast(0L) / 1000L)
            binding.tvFlashBadge.text = if (cdFlashSec > 0) "${cdFlashSec}s" else "RDY"
            binding.btnFlashBang.isEnabled = cdFlashSec == 0L

            binding.hudOverlay.invalidate()
            mainHandler.postDelayed(this, 16L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityArenaBinding.inflate(layoutInflater)
        setContentView(binding.root)
        enableImmersiveFullscreen()

        mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_SOLO
        roomCode = intent.getStringExtra(EXTRA_ROOM_CODE)
        repo = (application as NeonTagApp).profileRepository
        val profile = repo.getProfile()
        val upgrades = profile.upgradesFor(profile.equippedWeapon)

        blaster = BlasterController(
            weapon = profile.equippedWeapon,
            skinId = profile.equippedSkinId,
            evenFootingEnabled = false,
            upgrades = upgrades
        )
        soloEngine = SoloWaveEngine(repo).apply { startNewRun() }
        matchStartMs = System.currentTimeMillis()

        binding.hudOverlay.equippedWeapon = profile.equippedWeapon
        binding.hudOverlay.equippedSkinId = profile.equippedSkinId
        binding.hudOverlay.weaponUpgrades = upgrades
        binding.hudOverlay.hideFlashes = profile.hideFlashes
        binding.hudOverlay.liteMode = profile.liteModeEnabled
        binding.hudOverlay.reticleRadiusPx = blaster.effectiveReticleRadiusPx()

        binding.weaponGlView.weapon = profile.equippedWeapon
        binding.weaponGlView.skinId = profile.equippedSkinId
        binding.weaponGlView.hideFlashes = profile.hideFlashes

        binding.callingCardWeapon.weapon = profile.equippedWeapon
        binding.callingCardWeapon.skinId = profile.equippedSkinId
        binding.callingCardWeapon.bobbing = false

        if (mode == MODE_PVP && roomCode != null) {
            val rm = RoomManager(RoomManager.createDefaultBackend(this))
            roomManager = rm
            // Explicit arena-load handshake so teammates never wonder who failed to enter!
            lifecycleScope.launch { rm.confirmPlayerLoaded(roomCode!!, profile.uid) }
            stopRoomObserver = rm.observeRoom(roomCode!!) { state ->
                runOnUiThread {
                    currentRoomState = state
                    if (state != null) {
                        blaster.configure(profile.equippedWeapon, profile.equippedSkinId, state.evenFooting, upgrades)
                        if (state.matchState == MatchState.FINISHED) {
                            val winner = state.players[state.winnerUid]?.displayName ?: "Unknown"
                            if (state.winnerUid == profile.uid) {
                                repo.recordPvpWinImmediate()
                                lifecycleScope.launch { rm.syncLeaderboard(repo.getProfile()) }
                            }
                            binding.callingCardOverlay.visibility = View.VISIBLE
                            binding.tvCallingCardTitle.text = "WINNER: ${winner.uppercase()}"
                            binding.tvCallingCardSub.text = "MATCH FINISHED  •  STANDINGS UPDATED"
                        }
                    }
                }
            }
        }

        gyroTracker = GyroTracker(
            context = this,
            onPoseChanged = { pose ->
                val rawYaw = pose.yawDeg + touchYawOffsetDeg
                val adjustedYaw = if (repo.getProfile().invertXAim) {
                    com.neontag.ar.engine.GyroMath.normalizeAngle360(360f - rawYaw)
                } else {
                    com.neontag.ar.engine.GyroMath.normalizeAngle360(rawYaw)
                }
                val adjustedPitch = (pose.pitchDeg + touchPitchOffsetDeg).coerceIn(-82f, 82f)
                val adjustedPose = pose.copy(yawDeg = adjustedYaw, pitchDeg = adjustedPitch)
                latestAdjustedPose = adjustedPose
                latestAdjustedOrientation = adjustedPose.toOrientation()
                binding.hudOverlay.pose6DoF = adjustedPose
                binding.weaponGlView.gyroRollDeg = adjustedPose.rollDeg
            }
        ) { orientation ->
            val p = repo.getProfile()
            val lastPitch = prevPitchDeg
            prevPitchDeg = orientation.pitchDeg
            if (p.flickToReload && lastPitch != null) {
                val delta = orientation.pitchDeg - lastPitch
                val now = System.currentTimeMillis()
                if (delta < -16f && now - lastFlickReloadMs > 1200L) {
                    if (blaster.startReload(now)) {
                        lastFlickReloadMs = now
                        vibrate(20L)
                        runOnUiThread {
                            Toast.makeText(this, "RELOADING...", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }
        binding.btnLowLightBoost.text = if (gyroTracker.has6DoF) "6DoF • HD" else "3DoF • HD"

        setupControls(profile.equippedSkinId, profile.equippedWeapon)

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun enableImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun performFire(now: Long = System.currentTimeMillis()) {
        val skinId = repo.getProfile().equippedSkinId
        when (val res = blaster.tryFire(now)) {
            is FireResult.Fired -> {
                vibrate(12L) // Crisp subtle tap (fixes excessive vibration complaint)
                val curWeapon = repo.getProfile().equippedWeapon
                if (repo.getProfile().soundEnabled) {
                    soundSynth.playWeaponShot(curWeapon)
                }
                binding.weaponGlView.triggerShot(now)
                handleShotHit(res.damage, skinId)
            }
            FireResult.EmptyAmmo -> {
                blaster.startReload(now)
            }
            FireResult.Overheated -> {
                if (now - lastOverheatToastMs > 1200L) {
                    lastOverheatToastMs = now
                    vibrate(60L)
                    Toast.makeText(this, "OVERHEATED! Tap VENT or cool down.", Toast.LENGTH_SHORT).show()
                }
            }
            else -> Unit
        }
    }

    private fun setupControls(skinId: String, weapon: WeaponType) {
        binding.btnFire.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    isFireHeld = true
                    fireDragLastX = event.rawX
                    fireDragLastY = event.rawY
                    v.isPressed = true
                    performFire(System.currentTimeMillis())
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - fireDragLastX
                    val dy = event.rawY - fireDragLastY
                    fireDragLastX = event.rawX
                    fireDragLastY = event.rawY
                    val sens = if (binding.hudOverlay.isAiming) 0.045f else 0.085f
                    touchYawOffsetDeg = (touchYawOffsetDeg + dx * sens) % 360f
                    touchPitchOffsetDeg = (touchPitchOffsetDeg - dy * sens).coerceIn(-45f, 45f)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    isFireHeld = false
                    v.isPressed = false
                    if (event.actionMasked == MotionEvent.ACTION_UP) v.performClick()
                    true
                }
                else -> true
            }
        }

        binding.btnAim.setOnTouchListener { v, event ->
            if (repo.getProfile().aimHoldMode) {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        setAimState(true)
                        v.isPressed = true
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        setAimState(false)
                        v.isPressed = false
                        true
                    }
                    else -> true
                }
            } else {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    setAimState(!binding.hudOverlay.isAiming)
                    v.performClick()
                }
                true
            }
        }

        binding.btnRecenterAim.setOnClickListener {
            gyroTracker.recenterTranslation()
            touchYawOffsetDeg = 0f
            touchPitchOffsetDeg = 0f
            vibrate(18L)
            Toast.makeText(this, "Aim recentered", Toast.LENGTH_SHORT).show()
        }

        binding.btnReload.setOnClickListener {
            blaster.startReload(System.currentTimeMillis())
        }

        binding.btnCooldownDevice.setOnClickListener {
            if (blaster.triggerCooldownDevice(System.currentTimeMillis())) {
                if (repo.getProfile().soundEnabled) soundSynth.playCooldownVent()
                vibrate(40L)
            }
        }

        binding.btnFlashBang.setOnClickListener {
            if (blaster.triggerFlashBang(System.currentTimeMillis())) {
                if (repo.getProfile().soundEnabled) soundSynth.playFlashBang()
                vibrate(60L)
                if (mode == MODE_SOLO) {
                    soloEngine.stunAllDrones(3.0f)
                } else if (mode == MODE_PVP && roomCode != null) {
                    val code = roomCode!!
                    val myUid = repo.getProfile().uid
                    lifecycleScope.launch { roomManager?.applyFlashBangToOpponents(code, myUid) }
                }
            }
        }

        binding.btnExitArena.setOnClickListener { finish() }
        binding.btnQuitMatch.setOnClickListener { finish() }
        binding.btnSwapWeapon.text = "SWAP • ${repo.getProfile().equippedWeapon.codeName}"
        binding.btnSwapWeapon.setOnClickListener {
            val profile = repo.getProfile()
            val unlocked = com.neontag.ar.model.WeaponType.entries.filter { profile.isWeaponUnlocked(it) }
            if (unlocked.isNotEmpty()) {
                val nextIdx = (unlocked.indexOf(profile.equippedWeapon) + 1) % unlocked.size
                val nextWeapon = unlocked[nextIdx]
                repo.equipWeapon(nextWeapon)
                val nextUpgrades = profile.upgradesFor(nextWeapon)
                blaster.configure(nextWeapon, profile.equippedSkinId, currentRoomState?.evenFooting ?: false, nextUpgrades)
                binding.hudOverlay.equippedWeapon = nextWeapon
                binding.hudOverlay.weaponUpgrades = nextUpgrades
                binding.hudOverlay.reticleRadiusPx = blaster.effectiveReticleRadiusPx()
                binding.weaponGlView.weapon = nextWeapon
                binding.btnSwapWeapon.text = "SWAP • ${nextWeapon.codeName}"
                vibrate(18L)
            }
        }
        binding.btnTorchToggle.setOnClickListener {
            val cam = boundCamera ?: return@setOnClickListener
            if (cam.cameraInfo.hasFlashUnit()) {
                torchEnabled = !torchEnabled
                cam.cameraControl.enableTorch(torchEnabled)
                binding.btnTorchToggle.text = if (torchEnabled) "TORCH ON" else "TORCH OFF"
                binding.btnTorchToggle.setTextColor(if (torchEnabled) 0xFFFFD166.toInt() else 0xFF8DA0BF.toInt())
            } else {
                Toast.makeText(this, "No flash LED on this camera", Toast.LENGTH_SHORT).show()
            }
        }
        binding.btnLowLightBoost.setOnClickListener {
            lowLightBoostOn = !lowLightBoostOn
            applyExposureTuning()
        }
        binding.btnRetryMatch.setOnClickListener {
            soloEngine.startNewRun()
            matchStartMs = System.currentTimeMillis()
            binding.callingCardOverlay.visibility = View.GONE
            binding.hudOverlay.isEliminated = false
        }
    }

    private fun setAimState(aiming: Boolean) {
        binding.hudOverlay.isAiming = aiming
        binding.weaponGlView.isAiming = aiming
        binding.btnAim.text = "AIM"
        binding.btnAim.setTextColor(if (aiming) 0xFFFFD166.toInt() else 0xFFFFFFFF.toInt())
    }

    private fun handleShotHit(damage: Int, skinId: String) {
        if (mode == MODE_PRACTICE || mode == MODE_PVP) {
            val profile = repo.getProfile()
            val w = binding.hudOverlay.width.toFloat().coerceAtLeast(1080f)
            val h = binding.hudOverlay.height.toFloat().coerceAtLeast(720f)
            val reticleRad = binding.hudOverlay.reticleRadiusPx * (if (binding.hudOverlay.isAiming) 0.50f else 1f)
            val result = HitDetectionEngine.checkReticleHit(
                humans = latestHumans,
                reticleCenterX = w * 0.5f,
                reticleCenterY = h * 0.5f,
                reticleRadiusPx = reticleRad,
                forgivenessPx = 22f,
                teamFilterEnabled = profile.teamFilterEnabled,
                teamColorRgb = profile.teamFilterColorHex
            )
            if (result.hit && result.target != null) {
                val tx = result.target.box.centerX()
                val ty = if (result.hitZone == com.neontag.ar.vision.HitZone.HEAD && result.target.headBox != null) {
                    result.target.headBox.centerY()
                } else {
                    result.target.box.centerY()
                }
                binding.hudOverlay.triggerLaserBeam(skinId, tx, ty)
                practiceHits += 1
                val isHead = result.hitZone == com.neontag.ar.vision.HitZone.HEAD
                val scaledDmg = (damage * result.damageMultiplier).roundToInt().coerceAtLeast(1)
                if (repo.getProfile().soundEnabled) soundSynth.playHitConfirm()
                binding.hudOverlay.triggerHitMarker(
                    damageText = "-$scaledDmg",
                    screenX = tx,
                    screenY = ty,
                    isKill = false,
                    isHeadshot = isHead
                )
                vibrate(if (isHead) 65L else 35L)
                if (mode == MODE_PVP && roomCode != null) {
                    val code = roomCode!!
                    val myUid = profile.uid
                    val targetUid = currentRoomState?.players?.values
                        ?.firstOrNull { it.uid != myUid }?.uid
                    if (targetUid != null) {
                        lifecycleScope.launch {
                            roomManager?.applyHit(code, myUid, targetUid, scaledDmg, isHeadshot = isHead)
                        }
                    }
                }
            } else {
                binding.hudOverlay.triggerLaserBeam(skinId)
                if (result.filteredOutByTeamColor) {
                    Toast.makeText(this, "Filtered by Team Shirt Color", Toast.LENGTH_SHORT).show()
                }
            }
            return
        }
        if (mode != MODE_SOLO) {
            binding.hudOverlay.triggerLaserBeam(skinId)
            return
        }
        val isAiming = binding.hudOverlay.isAiming
        val isSniper = repo.getProfile().equippedWeapon == WeaponType.AWP
        val fovH = when {
            isAiming && isSniper -> 28f
            isAiming -> 44f
            else -> 65f
        }
        val fovV = when {
            isAiming && isSniper -> 18f
            isAiming -> 29f
            else -> 42f
        }
        val w = binding.hudOverlay.width.toFloat().coerceAtLeast(1080f)
        val h = binding.hudOverlay.height.toFloat().coerceAtLeast(720f)
        val reticleRad = binding.hudOverlay.reticleRadiusPx * (if (isAiming) 0.50f else 1f)
        val hit = soloEngine.fireAtReticle6DoF(
            pose = latestAdjustedPose,
            fovHorizontalDeg = fovH,
            fovVerticalDeg = fovV,
            screenWidthPx = w,
            screenHeightPx = h,
            damage = damage,
            reticleRadiusPx = reticleRad
        )
        if (hit != null) {
            binding.hudOverlay.triggerLaserBeam(skinId, hit.screenX, hit.screenY)
            if (hit.killed) {
                if (repo.getProfile().soundEnabled) soundSynth.playKillConfirm()
                binding.hudOverlay.triggerHitMarker(
                    damageText = if (hit.isHeadshot) "CRIT +${hit.coinsEarned} N" else "+${hit.coinsEarned} N",
                    screenX = hit.screenX,
                    screenY = hit.screenY,
                    isKill = true,
                    isHeadshot = hit.isHeadshot
                )
                vibrate(28L)
                killFeedBannerText = if (hit.chestRarity != null) {
                    "BOSS DOWN  •  +${hit.coinsEarned} N  •  ${hit.chestRarity.displayName.uppercase()} CRATE"
                } else {
                    "TARGET DOWN  •  +${hit.coinsEarned} N  +${hit.xpEarned} XP"
                }
                killFeedUntilMs = System.currentTimeMillis() + 1600L
                hit.waveCleared?.let { cleared ->
                    binding.hudOverlay.triggerVictoryBanner(
                        title = "WAVE $cleared CLEARED!",
                        subtitle = "NEXT WAVE INCOMING  •  REWARDS SAVED"
                    )
                }
            } else {
                // Non-lethal hit: show instant damage number, sparks, hit marker & HP bar flash!
                if (repo.getProfile().soundEnabled) soundSynth.playHitConfirm()
                binding.hudOverlay.triggerHitMarker(
                    damageText = "-${hit.damageDealt}",
                    screenX = hit.screenX,
                    screenY = hit.screenY,
                    isKill = false,
                    isHeadshot = hit.isHeadshot
                )
                vibrate(if (hit.isHeadshot) 22L else 14L)
            }
        } else {
            binding.hudOverlay.triggerLaserBeam(skinId)
        }
    }

    private fun applyExposureTuning() {
        val cam = boundCamera ?: return
        val range = cam.cameraInfo.exposureState.exposureCompensationRange
        val targetIndex = if (lowLightBoostOn) {
            (range.upper / 3).coerceIn(range.lower, range.upper)
        } else {
            0.coerceIn(range.lower, range.upper)
        }
        cam.cameraControl.setExposureCompensationIndex(targetIndex)
        binding.btnLowLightBoost.text = if (lowLightBoostOn) "LOW LIGHT • +EV" else "HD • +0 EV"
        binding.btnLowLightBoost.setTextColor(
            if (lowLightBoostOn) 0xFFFFD166.toInt() else 0xFF3FE0D0.toInt()
        )
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()

            // Sharp hardware-composited full-bleed preview
            binding.cameraPreview.implementationMode = PreviewView.ImplementationMode.PERFORMANCE
            binding.cameraPreview.scaleType = PreviewView.ScaleType.FILL_CENTER

            // Request Full HD 1080p (or crisp 720p in Lite Mode to prevent overheating on 3-4GB RAM phones)
            val targetSize = if (repo.getProfile().liteModeEnabled) Size(1280, 720) else Size(1920, 1080)
            val previewResSelector = ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                .setResolutionStrategy(
                    ResolutionStrategy(
                        targetSize,
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                    )
                )
                .build()

            val previewBuilder = Preview.Builder()
                .setResolutionSelector(previewResSelector)

            // Camera2 hardware sharpening, high-quality noise reduction, crisp tonemap & continuous AF
            Camera2Interop.Extender(previewBuilder).apply {
                setCaptureRequestOption(CaptureRequest.EDGE_MODE, CaptureRequest.EDGE_MODE_HIGH_QUALITY)
                setCaptureRequestOption(
                    CaptureRequest.NOISE_REDUCTION_MODE,
                    CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY
                )
                setCaptureRequestOption(CaptureRequest.TONEMAP_MODE, CaptureRequest.TONEMAP_MODE_HIGH_QUALITY)
                setCaptureRequestOption(
                    CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
                )
                setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO)
            }

            val preview = previewBuilder.build().also {
                it.surfaceProvider = binding.cameraPreview.surfaceProvider
            }

            cameraProvider.unbindAll()
            val useCases = mutableListOf<androidx.camera.core.UseCase>(preview)
            if (mode == MODE_PRACTICE || mode == MODE_PVP) {
                val analyzer = PoseHitAnalyzer(
                    getOverlaySize = {
                        binding.hudOverlay.width.toFloat() to binding.hudOverlay.height.toFloat()
                    },
                    onHumansDetected = { humans ->
                        latestHumans = humans
                    }
                )
                poseHitAnalyzer = analyzer
                val analysisResSelector = ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(1280, 720),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                        )
                    )
                    .build()
                val imageAnalysis = ImageAnalysis.Builder()
                    .setResolutionSelector(analysisResSelector)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also { it.setAnalyzer(analysisExecutor, analyzer) }
                useCases.add(imageAnalysis)
            }

            val camera = runCatching {
                cameraProvider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    *useCases.toTypedArray()
                )
            }.getOrElse { err ->
                Toast.makeText(
                    this,
                    "Camera busy — close other camera apps and retry (${err.javaClass.simpleName}).",
                    Toast.LENGTH_LONG
                ).show()
                return@addListener
            }
            boundCamera = camera
            applyExposureTuning()

            // Initial center auto-focus + metering lock for razor-sharp image on launch
            val factory = binding.cameraPreview.meteringPointFactory
            val centerPoint = factory.createPoint(0.5f, 0.5f)
            camera.cameraControl.startFocusAndMetering(
                FocusMeteringAction.Builder(centerPoint, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                    .setAutoCancelDuration(3, java.util.concurrent.TimeUnit.SECONDS)
                    .build()
            )

            // Tap anywhere on the live feed to snap razor-sharp focus & exposure
            binding.hudOverlay.setOnTouchListener { _, event ->
                if (event.action == MotionEvent.ACTION_DOWN) {
                    val pt = binding.cameraPreview.meteringPointFactory.createPoint(event.x, event.y)
                    camera.cameraControl.startFocusAndMetering(
                        FocusMeteringAction.Builder(pt, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                            .setAutoCancelDuration(3, java.util.concurrent.TimeUnit.SECONDS)
                            .build()
                    )
                }
                false
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun vibrate(ms: Long) {
        if (!repo.getProfile().hapticsEnabled) return
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vm.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(VIBRATOR_SERVICE) as Vibrator
        }
        vibrator.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    override fun onResume() {
        super.onResume()
        enableImmersiveFullscreen()
        binding.weaponGlView.onResume()
        gyroTracker.start()
        lastTickMs = System.currentTimeMillis()
        mainHandler.post(gameLoop)
    }

    override fun onPause() {
        super.onPause()
        isFireHeld = false
        binding.weaponGlView.onPause()
        mainHandler.removeCallbacks(gameLoop)
        gyroTracker.stop()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (mode == MODE_SOLO && soloEngine.currentWave >= 1) {
            val p = repo.recordMatchHistory(
                mode = "SOLO",
                summary = "Reached Wave ${soloEngine.currentWave}",
                coinsEarned = 0,
                xpEarned = 0,
                weaponUsed = repo.getProfile().equippedWeapon.codeName
            )
            val app = application as NeonTagApp
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                app.cloudProfileSync.pushProfile(p)
            }
        }
        stopRoomObserver?.invoke()
        poseHitAnalyzer?.close()
        analysisExecutor.shutdown()
    }
}
