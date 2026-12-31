// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
// Derived from InxLocker (https://github.com/Chimioo/InxLocker), GPL-3.0
@file:Suppress("DEPRECATION")

package com.rosan.installer.xposed.util

import android.content.ComponentName
import android.content.Intent
import com.rosan.installer.xposed.core.XposedLog
import com.rosan.installer.xposed.prefs.PrefsProvider

object IntentRedirector {
    private const val TAG = "InstallerRedirect"

    private fun getSelectedInstallerPackage(): String? {
        val value = PrefsProvider.getString(PrefsProvider.KEY_SELECTED_INSTALLER_PACKAGE, "")
        return if (value.isNullOrBlank()) null else value
    }

    private fun getSelectedUninstallerPackage(): String? {
        val value = PrefsProvider.getString(PrefsProvider.KEY_SELECTED_UNINSTALLER_PACKAGE, "")
        return if (value.isNullOrBlank()) null else value
    }

    private fun getFollowUninstallWithInstaller(): Boolean {
        return PrefsProvider.getBoolean(PrefsProvider.KEY_FOLLOW_UNINSTALL_WITH_INSTALLER, true)
    }

    private fun getTargetPackageForIntent(intent: Intent): String? {
        val isUninstall = intent.action == ACTION_DELETE || intent.action == ACTION_UNINSTALL_PACKAGE
        return if (isUninstall) {
            if (getFollowUninstallWithInstaller()) {
                getSelectedInstallerPackage()
            } else {
                getSelectedUninstallerPackage()
            }
        } else {
            getSelectedInstallerPackage()
        }
    }

    private fun getForcedComponentForPackage(packageName: String): ComponentName? {
        val forced = PrefsProvider.getStringSet(PrefsProvider.KEY_FORCED_INSTALLER_COMPONENTS)
        val entry = forced.firstOrNull { it.startsWith("$packageName/") } ?: return null
        val className = entry.substringAfter('/', "")
        if (className.isBlank()) return null
        return ComponentName(packageName, className)
    }

    private const val ACTION_INSTALL_PACKAGE = "android.intent.action.INSTALL_PACKAGE"
    private const val ACTION_UNINSTALL_PACKAGE = Intent.ACTION_UNINSTALL_PACKAGE
    private const val ACTION_DELETE = Intent.ACTION_DELETE

    /** Selected installer/uninstaller package this Intent would currently be redirected to. */
    fun selectedTargetPackageFor(intent: Intent): String? = getTargetPackageForIntent(intent)

    /** True when the Intent explicitly targets the given package via component or package name. */
    fun isIntentTargetingPackage(intent: Intent, targetPackage: String?): Boolean {
        if (targetPackage.isNullOrBlank()) return false
        return intent.component?.packageName == targetPackage || intent.`package` == targetPackage
    }

    /**
     * True when this is a supported install/uninstall Intent already targeting the selected
     * installer/uninstaller package and that package is installed.
     */
    fun isSelectedInstallerRequest(intent: Intent, targetPackage: String?): Boolean {
        if (targetPackage.isNullOrBlank()) return false
        val expected = getTargetPackageForIntent(intent) ?: return false
        if (expected != targetPackage) return false
        if (!ComponentResolver.isPackageInstalled(expected)) return false
        return isIntentTargetingPackage(intent, expected)
    }

    fun redirect(intent: Intent, tag: String = TAG, forResult: Boolean = false) {
        try {
            applyRedirection(intent, forResult)
            logRedirection(intent, tag)
        } catch (e: Exception) {
            XposedLog.e(tag, "Redirect intent error: ${e.message}", e)
        }
    }

    private fun applyRedirection(intent: Intent, forResult: Boolean) {
        val isUninstall = intent.action == ACTION_DELETE || intent.action == ACTION_UNINSTALL_PACKAGE
        val targetPackage = getTargetPackageForIntent(intent)
        if (!targetPackage.isNullOrBlank() && !ComponentResolver.isPackageInstalled(targetPackage)) {
            XposedLog.w(TAG, "Selected target package $targetPackage is not installed; skipping redirect.")
            return
        }
        // Normalize before resolving candidates: INSTALL_PACKAGE is converted to VIEW.
        normalizeAction(intent)

        if (!targetPackage.isNullOrBlank()) {
            if (isUninstall) {
                intent.component = null
                intent.setPackage(targetPackage)
            } else {
                val forcedComponent = getForcedComponentForPackage(targetPackage)
                if (forcedComponent != null) {
                    intent.component = forcedComponent
                    intent.`package` = null
                } else {
                    // OEM resolvers (notably HarmonyOS/EMUI HwResolverActivity) may ignore package
                    // and steal install intents. Use an explicit component when the resolver is
                    // known to hijack the intent.
                    intent.component = null
                    intent.setPackage(targetPackage)
                    val explicitComponent = ComponentResolver.resolveExplicitComponent(intent, targetPackage)
                    if (explicitComponent != null) {
                        intent.component = explicitComponent
                        intent.`package` = null
                        XposedLog.i(TAG, "Using explicit component to bypass resolver hijack: $explicitComponent")
                    }
                }
            }
            // NEW_TASK/CLEAR_TOP make startActivityForResult return RESULT_CANCELED instead of
            // delivering the target Activity's result. Only add task flags for plain starts.
            if (forResult) {
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } else {
                intent.addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        } else if (isUninstall) {
            intent.component = null
            intent.`package` = null
        }
    }

    private fun normalizeAction(intent: Intent) {
        when {
            intent.action == ACTION_INSTALL_PACKAGE -> intent.action = Intent.ACTION_VIEW
            intent.action == ACTION_DELETE || intent.action == ACTION_UNINSTALL_PACKAGE -> {
                XposedLog.i(TAG, "Intercept uninstall intent, redirecting to specified installer")
            }

            intent.action.isNullOrEmpty() -> intent.action = Intent.ACTION_VIEW
        }
    }

    private fun logRedirection(current: Intent, tag: String) {
        XposedLog.i(tag, "Intent redirection:")
        XposedLog.i(tag, "- Target package: ${current.`package` ?: "<system default>"}")
        XposedLog.i(tag, "- Target component: ${current.component ?: "<none>"}")
        XposedLog.i(tag, "- Intent action: ${current.action}")
        if (current.action == ACTION_DELETE || current.action == ACTION_UNINSTALL_PACKAGE) {
            XposedLog.i(tag, "- Intercept uninstall intent, redirecting to specified installer")
        }
    }
}
