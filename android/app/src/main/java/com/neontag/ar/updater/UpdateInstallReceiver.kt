package com.neontag.ar.updater

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.Toast

/**
 * Handles callbacks from Android's PackageInstaller Session API so updates present
 * smoothly from inside NeonTag AR without throwing FileProvider/external-viewer prompts.
 */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(confirmIntent) }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                Toast.makeText(context, "NeonTag AR updated successfully!", Toast.LENGTH_SHORT).show()
            }
            PackageInstaller.STATUS_FAILURE_CONFLICT -> {
                Toast.makeText(
                    context,
                    "Signature changed (debug → release). Uninstall old app once, then install v1.0.7!",
                    Toast.LENGTH_LONG
                ).show()
            }
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                if (!msg.isNullOrBlank()) {
                    Toast.makeText(context, "Update status: $msg", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}
