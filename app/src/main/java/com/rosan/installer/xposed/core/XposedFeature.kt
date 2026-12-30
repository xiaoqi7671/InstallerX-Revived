// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
package com.rosan.installer.xposed.core

import android.content.SharedPreferences
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method

/**
 * One independently toggleable Xposed feature bundled into the InstallerX module.
 *
 * Features only describe which framework methods they want to hook. The host owns hook IDs,
 * hot-reload reconciliation and preference lifecycle, so adding a new feature does not require
 * touching hook lifecycle code.
 */
interface XposedFeature {
    /** Stable unique ID. Also used as the prefix of every hook ID created by this feature. */
    val id: String

    fun onModuleLoaded(context: XposedFeatureContext) = Unit

    /**
     * Returns hooks that must be installed in system_server.
     * Called on startup and again on hot reload to produce the new hook set.
     */
    fun collectSystemServerHooks(
        context: XposedFeatureContext,
        classLoader: ClassLoader,
    ): List<XposedHookSpec> = emptyList()

    /**
     * Returns hooks that must be installed in a scoped application process.
     * Called on first package ready and again on hot reload for app processes.
     */
    fun collectAppProcessHooks(
        context: XposedFeatureContext,
        classLoader: ClassLoader,
    ): List<XposedHookSpec> = emptyList()

    /** Called before remote preferences are released during hot reload. */
    fun onHotReloading(context: XposedFeatureContext) = Unit
}

data class XposedHookSpec(
    val id: String,
    val method: Method,
    val hooker: XposedInterface.Hooker,
)

class XposedFeatureContext(
    val xposed: XposedInterface,
    val prefs: SharedPreferences,
    val moduleClassLoader: ClassLoader,
)

/** Builds a feature-scoped hook ID so hooks from different features never collide. */
fun XposedFeature.hookId(localId: String): String = "$id/$localId"
