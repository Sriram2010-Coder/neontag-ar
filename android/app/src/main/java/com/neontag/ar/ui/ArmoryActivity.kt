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
import com.neontag.ar.NeonTagApp
import com.neontag.ar.data.ProfileRepository
import com.neontag.ar.databinding.ActivityArmoryBinding
import com.neontag.ar.engine.BlasterController
import com.neontag.ar.model.AttachmentSlot
import com.neontag.ar.model.SkinCatalog
import com.neontag.ar.model.WeaponType

class ArmoryActivity : AppCompatActivity() {

    private enum class DockMode { WEAPONS, FINISHES, GUNSMITH }

    private lateinit var binding: ActivityArmoryBinding
    private lateinit var repo: ProfileRepository
    private var dockMode: DockMode = DockMode.WEAPONS
    private var selectedSlot: AttachmentSlot = AttachmentSlot.BARREL

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityArmoryBinding.inflate(layoutInflater)
        setContentView(binding.root)
        enableImmersiveFullscreen()

        repo = (application as NeonTagApp).profileRepository

        binding.armoryBackdrop.style = TacticalBackdropView.Style.ARMORY_TEAL
        binding.btnPrimaryArmoryAction.background = TacticalDrawables.chamferButtonCobalt(16f)

        binding.btnArmoryBack.setOnClickListener { finish() }
        binding.btnTryWeapon.setOnClickListener {
            startActivity(Intent(this, ArenaActivity::class.java).apply {
                putExtra(ArenaActivity.EXTRA_MODE, ArenaActivity.MODE_PRACTICE)
            })
        }

        binding.tabWeapons.setOnClickListener {
            dockMode = DockMode.WEAPONS
            refreshAll()
        }
        binding.tabFinishes.setOnClickListener {
            dockMode = DockMode.FINISHES
            refreshAll()
        }
        binding.tabGunsmith.setOnClickListener {
            dockMode = DockMode.GUNSMITH
            refreshAll()
        }

        binding.btnPrimaryArmoryAction.setOnClickListener {
            if (dockMode != DockMode.GUNSMITH) {
                dockMode = DockMode.GUNSMITH
                refreshAll()
            } else {
                val weapon = repo.getProfile().equippedWeapon
                val ok = repo.upgradeWeaponAttachment(weapon, selectedSlot)
                if (ok) {
                    Toast.makeText(this, "${selectedSlot.label} upgraded!", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Max tier reached or insufficient Coins.", Toast.LENGTH_SHORT).show()
                }
                refreshAll()
            }
        }

        refreshAll()
    }

