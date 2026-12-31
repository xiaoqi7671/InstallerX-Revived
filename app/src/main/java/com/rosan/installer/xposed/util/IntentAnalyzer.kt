// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
// Derived from InxLocker (https://github.com/Chimioo/InxLocker), GPL-3.0
@file:Suppress("DEPRECATION")

package com.rosan.installer.xposed.util

import android.content.Intent
import com.rosan.installer.xposed.core.XposedLog
import com.rosan.installer.xposed.prefs.PrefsProvider

object IntentAnalyzer {
    private const val TAG = "IntentAnalyzer"
    private const val INTENT_ACTION_CONFIRM_INSTALL = "android.content.pm.action.CONFIRM_INSTALL"
    private const val INTENT_ACTION_CONFIRM_PERMISSIONS = "android.content.pm.action.CONFIRM_PERMISSIONS"

    sealed class Result {
        object ShouldRedirect : Result()
        object ShouldNotRedirect : Result()
    }

    fun analyze(intent: Intent): Result = runCatching {
        // Filter by action before touching any other Intent fields. This runs for every Activity
        // launch in system_server, so parsing/logging arbitrary intents is both wasteful and a
        // privacy risk.
        if (intent.action !in allowedActions) return Result.ShouldNotRedirect
        if (intent.action == Intent.ACTION_DELETE && intent.data?.scheme != "package") {
            return Result.ShouldNotRedirect
        }

        if (PrefsProvider.isDebugLogEnabled()) {
            val original = IntentSnapshot.capture(intent)
            XposedLog.d(TAG, "Intent action: ${original.action}")
            XposedLog.d(TAG, "Intent component: ${original.component}")
            XposedLog.d(TAG, "package: ${original.packageName}")
            XposedLog.d(TAG, "Intent type: ${intent.type}")
        }

        val forcedComponentPackages = PrefsProvider
            .getStringSet(PrefsProvider.KEY_FORCED_INSTALLER_COMPONENTS)
            .mapNotNull {
                it.substringBefore('/', missingDelimiterValue = "").takeIf { pkg -> pkg.isNotBlank() }
            }
            .toSet()
        val forceRedirect = PrefsProvider.getBoolean(PrefsProvider.KEY_FORCE_REDIRECT, false)

        intent.takeIf {
            mimeTypeFromIntent(it) || hasValidAction(it) || mimeTypeFromCIntentData(it)
        }?.takeIf {
            !hasSpecificComponent(it) || forceRedirect || (it.component?.packageName in forcedComponentPackages)
        }?.run {
            when (action) {
                Intent.ACTION_DELETE,
                Intent.ACTION_UNINSTALL_PACKAGE -> {
                    if (PrefsProvider.getBoolean(PrefsProvider.KEY_INTERCEPT_UNINSTALL, false)) {
                        Result.ShouldRedirect
                    } else {
                        Result.ShouldNotRedirect
                    }
                }

                INTENT_ACTION_CONFIRM_INSTALL,
                INTENT_ACTION_CONFIRM_PERMISSIONS -> {
                    if (PrefsProvider.getBoolean(PrefsProvider.KEY_INTERCEPT_SESSION_INSTALL, false)) {
                        Result.ShouldRedirect
                    } else {
                        Result.ShouldNotRedirect
                    }
                }

                else -> Result.ShouldRedirect
            }
        } ?: Result.ShouldNotRedirect
    }.getOrElse {
        Result.ShouldNotRedirect
    }

    /**
     * Whether this Intent is a recognized install/uninstall request (before action normalization).
     * Used by vendor jump-confirmation bypass to avoid touching unrelated Activity launches.
     */
    fun isInstallOrUninstallRequest(intent: Intent): Boolean = runCatching {
        if (intent.action !in allowedActions) return@runCatching false
        if (intent.action == Intent.ACTION_DELETE && intent.data?.scheme != "package") {
            return@runCatching false
        }
        mimeTypeFromIntent(intent) || hasValidAction(intent) || mimeTypeFromCIntentData(intent)
    }.getOrDefault(false)

    private fun hasValidAction(intent: Intent): Boolean = when (intent.action) {
        Intent.ACTION_INSTALL_PACKAGE,
        INTENT_ACTION_CONFIRM_INSTALL,
        INTENT_ACTION_CONFIRM_PERMISSIONS,
        Intent.ACTION_UNINSTALL_PACKAGE,
        -> true

        Intent.ACTION_DELETE -> intent.data?.scheme == "package"
        else -> false
    }

    private fun mimeTypeFromIntent(intent: Intent): Boolean {
        return intent.type == "application/vnd.android.package-archive"
    }

    private fun mimeTypeFromCIntentData(intent: Intent): Boolean {
        val uri = intent.data?.toString().orEmpty()
        return hasApkFileExtension(uri) &&
            (uri.startsWith("file://") || uri.startsWith("content://"))
    }

    private fun hasApkFileExtension(uri: String): Boolean {
        val ext = uri.lowercase()
        return listOf(".apk", ".apks", ".apk.1").any { ext.endsWith(it) }
    }

    private fun hasSpecificComponent(intent: Intent): Boolean {
        return intent.component != null
    }

    private val allowedActions = listOf(
        Intent.ACTION_VIEW,
        Intent.ACTION_INSTALL_PACKAGE,
        INTENT_ACTION_CONFIRM_INSTALL,
        INTENT_ACTION_CONFIRM_PERMISSIONS,
        Intent.ACTION_UNINSTALL_PACKAGE,
        Intent.ACTION_DELETE,
    )
}
