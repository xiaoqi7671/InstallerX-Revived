// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
// Derived from InxLocker (https://github.com/Chimioo/InxLocker), GPL-3.0
@file:Suppress("DEPRECATION")

package com.rosan.installer.xposed.util

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import com.rosan.installer.xposed.core.XposedLog
import java.util.concurrent.ConcurrentHashMap

/**
 * Some OEM ROMs (known: HarmonyOS / EMUI) send install intents to their own resolver
 * (com.huawei.android.internal.app.HwResolverActivity) even when the package is set.
 *
 * Resolve the target package's real installer activity first and only emit an explicit component
 * when the system default resolution is being hijacked by that OEM resolver.
 */
internal object ComponentResolver {
    private const val TAG = "ComponentResolver"
    private const val CACHE_TTL_MS = 60_000L
    private const val CACHE_MAX_SIZE = 128

    private const val MATCH_FLAGS = PackageManager.MATCH_ALL or PackageManager.MATCH_DEFAULT_ONLY
    private const val CONFIDENT_SCORE = 50

    private val negativeHints = listOf(
        "scanner", "viewer", "explorer", "details", "manifest", "share",
        "settings", "about", "help", "shortcut", "editor", "picker",
    )

    private data class CacheEntry(val component: ComponentName?, val timestamp: Long)

    private val cache = ConcurrentHashMap<String, CacheEntry>()

    @Volatile
    private var packageManager: PackageManager? = null

    @Volatile
    private var packageManagerLoaded = false

    fun isPackageInstalled(packageName: String): Boolean {
        val pm = obtainPackageManager() ?: return true
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
            true
        }.getOrDefault(false)
    }

    fun resolveExplicitComponent(intent: Intent, targetPackage: String): ComponentName? {
        val pm = obtainPackageManager() ?: return null
        val key = cacheKey(intent, targetPackage)

        cache[key]?.let { entry ->
            if (SystemClock.elapsedRealtime() - entry.timestamp < CACHE_TTL_MS) {
                entry.component?.let {
                    XposedLog.i(TAG, "Resolved $targetPackage -> $it (cached)")
                }
                return entry.component
            }
            cache.remove(key)
        }

        val component = try {
            doResolve(pm, intent, targetPackage)
        } catch (t: Throwable) {
            XposedLog.w(TAG, "Resolve component for $targetPackage failed: ${t.message}")
            null
        }

        if (cache.size >= CACHE_MAX_SIZE) cache.clear()
        cache[key] = CacheEntry(component, SystemClock.elapsedRealtime())
        return component
    }

    fun invalidate() {
        cache.clear()
    }

    private fun doResolve(pm: PackageManager, intent: Intent, targetPackage: String): ComponentName? {
        val probe = Intent(intent).apply {
            component = null
            `package` = targetPackage
            flags = flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        val resolved = runCatching { pm.resolveActivity(probe, MATCH_FLAGS) }.getOrNull()
        val resolvedPackage = resolved?.activityInfo?.packageName
        if (resolved == null || resolvedPackage == targetPackage) {
            return null
        }
        if (!isHijackingResolver(resolved)) {
            XposedLog.i(
                TAG,
                "System resolved action=${probe.action} type=${probe.type} to $resolvedPackage/${resolved.activityInfo?.name}, keep package-only behavior",
            )
            return null
        }

        XposedLog.i(
            TAG,
            "System resolved action=${probe.action} type=${probe.type} to ${resolved.activityInfo?.let { "${it.packageName}/${it.name}" }}, " +
                "falling back to explicit component for $targetPackage",
        )

        val candidates = runCatching { pm.queryIntentActivities(probe, MATCH_FLAGS) }
            .getOrNull()
            .orEmpty()
            .filter { info ->
                info.activityInfo != null &&
                    info.activityInfo.packageName == targetPackage &&
                    info.activityInfo.exported
            }

        if (candidates.isEmpty()) {
            XposedLog.i(TAG, "No exported activity in $targetPackage for action=${probe.action} type=${probe.type}")
            return null
        }

        val best = candidates.sortedWith(
            compareByDescending<android.content.pm.ResolveInfo> { score(it.activityInfo.name) }
                .thenByDescending { it.priority }
                .thenBy { it.activityInfo.name },
        ).first()
        val bestScore = score(best.activityInfo.name)
        if (bestScore < CONFIDENT_SCORE && candidates.size > 1) {
            XposedLog.i(
                TAG,
                "No confident install activity in $targetPackage (best=${best.activityInfo.name}, score=$bestScore)",
            )
            return null
        }

        XposedLog.i(
            TAG,
            "Pick ${best.activityInfo.packageName}/${best.activityInfo.name} (score=$bestScore) from ${candidates.size} candidate(s)",
        )

        return ComponentName(best.activityInfo.packageName, best.activityInfo.name)
    }

    private fun isHijackingResolver(info: android.content.pm.ResolveInfo): Boolean {
        val className = info.activityInfo?.name.orEmpty()
        return className.contains("HwResolverActivity", ignoreCase = true)
    }

    private fun score(className: String): Int {
        val simple = className.substringAfterLast('.').lowercase()
        var score = 0
        if (simple.contains("packageinstaller")) score += 100
        if (simple.contains("install")) score += 50
        if (simple.contains("intercept")) score += 20
        if (negativeHints.any { simple.contains(it) }) score -= 100
        return score
    }

    private fun cacheKey(intent: Intent, targetPackage: String): String {
        val categories = intent.categories?.sorted()?.joinToString(",").orEmpty()
        return listOf(
            targetPackage,
            intent.action.orEmpty(),
            intent.type.orEmpty(),
            intent.data?.scheme.orEmpty(),
            categories,
        ).joinToString("|")
    }

    @SuppressLint("PrivateApi")
    private fun obtainPackageManager(): PackageManager? {
        packageManager?.let { return it }
        if (packageManagerLoaded) return packageManager
        packageManagerLoaded = true

        val pm = runCatching {
            val activityThreadClass = Class.forName("android.app.ActivityThread")
            val current = activityThreadClass.getMethod("currentActivityThread").invoke(null)
                ?: return@runCatching null
            val context = activityThreadClass.getMethod("getSystemContext").invoke(current) as? Context
                ?: return@runCatching null
            context.packageManager
        }.getOrNull()

        if (pm != null) {
            XposedLog.i(TAG, "PackageManager ready: $pm")
            packageManager = pm
        } else {
            XposedLog.w(TAG, "PackageManager unavailable, redirect will keep package-only behavior")
        }
        return pm
    }
}