    private fun enableImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun refreshAll() {
        val profile = repo.getProfile()
        val weapon = profile.equippedWeapon
        val upgrades = profile.upgradesFor(weapon)
        val skin = SkinCatalog.byId(profile.equippedSkinId)

        binding.tvArmoryCoins.text = String.format("%,d", profile.coins)
        binding.tvArmoryHeaderTitle.text = if (dockMode == DockMode.GUNSMITH) "GUNSMITH" else "ARMORY"
        binding.tvWeaponTitle.text = weapon.codeName
        binding.tvWeaponTierBadge.text = "MK ${upgrades.totalLevel}"
        binding.tvWeaponLevelSub.text = "GUN LEVEL ${upgrades.totalLevel}  •  ${skin.name.uppercase()} (+${skin.damageBonusPct}% DMG)"

        binding.armoryWeaponShowcase.weapon = weapon
        binding.armoryWeaponShowcase.skinId = skin.id
        binding.armoryWeaponShowcase.upgrades = upgrades

        val blaster = BlasterController(weapon, skin.id, false, upgrades)
        val dmg = blaster.effectiveDamage()
        val rpm = (60_000L / blaster.effectiveFireRateMs()).toInt()
        val mag = blaster.effectiveMaxAmmo()
        val cool = blaster.effectiveCooldownPerSec().toInt()
        val optic = blaster.effectiveReticleRadiusPx().toInt()

        binding.tvStatDamage.text = "$dmg DMG"
        binding.tvStatFireRate.text = "$rpm RPM"
        binding.tvStatMag.text = "$mag RDS"
        binding.tvStatCooling.text = "$cool /S"
        binding.tvStatOptic.text = "$optic PX"

        binding.barDamage.filledSegments = (dmg / 5).coerceIn(1, 14)
        binding.barFireRate.filledSegments = (rpm / 45).coerceIn(1, 14)
        binding.barMag.filledSegments = (mag / 3).coerceIn(1, 14)
        binding.barCooling.filledSegments = (cool / 3).coerceIn(1, 14)
        binding.barOptic.filledSegments = (optic / 7).coerceIn(1, 14)

        // Reset delta previews
        listOf(binding.barDamage, binding.barFireRate, binding.barMag, binding.barCooling, binding.barOptic)
            .forEach { it.deltaSegments = 0 }

        if (dockMode == DockMode.GUNSMITH) {
            val tier = upgrades.tierFor(selectedSlot)
            binding.tvInspectorTitle.text = "${selectedSlot.label}  •  TIER $tier/${selectedSlot.maxTier}"
            if (tier < selectedSlot.maxTier) {
                when (selectedSlot) {
                    AttachmentSlot.BARREL -> binding.barDamage.deltaSegments = 2
                    AttachmentSlot.MUZZLE -> binding.barFireRate.deltaSegments = 2
                    AttachmentSlot.GRIP -> binding.barMag.deltaSegments = 2
                    AttachmentSlot.CORE -> binding.barCooling.deltaSegments = 2
                    AttachmentSlot.OPTIC -> binding.barOptic.deltaSegments = 2
                }
                val cost = selectedSlot.upgradeCost(tier)
                binding.btnPrimaryArmoryAction.text = "INSTALL  N $cost"
                binding.btnPrimaryArmoryAction.isEnabled = profile.coins >= cost
            } else {
                binding.btnPrimaryArmoryAction.text = "MAX TIER"
                binding.btnPrimaryArmoryAction.isEnabled = false
            }
        } else {
            binding.tvInspectorTitle.text = "WEAPON STATS"
            binding.btnPrimaryArmoryAction.text = "GUNSMITH"
            binding.btnPrimaryArmoryAction.isEnabled = true
        }

        // Update dock tab highlights
        fun styleTab(tv: TextView, active: Boolean) {
            if (active) {
                tv.setBackgroundColor(0xFF00E676.toInt())
                tv.setTextColor(0xFF0D1526.toInt())
            } else {
                tv.setBackgroundResource(com.neontag.ar.R.drawable.card_tactical)
                tv.setTextColor(Color.WHITE)
            }
        }
        styleTab(binding.tabWeapons, dockMode == DockMode.WEAPONS)
        styleTab(binding.tabFinishes, dockMode == DockMode.FINISHES)
        styleTab(binding.tabGunsmith, dockMode == DockMode.GUNSMITH)

        renderDock()
    }

