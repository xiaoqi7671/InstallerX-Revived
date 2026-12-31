// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
package com.rosan.installer.xposed.feature.inxlocker

import android.content.Intent
import android.content.pm.ActivityInfo
import com.rosan.installer.xposed.prefs.PrefsProvider
import com.rosan.installer.xposed.util.ComponentResolver
import com.rosan.installer.xposed.util.IntentAnalyzer
import com.rosan.installer.xposed.util.IntentRedirector

/**
 * Narrow OEM jump-confirmation bypass for InxLocker.
 *
 * MIUI/HyperOS and ColorOS normally show an "allow A to open B" dialog when an app starts another
 * app. We only suppress that dialog for an install/uninstall request that has been redirected to
 * the selected installer/uninstaller. Everything else falls through to the original framework
 * behavior. All checks fail closed.
 */
object OemJumpConfirmBypass {
    private const val ACTION_CONFIRM_INSTALL = "android.content.pm.action.CONFIRM_INSTALL"
    private const val ACTION_CONFIRM_PERMISSIONS = "android.content.pm.action.CONFIRM_PERMISSIONS"

    private val pendingTarget = ThreadLocal<String?>()

    private fun isInterceptionEnabledFor(intent: Intent): Boolean = when (intent.action) {
        Intent.ACTION_DELETE,
        Intent.ACTION_UNINSTALL_PACKAGE,
        -> PrefsProvider.getBoolean(PrefsProvider.KEY_INTERCEPT_UNINSTALL, false)

        ACTION_CONFIRM_INSTALL,
        ACTION_CONFIRM_PERMISSIONS,
        -> PrefsProvider.getBoolean(PrefsProvider.KEY_INTERCEPT_SESSION_INSTALL, false)

        else -> true
    }

    fun beginRequestScope() {
        pendingTarget.remove()
    }

    fun endRequestScope() {
        pendingTarget.remove()
    }

    fun isEnabled(): Boolean =
        PrefsProvider.getBoolean(PrefsProvider.KEY_BYPASS_OEM_JUMP_CONFIRM, false)

    /**
     * Records the selected target package for the current ActivityStarter request when (and only
     * when) the Intent is a recognized install/uninstall request already targeting that package.
     * Called after redirection and again before proceeding through the launch chain so the OEM
     * confirmation hooks running inside that chain can tell this is our request.
     */
    fun markIfInstallerRequest(intent: Intent?) {
        if (intent == null) return
        if (!IntentAnalyzer.isInstallOrUninstallRequest(intent)) return
        if (!isInterceptionEnabledFor(intent)) return
        val targetPackage = IntentRedirector.selectedTargetPackageFor(intent) ?: return
        if (targetPackage.isBlank()) return
        if (!ComponentResolver.isPackageInstalled(targetPackage)) return
        if (!IntentRedirector.isIntentTargetingPackage(intent, targetPackage)) return
        pendingTarget.set(targetPackage)
    }

    /** MIUI/HyperOS hook: args target package must match the pending redirected installer target. */
    fun shouldBypassMiui(intent: Intent?, targetPackage: String?): Boolean {
        if (!isEnabled()) return false
        val pending = pendingTarget.get() ?: return false
        if (targetPackage.isNullOrBlank() || targetPackage != pending) return false
        if (intent != null) {
            if (!IntentAnalyzer.isInstallOrUninstallRequest(intent)) return false
            if (!isInterceptionEnabledFor(intent)) return false
            if (!IntentRedirector.isSelectedInstallerRequest(intent, targetPackage)) return false
        }
        return true
    }

    /**
     * ColorOS hook: we have the actual Intent and resolved ActivityInfo target. Require the
     * request to be install/uninstall and target the selected installer; if the request is inside
     * our tracked ActivityStarter launch, the pending target must match as well.
     */
    fun shouldBypassColorOs(intent: Intent?, targetPackage: String?): Boolean {
        if (!isEnabled()) return false
        if (intent == null || targetPackage.isNullOrBlank()) return false
        val pending = pendingTarget.get()
        if (pending != null && pending != targetPackage) return false
        if (!IntentAnalyzer.isInstallOrUninstallRequest(intent)) return false
        if (!isInterceptionEnabledFor(intent)) return false
        return IntentRedirector.isSelectedInstallerRequest(intent, targetPackage)
    }

    /**
     * Extract the target package from MIUI/HyperOS checkAllowStartActivity arguments.
     * Known signatures are (source: String, target: String[, ...]); some builds may pass an
     * Intent or ActivityInfo instead, so prefer those when present.
     */
    fun extractMiuiTargetPackage(args: Array<Any?>): String? {
        args.firstNotNullOfOrNull { arg ->
            when (arg) {
                is Intent -> arg.component?.packageName?.takeIf { it.isNotBlank() }
                    ?: arg.`package`?.takeIf { it.isNotBlank() }
                is ActivityInfo -> arg.packageName?.takeIf { it.isNotBlank() }
                else -> null
            }
        }?.let { return it }

        val stringArgs = args.filterIsInstance<String>().filter { it.isNotBlank() }
        if (stringArgs.size >= 2) return stringArgs[1]
        return null
    }
}
