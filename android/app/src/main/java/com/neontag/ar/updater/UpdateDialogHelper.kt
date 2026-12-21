package com.neontag.ar.updater

import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.neontag.ar.BuildConfig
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
                showUpdateAvailableDialog(activity, res.release)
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
                is UpdateCheckResult.Available -> showUpdateAvailableDialog(activity, res.release)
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

    private fun showUpdateAvailableDialog(activity: AppCompatActivity, release: ReleaseInfo) {
        val sizeMb = if (release.apkSizeBytes > 0) {
            String.format(" • %.1f MB", release.apkSizeBytes / (1024f * 1024f))
        } else ""
        AlertDialog.Builder(activity)
            .setTitle("Update Available: ${release.tagName}")
            .setMessage(
                "Current: v${BuildConfig.VERSION_NAME}\nNew: ${release.tagName}$sizeMb\n\n${release.changelog.take(400)}"
            )
            .setPositiveButton("UPDATE NOW") { _, _ ->
                startInAppDownloadAndInstall(activity, release)
            }
            .setNegativeButton("LATER", null)
            .show()
    }

    private fun startInAppDownloadAndInstall(activity: AppCompatActivity, release: ReleaseInfo) {
        val d = activity.resources.displayMetrics.density
        val pad = (20 * d).toInt()
        val statusText = TextView(activity).apply {
            text = "Downloading ${release.apkFileName}… 0%"
            textSize = 13f
        }
        val progressBar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (10 * d).toInt() }
        }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad / 2)
            addView(statusText)
            addView(progressBar)
        }
        val dialog = AlertDialog.Builder(activity)
            .setTitle("Updating In-App")
            .setView(box)
            .setCancelable(false)
            .create()
        dialog.show()

        activity.lifecycleScope.launch {
            val result = AppUpdateManager.downloadApk(activity, release) { pct, _, _ ->
                activity.runOnUiThread {
                    progressBar.progress = pct
                    statusText.text = "Downloading ${release.apkFileName}… $pct%"
                }
            }
            withContext(Dispatchers.Main) {
                dialog.dismiss()
                result.onSuccess { apkFile ->
                    val launched = AppUpdateManager.installApk(activity, apkFile)
                    if (!launched) {
                        Toast.makeText(
                            activity,
                            "Enable 'Allow from this source', then tap CHECK UPDATE again to install.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }.onFailure { err ->
                    Toast.makeText(activity, "Download failed: ${err.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}
