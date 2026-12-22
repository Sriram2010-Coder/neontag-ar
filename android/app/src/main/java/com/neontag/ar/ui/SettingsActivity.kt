package com.neontag.ar.ui

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.neontag.ar.NeonTagApp
import com.neontag.ar.R
import com.neontag.ar.auth.AuthManager
import com.neontag.ar.auth.AuthOutcome
import com.neontag.ar.auth.FirebaseAuthGateway
import com.neontag.ar.data.ProfileRepository
import com.neontag.ar.databinding.ActivitySettingsBinding
import kotlinx.coroutines.launch

class SettingsActivity : AppCompatActivity() {

    private enum class Tab(val label: String, val iconRes: Int) {
        ACCOUNT("ACCOUNT", R.drawable.ic_set_account),
        SAFETY("SAFETY", R.drawable.ic_set_safety),
        GAME("GAME", R.drawable.ic_set_game),
        ALERTS("ALERTS", R.drawable.ic_set_alerts),
        PRIVACY("PRIVACY", R.drawable.ic_set_privacy),
        HELP("HELP", R.drawable.ic_set_help)
    }

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var repo: ProfileRepository
    private lateinit var authManager: AuthManager
    private var activeTab: Tab = Tab.ACCOUNT

    private val teamColorOptions = listOf(
        "CYAN" to 0xFF00E5FF.toInt(),
        "RED" to 0xFFFF1744.toInt(),
        "GREEN" to 0xFF00E676.toInt(),
        "GOLD" to 0xFFFFD600.toInt()
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        enableImmersiveFullscreen()

        repo = (application as NeonTagApp).profileRepository
        authManager = AuthManager(
            repo,
            FirebaseAuthGateway(this),
            (application as NeonTagApp).cloudProfileSync
        )

        applySurfaceDrawables()
        buildSidebar()
        wireControls()
        selectTab(Tab.ACCOUNT)
        refreshUi()
    }

    private fun enableImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun applySurfaceDrawables() {
        binding.settingsBackdrop.style = TacticalBackdropView.Style.SKYLINE_BLUE
        val rowBg = { ChamferDrawable(0x401D2D4E, 0x3515223D, 0x2EFFFFFF, 1.5f, 12f) }
        binding.cardUsername.background = rowBg()
        binding.cardSession.background = rowBg()
        binding.rowHaptics.background = rowBg()
        binding.rowHideFlashes.background = rowBg()
        binding.rowSound.background = rowBg()
        binding.rowFlickReload.background = rowBg()
        binding.rowLiteMode.background = rowBg()
        binding.rowInvertX.background = rowBg()
        binding.rowTeamFilter.background = rowBg()
        binding.rowNotifications.background = rowBg()
        binding.rowDiagnostics.background = rowBg()

        binding.btnEditUsername.background = TacticalDrawables.chamferButtonEmerald(14f)
        binding.btnLinkGoogle.background = TacticalDrawables.chamferButtonEmerald(16f)
        binding.btnSignOut.background = TacticalDrawables.chamferButtonSlate(12f)
        binding.btnViewSafetyRules.background = TacticalDrawables.chamferButtonSlate(12f)
        binding.btnResetLocalData.background = TacticalDrawables.chamferButtonSlate(12f)
        binding.btnCopyEmail.background = TacticalDrawables.chamferButtonSlate(12f)
    }

    private fun buildSidebar() {
        val sidebar = binding.sidebarContainer
        sidebar.removeAllViews()
        val d = resources.displayMetrics.density

        for (tab in Tab.entries) {
            val selected = tab == activeTab
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    (46 * d).toInt()
                ).apply { bottomMargin = (8 * d).toInt() }
                background = if (selected) {
                    ChamferDrawable(
                        fillStart = 0x553B5BFF,
                        fillEnd = 0x441B2D5C,
                        borderColor = 0xFF7B9AFF.toInt(),
                        borderWidth = 2.2f,
                        chamferPx = 12f
                    )
                } else {
                    ChamferDrawable(0x401D2D4E, 0x3515223D, 0x22FFFFFF, 1.2f, 12f)
                }
                setPadding(0, 0, (12 * d).toInt(), 0)
                setOnClickListener { selectTab(tab) }
            }

