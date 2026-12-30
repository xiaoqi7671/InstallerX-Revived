// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
package com.rosan.installer.xposed.ui.settings

import androidx.compose.runtime.Composable

/**
 * One settings section shown in the Xposed module hub.
 *
 * Register a provider in [XposedSettingsRegistry] when adding a new bundled Xposed feature.
 * With a single provider its content is shown directly; with multiple providers the hub shows a
 * list first and opens the selected provider.
 */
interface XposedSettingsProvider {
    val id: String
    val titleRes: Int
    val descriptionRes: Int

    /** Material3 presentation used by the default UI family. */
    @Composable
    fun Content()

    /** Native Miuix presentation. Providers that do not override it fall back to [Content]. */
    @Composable
    fun MiuixContent() {
        Content()
    }
}

object XposedSettingsRegistry {
    private val providers = mutableListOf<XposedSettingsProvider>()

    init {
        register(InxLockerSettingsProvider)
    }

    @Synchronized
    fun register(provider: XposedSettingsProvider) {
        if (providers.none { it.id == provider.id }) {
            providers += provider
        }
    }

    fun all(): List<XposedSettingsProvider> = providers.toList()
}