    private fun renderDock() {
        val container = binding.armoryDockContainer
        container.removeAllViews()
        val d = resources.displayMetrics.density
        val profile = repo.getProfile()

        when (dockMode) {
            DockMode.WEAPONS -> {
                for (w in WeaponType.entries) {
                    val unlocked = profile.isWeaponUnlocked(w)
                    val selected = w == profile.equippedWeapon
                    val cardColor = when (w.category) {
                        com.neontag.ar.model.WeaponCategory.ASSAULT -> 0xFF3FE0D0.toInt()
                        com.neontag.ar.model.WeaponCategory.SMG -> 0xFF4768FF.toInt()
                        com.neontag.ar.model.WeaponCategory.SHOTGUN -> 0xFFFF6D00.toInt()
                        com.neontag.ar.model.WeaponCategory.SNIPER -> 0xFFD500F9.toInt()
                        com.neontag.ar.model.WeaponCategory.PISTOL -> 0xFFFFD166.toInt()
                    }
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        background = TacticalDrawables.rarityCard(cardColor, selected)
                        alpha = if (unlocked) 1f else 0.72f
                        layoutParams = LinearLayout.LayoutParams((200 * d).toInt(), (66 * d).toInt()).apply {
                            marginEnd = (10 * d).toInt()
                        }
                        setPadding((8 * d).toInt(), (6 * d).toInt(), (8 * d).toInt(), (6 * d).toInt())
                        setOnClickListener {
                            if (unlocked) {
                                repo.equipWeapon(w)
                                refreshAll()
                            } else {
                                val bought = repo.unlockWeapon(w)
                                if (bought) {
                                    Toast.makeText(this@ArmoryActivity, "Unlocked & equipped ${w.codeName}!", Toast.LENGTH_SHORT).show()
                                    refreshAll()
                                } else {
                                    Toast.makeText(this@ArmoryActivity, "Need ${w.priceCoins} Coins to unlock ${w.codeName}.", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                    val preview = WeaponShowcaseView(this).apply {
                        weapon = w
                        skinId = profile.equippedSkinId
                        bobbing = false
                        layoutParams = LinearLayout.LayoutParams((86 * d).toInt(), (50 * d).toInt())
                    }
                    val labelCol = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding((6 * d).toInt(), 0, 0, 0)
                    }
                    labelCol.addView(TextView(this).apply {
                        text = "${w.codeName}"
                        setTextColor(Color.WHITE)
                        textSize = 13f
                        typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD_ITALIC)
                    })
                    labelCol.addView(TextView(this).apply {
                        text = when {
                            selected -> "${w.category.label} • EQUIPPED"
                            unlocked -> "${w.category.label} • FREE"
                            else -> "UNLOCK N ${w.priceCoins}"
                        }
                        setTextColor(if (selected) 0xFF0D1526.toInt() else 0xFFFFFFFF.toInt())
                        textSize = 9.5f
                        typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)
                    })
                    card.addView(preview)
                    card.addView(labelCol)
                    container.addView(card)
                }
            }

            DockMode.FINISHES -> {
                for (skin in SkinCatalog.allSkins) {
                    val unlocked = profile.unlockedSkinIds.contains(skin.id)
                    val equipped = profile.equippedSkinId == skin.id
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        background = TacticalDrawables.rarityCard(skin.rarity.colorHex.toInt(), equipped)
                        alpha = if (unlocked) 1f else 0.45f
                        layoutParams = LinearLayout.LayoutParams((150 * d).toInt(), (68 * d).toInt()).apply {
                            marginEnd = (10 * d).toInt()
                        }
                        setPadding((8 * d).toInt(), (6 * d).toInt(), (8 * d).toInt(), (6 * d).toInt())
                        setOnClickListener {
                            if (unlocked) {
                                repo.equipSkin(skin.id)
                                refreshAll()
                            } else {
                                Toast.makeText(this@ArmoryActivity, "Unlock in ${skin.rarity.displayName} Loot Crates!", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    card.addView(TextView(this).apply {
                        text = skin.name.uppercase()
                        setTextColor(Color.WHITE)
                        textSize = 12f
                        typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD_ITALIC)
                    })
                    card.addView(TextView(this).apply {
                        text = if (equipped) "EQUIPPED" else if (unlocked) "${skin.rarity.displayName.uppercase()} +${skin.damageBonusPct}%" else "LOCKED"
                        setTextColor(0xFFFFFFFF.toInt())
                        textSize = 10f
                    })
                    container.addView(card)
                }
            }

            DockMode.GUNSMITH -> {
                val upgrades = profile.upgradesFor(profile.equippedWeapon)
                for (slot in AttachmentSlot.entries) {
                    val tier = upgrades.tierFor(slot)
                    val selected = slot == selectedSlot
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        background = ChamferDrawable(
                            fillStart = if (selected) 0x553B5BFF else 0x26FFFFFF,
                            fillEnd = if (selected) 0x441B2D73 else 0x18FFFFFF,
                            borderColor = if (selected) 0xFF3FE0D0.toInt() else 0x33FFFFFF,
                            borderWidth = if (selected) 2.5f else 1.2f,
                            chamferPx = 10f,
                            bottomAccentColor = if (selected) 0xFF3FE0D0.toInt() else 0
                        )
                        layoutParams = LinearLayout.LayoutParams((132 * d).toInt(), (66 * d).toInt()).apply {
                            marginEnd = (10 * d).toInt()
                        }
                        setOnClickListener {
                            selectedSlot = slot
                            refreshAll()
                        }
                    }
                    card.addView(TextView(this).apply {
                        text = slot.label
                        setTextColor(Color.WHITE)
                        textSize = 13f
                        typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)
                    })
                    card.addView(TextView(this).apply {
                        text = "TIER $tier/${slot.maxTier}"
                        setTextColor(if (tier == slot.maxTier) 0xFFFFD166.toInt() else 0xFF3FE0D0.toInt())
                        textSize = 10f
                    })
                    container.addView(card)
                }
            }
        }
    }
}
