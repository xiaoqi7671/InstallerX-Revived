// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package com.rosan.installer.ui.activity

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import com.rosan.installer.core.app.ActivityContracts
import timber.log.Timber

/**
 * Compatibility entry for uninstall / app-info intents.
 *
 * Foreground install and uninstall requests are unified in [InstallerActivity] so they share the
 * same queue UI and can be switched or batch-executed without dropping requests.
 */
class UninstallerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        forwardToInstaller(intent)
        finish()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        forwardToInstaller(intent)
        finish()
    }

    private fun forwardToInstaller(sourceIntent: Intent?) {
        if (sourceIntent == null) return
        val forwarded = Intent(sourceIntent).apply {
            setClass(this@UninstallerActivity, InstallerActivity::class.java)
            putExtra(ActivityContracts.EXTRA_UNINSTALL_REQUEST, true)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP,
            )
            removeExtra(ActivityContracts.KEY_INSTALLER_ID)
            removeExtra(ActivityContracts.KEY_UNINSTALLER_ID)
        }
        runCatching {
            startActivity(forwarded)
        }.onFailure {
            Timber.e(it, "Failed to forward uninstall request to InstallerActivity")
        }
    }
}
