// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
package com.rosan.installer.xposed.core

import com.rosan.installer.xposed.feature.inxlocker.InxLockerFeature

/**
 * Registration point for bundled Xposed features.
 *
 * To add another module later, implement [XposedFeature] and register its factory in the [init]
 * block below. For its settings screen, register a matching provider in the app-side
 * `com.rosan.installer.xposed.ui.settings.XposedSettingsRegistry`.
 */
object XposedFeatureRegistry {
    private val factories = mutableListOf<() -> XposedFeature>()

    init {
        register { InxLockerFeature() }
    }

    @Synchronized
    fun register(factory: () -> XposedFeature) {
        factories += factory
    }

    fun createAll(): List<XposedFeature> = factories.mapNotNull { factory ->
        runCatching { factory() }
            .onFailure { XposedLog.e("XposedFeatureRegistry", "Failed to create Xposed feature", it) }
            .getOrNull()
    }
}