            // Emerald active vertical bar on the left edge
            val activeBar = View(this).apply {
                layoutParams = LinearLayout.LayoutParams((4 * d).toInt(), (26 * d).toInt()).apply {
                    marginEnd = (12 * d).toInt()
                }
                setBackgroundColor(if (selected) 0xFF25C975.toInt() else Color.TRANSPARENT)
            }
            val icon = ImageView(this).apply {
                setImageResource(tab.iconRes)
                layoutParams = LinearLayout.LayoutParams((20 * d).toInt(), (20 * d).toInt())
            }
            val label = TextView(this).apply {
                text = tab.label
                setTextColor(if (selected) Color.WHITE else 0xFFD5E1F5.toInt())
                textSize = 14f
                typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
                letterSpacing = 0.06f
                setPadding((10 * d).toInt(), 0, 0, 0)
            }
            item.addView(activeBar)
            item.addView(icon)
            item.addView(label)
            sidebar.addView(item)
        }
    }

    private fun selectTab(tab: Tab) {
        activeTab = tab
        binding.panelAccount.visibility = if (tab == Tab.ACCOUNT) View.VISIBLE else View.GONE
        binding.panelSafety.visibility = if (tab == Tab.SAFETY) View.VISIBLE else View.GONE
        binding.panelGame.visibility = if (tab == Tab.GAME) View.VISIBLE else View.GONE
        binding.panelAlerts.visibility = if (tab == Tab.ALERTS) View.VISIBLE else View.GONE
        binding.panelPrivacy.visibility = if (tab == Tab.PRIVACY) View.VISIBLE else View.GONE
        binding.panelHelp.visibility = if (tab == Tab.HELP) View.VISIBLE else View.GONE
        buildSidebar()
    }

    private fun wireControls() {
        binding.btnSettingsBack.setOnClickListener { finish() }

        binding.btnEditUsername.setOnClickListener {
            val input = EditText(this).apply {
                setText(repo.getProfile().displayName)
                setSingleLine()
                setSelection(text.length)
            }
            AlertDialog.Builder(this)
                .setTitle("Edit Username")
                .setView(input)
                .setPositiveButton("Save") { _, _ ->
                    repo.updateDisplayName(input.text.toString())
                    refreshUi()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        binding.btnLinkGoogle.setOnClickListener {
            lifecycleScope.launch {
                val outcome = authManager.signInWithCredentialManager(
                    activityContext = this@SettingsActivity,
                    filterByAuthorizedAccounts = false
                )
                val msg = when (outcome) {
                    is AuthOutcome.SignedIn -> "Linked Google: ${outcome.profile.displayName}"
                    is AuthOutcome.GuestFallback -> outcome.reason
                    is AuthOutcome.CancelledOrFailed -> outcome.message
                }
                Toast.makeText(this@SettingsActivity, msg, Toast.LENGTH_LONG).show()
                refreshUi()
            }
        }
        binding.btnEmailLogin.setOnClickListener {
            showEmailLoginDialog()
        }

        binding.btnSignOut.setOnClickListener {
            authManager.signOutToGuest()
            Toast.makeText(this, "Switched to Guest profile.", Toast.LENGTH_SHORT).show()
            refreshUi()
        }

        binding.btnViewSafetyRules.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Check Your Surroundings")
                .setMessage(
                    "• Play in an open, well-lit space clear of stairs, traffic, water, and fragile items.\n" +
                        "• Get permission from people around you before playing.\n" +
                        "• Watch where you step; do not run near roads.\n" +
                        "• Enable HIDE FLASHES if sensitive to bright flashes."
                )
                .setPositiveButton("OK", null)
                .show()
        }

        binding.swHaptics.onCheckedChangeListener = { checked ->
            repo.updateSettings(hapticsEnabled = checked)
        }
        binding.swHideFlashes.onCheckedChangeListener = { checked ->
            repo.updateSettings(hideFlashes = checked)
        }
        binding.swSound.onCheckedChangeListener = { checked ->
            repo.updateSettings(soundEnabled = checked)
        }
        binding.swFlickReload.onCheckedChangeListener = { checked ->
            repo.updateSettings(flickToReload = checked)
        }
        binding.swLiteMode.onCheckedChangeListener = { checked ->
            repo.updateSettings(liteModeEnabled = checked)
        }
        binding.swInvertX.onCheckedChangeListener = { checked ->
            repo.updateSettings(invertXAim = checked)
        }
        binding.swAimHold.onCheckedChangeListener = { checked ->
            repo.updateSettings(aimHoldMode = checked)
        }
        binding.sbHipSensitivity.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                val sens = 0.50f + (progress / 100f) // 0.50x .. 2.00x
                binding.tvHipSensVal.text = String.format("%.2fx", sens)
                if (fromUser) repo.updateSettings(hipSensitivity = sens)
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) = Unit
        })
        binding.sbAdsSensitivity.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                val sens = 0.30f + (progress / 100f) // 0.30x .. 1.50x
                binding.tvAdsSensVal.text = String.format("%.2fx", sens)
                if (fromUser) repo.updateSettings(adsSensitivity = sens)
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) = Unit
        })
        binding.swTeamFilter.onCheckedChangeListener = { checked ->
            repo.updateTeamFilter(checked, repo.getProfile().teamFilterColorHex)
        }
        binding.swNotifications.onCheckedChangeListener = { checked ->
            repo.updateSettings(notificationsEnabled = checked)
        }
        binding.swDiagnostics.onCheckedChangeListener = { checked ->
            repo.updateSettings(diagnosticsEnabled = checked)
        }

        binding.btnResetLocalData.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Reset Local Progress?")
                .setMessage("Clears coins, XP, skins, upgrades, and crates stored on this device.")
                .setPositiveButton("Reset") { _, _ ->
                    repo.resetAllProgress()
                    Toast.makeText(this, "Local progress reset.", Toast.LENGTH_SHORT).show()
                    refreshUi()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        binding.btnCopyEmail.setOnClickListener {
            val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cb.setPrimaryClip(ClipData.newPlainText("NeonTag Support", "support@neontag.ar"))
            Toast.makeText(this, "Copied support@neontag.ar", Toast.LENGTH_SHORT).show()
        }

        binding.btnCheckUpdate.setOnClickListener {
            com.neontag.ar.updater.UpdateDialogHelper.checkManually(this)
        }
        binding.btnConfigUpdateRepo.setOnClickListener {
            com.neontag.ar.updater.UpdateDialogHelper.showConfigureRepoDialog(this)
        }
    }

    private fun showEmailLoginDialog() {
        val d = resources.displayMetrics.density
        val pad = (18 * d).toInt()
        val emailInput = EditText(this).apply {
            hint = "Email address"
            inputType = android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            setSingleLine(true)
        }
        val passInput = EditText(this).apply {
            hint = "Password (min 6 chars)"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(emailInput)
            addView(passInput)
        }
        AlertDialog.Builder(this)
            .setTitle("Email Sign-In")
            .setMessage("Sign in, create a new account, or send a password reset email via Firebase.")
            .setView(box)
            .setPositiveButton("SIGN IN") { _, _ ->
                val email = emailInput.text.toString().trim()
                val pass = passInput.text.toString()
                if (email.isEmpty() || pass.length < 6) {
                    Toast.makeText(this, "Enter a valid email and 6+ character password.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                lifecycleScope.launch {
                    when (val res = authManager.signInWithEmail(email, pass)) {
                        is AuthOutcome.SignedIn -> Toast.makeText(this@SettingsActivity, "Signed in as ${res.profile.displayName}", Toast.LENGTH_SHORT).show()
                        is AuthOutcome.GuestFallback -> Toast.makeText(this@SettingsActivity, res.reason, Toast.LENGTH_LONG).show()
                        is AuthOutcome.CancelledOrFailed -> Toast.makeText(this@SettingsActivity, res.message, Toast.LENGTH_LONG).show()
                    }
                    refreshUi()
                }
            }
            .setNeutralButton("CREATE ACCOUNT") { _, _ ->
                val email = emailInput.text.toString().trim()
                val pass = passInput.text.toString()
                if (email.isEmpty() || pass.length < 6) {
                    Toast.makeText(this, "Enter a valid email and 6+ character password.", Toast.LENGTH_SHORT).show()
                    return@setNeutralButton
                }
                lifecycleScope.launch {
                    when (val res = authManager.registerWithEmail(email, pass)) {
                        is AuthOutcome.SignedIn -> Toast.makeText(this@SettingsActivity, "Account created! Verification email sent.", Toast.LENGTH_LONG).show()
                        is AuthOutcome.GuestFallback -> Toast.makeText(this@SettingsActivity, res.reason, Toast.LENGTH_LONG).show()
                        is AuthOutcome.CancelledOrFailed -> Toast.makeText(this@SettingsActivity, res.message, Toast.LENGTH_LONG).show()
                    }
                    refreshUi()
                }
            }
            .setNegativeButton("RESET PASS") { _, _ ->
                val email = emailInput.text.toString().trim()
                if (email.isEmpty()) {
                    Toast.makeText(this, "Enter your email first to reset password.", Toast.LENGTH_SHORT).show()
                    return@setNegativeButton
                }
                lifecycleScope.launch {
                    val ok = authManager.sendPasswordReset(email)
                    Toast.makeText(
                        this@SettingsActivity,
                        if (ok) "Password reset email sent to $email" else "Could not send reset email.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
            .show()
    }

    private fun renderTeamColorChips() {
        val container = binding.teamColorChips
        container.removeAllViews()
        val profile = repo.getProfile()
        val d = resources.displayMetrics.density

        for ((name, colorHex) in teamColorOptions) {
            val selected = profile.teamFilterColorHex == colorHex
            val chip = TextView(this).apply {
                text = name
                textSize = 10f
                typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
                setTextColor(if (selected) 0xFF0D1526.toInt() else Color.WHITE)
                gravity = Gravity.CENTER
                setPadding((10 * d).toInt(), (4 * d).toInt(), (10 * d).toInt(), (4 * d).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    (26 * d).toInt()
                ).apply { marginEnd = (6 * d).toInt() }
                background = ChamferDrawable(
                    fillStart = if (selected) colorHex else 0x22FFFFFF,
                    fillEnd = if (selected) colorHex else 0x18FFFFFF,
                    borderColor = colorHex,
                    borderWidth = if (selected) 2.5f else 1.5f,
                    chamferPx = 6f
                )
                setOnClickListener {
                    repo.updateTeamFilter(profile.teamFilterEnabled, colorHex)
                    renderTeamColorChips()
                }
            }
            container.addView(chip)
        }
    }

    private fun refreshUi() {
        val p = repo.getProfile()
        binding.tvUsernameValue.text = p.displayName
        if (p.isGuest) {
            binding.tvSessionStatus.text = "GUEST PROFILE"
            binding.tvSessionStatus.setTextColor(0xFFFF7A8A.toInt())
            binding.btnLinkGoogle.text = "LINK GOOGLE"
        } else {
            binding.tvSessionStatus.text = "LINKED: ${p.uid.take(10)}"
            binding.tvSessionStatus.setTextColor(0xFF25C975.toInt())
            binding.btnLinkGoogle.text = "SWITCH GOOGLE"
        }

        val firebaseReady = authManager.isLiveFirebaseReady()
        binding.tvFirebaseAuthNote.text = if (firebaseReady) {
            "Firebase Auth active. Link Google to sync your progress across devices."
        } else {
            "Offline/Guest mode active. Add app/google-services.json and rebuild to enable live Google login."
        }

        binding.swHaptics.isChecked = p.hapticsEnabled
        binding.swHideFlashes.isChecked = p.hideFlashes
        binding.swSound.isChecked = p.soundEnabled
        binding.swFlickReload.isChecked = p.flickToReload
        binding.swLiteMode.isChecked = p.liteModeEnabled
        binding.swInvertX.isChecked = p.invertXAim
        binding.swAimHold.isChecked = p.aimHoldMode
        binding.sbHipSensitivity.progress = ((p.hipSensitivity - 0.50f) * 100f).toInt().coerceIn(0, 150)
        binding.tvHipSensVal.text = String.format("%.2fx", p.hipSensitivity)
        binding.sbAdsSensitivity.progress = ((p.adsSensitivity - 0.30f) * 100f).toInt().coerceIn(0, 120)
        binding.tvAdsSensVal.text = String.format("%.2fx", p.adsSensitivity)
        binding.swTeamFilter.isChecked = p.teamFilterEnabled
        binding.swNotifications.isChecked = p.notificationsEnabled
        binding.swDiagnostics.isChecked = p.diagnosticsEnabled

        binding.tvAboutInfo.text =
            "NeonTag AR v${com.neontag.ar.BuildConfig.VERSION_NAME} — Zero ARCore required.\n" +
                "Engine: CameraX + OpenGL ES 3D + 1:1 Gyroscope + ML Kit Pose Detection\n" +
                "Firebase Live Config: ${if (firebaseReady) "Connected" else "Offline / Guest Fallback"}"

        renderTeamColorChips()
    }
}
