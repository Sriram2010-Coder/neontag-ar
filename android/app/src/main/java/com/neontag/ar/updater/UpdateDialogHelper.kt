package com.neontag.ar.updater

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatButton
import androidx.lifecycle.lifecycleScope
import com.neontag.ar.BuildConfig
import com.neontag.ar.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object UpdateDialogHelper {

    fun checkSilentlyOnLaunch(activity: AppCompatActivity) {
        val repo = AppUpdateManager.getConfiguredRepo(activity)
        if (repo.isEmpty()) return
        activity.lifecycleScope.launch {
            val res = AppUpdateManager.checkForUpdate(activity, BuildConfig.VERSION_NAME)
            if (res is UpdateCheckResult.Available && !activity.isFinishing && !activity.isDestroyed) {
                showTacticalUpdateDialog(activity, res.release)
            }
        }
    }

    fun checkManually(activity: AppCompatActivity) {
        val repo = AppUpdateManager.getConfiguredRepo(activity)
        if (repo.isEmpty()) {
            showConfigureRepoDialog(activity) { checkManually(activity) }
            return
        }
        Toast.makeText(activity, "Checking $repo for updates…", Toast.LENGTH_SHORT).show()
        activity.lifecycleScope.launch {
            when (val res = AppUpdateManager.checkForUpdate(activity, BuildConfig.VERSION_NAME)) {
                is UpdateCheckResult.Available -> showTacticalUpdateDialog(activity, res.release)
                UpdateCheckResult.UpToDate -> {
                    Toast.makeText(activity, "You're up to date (v${BuildConfig.VERSION_NAME})", Toast.LENGTH_SHORT).show()
                }
                UpdateCheckResult.NotConfigured -> showConfigureRepoDialog(activity)
                is UpdateCheckResult.Error -> {
                    Toast.makeText(activity, "Update check failed: ${res.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun showConfigureRepoDialog(activity: AppCompatActivity, onSaved: (() -> Unit)? = null) {
        val input = EditText(activity).apply {
            hint = "username/neontag-ar"
            setText(AppUpdateManager.getConfiguredRepo(activity))
            setSingleLine(true)
        }
        val pad = (18 * activity.resources.displayMetrics.density).toInt()
        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        AlertDialog.Builder(activity)
            .setTitle("GitHub Releases Repo")
            .setMessage("Enter owner/repo (or paste the GitHub URL). NeonTag AR will download and install new APKs right inside the app.")
            .setView(container)
            .setPositiveButton("SAVE") { _, _ ->
                AppUpdateManager.setConfiguredRepo(activity, input.text.toString())
                Toast.makeText(activity, "Saved update repo!", Toast.LENGTH_SHORT).show()
                onSaved?.invoke()
            }
            .setNegativeButton("CANCEL", null)
            .show()
    }

    fun computeDialogWidthPx(screenWidthPx: Int): Int {
        val maxW = (screenWidthPx * 0.90f).toInt().coerceAtLeast(320)
        val minW = minOf(720, maxW)
        return (screenWidthPx * 0.62f).toInt().coerceIn(minW, maxW)
    }

    /**
     * Sleek dark-navy chamfered tactical update modal with live in-app progress bar
     * and smooth entrance animation — matches Light Wars AR V8.0.4 modal styling.
     */
    private fun showTacticalUpdateDialog(activity: AppCompatActivity, release: ReleaseInfo) {
        if (activity.isFinishing || activity.isDestroyed) return
        runCatching {
            val dialog = Dialog(activity)
            val view = activity.layoutInflater.inflate(R.layout.dialog_update_tactical, null)
            dialog.setContentView(view)
            dialog.window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                setLayout(
                    computeDialogWidthPx(activity.resources.displayMetrics.widthPixels),
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }

        val cardRoot = view.findViewById<View>(R.id.updateCardRoot)
        val tvTitle = view.findViewById<TextView>(R.id.tvUpdateTitle)
        val tvVersion = view.findViewById<TextView>(R.id.tvUpdateVersionBadge)
        val tvMeta = view.findViewById<TextView>(R.id.tvUpdateMeta)
        val tvNotes = view.findViewById<TextView>(R.id.tvUpdateNotes)
        val progressContainer = view.findViewById<View>(R.id.updateProgressContainer)
        val tvProgressLabel = view.findViewById<TextView>(R.id.tvUpdateProgressLabel)
        val tvPercent = view.findViewById<TextView>(R.id.tvUpdatePercent)
        val pb = view.findViewById<ProgressBar>(R.id.pbUpdateDownload)
        val buttonsRow = view.findViewById<View>(R.id.updateButtonsRow)
        val btnLater = view.findViewById<AppCompatButton>(R.id.btnUpdateLater)
        val btnNow = view.findViewById<AppCompatButton>(R.id.btnUpdateNow)

        tvTitle.text = release.title.uppercase()
        tvVersion.text = "v${BuildConfig.VERSION_NAME} → ${release.tagName}"
        val sizeMb = if (release.apkSizeBytes > 0) {
            String.format("%.1f MB  •  ", release.apkSizeBytes / (1024f * 1024f))
        } else ""
        tvMeta.text = "${sizeMb}DOWNLOADS & INSTALLS INSIDE NEONTAG AR"
        tvNotes.text = release.changelog.take(500)

        btnLater.setOnClickListener { dialog.dismiss() }
        btnNow.setOnClickListener {
            dialog.setCancelable(false)
            buttonsRow.visibility = View.GONE
            progressContainer.visibility = View.VISIBLE
            tvProgressLabel.text = "DOWNLOADING ${release.apkFileName}…"
            tvPercent.text = "0%"
            pb.progress = 0

            activity.lifecycleScope.launch {
                val result = AppUpdateManager.downloadApk(activity, release) { pct, _, _ ->
                    activity.runOnUiThread {
                        pb.progress = pct
                        tvPercent.text = "$pct%"
                    }
                }
                withContext(Dispatchers.Main) {
                    dialog.dismiss()
                    result.onSuccess { apkFile ->
                        val launched = AppUpdateManager.installApk(activity, apkFile)
                        if (!launched) {
                            Toast.makeText(
                                activity,
                                "Enable 'Allow from this source', then tap CHECK UPDATE again.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }.onFailure { err ->
                        Toast.makeText(activity, "Download failed: ${err.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }

        // Smooth pop-in tactical entrance animation
        cardRoot.alpha = 0f
        cardRoot.scaleX = 0.90f
        cardRoot.scaleY = 0.90f
        cardRoot.translationY = 26f
        dialog.show()
        cardRoot.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .translationY(0f)
            .setDuration(260L)
            .setInterpolator(DecelerateInterpolator(1.8f))
            .start()
        }.onFailure { err ->
            Toast.makeText(activity, "Update ready (${release.tagName}): ${err.message}", Toast.LENGTH_LONG).show()
        }
    }
}
