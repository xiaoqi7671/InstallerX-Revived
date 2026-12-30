// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
// Derived from InxLocker (https://github.com/Chimioo/InxLocker), GPL-3.0
package com.rosan.installer.xposed.util

import android.content.ComponentName
import android.content.Intent

data class IntentSnapshot(
    val action: String?,
    val component: ComponentName?,
    val packageName: String?,
) {
    companion object {
        fun capture(intent: Intent) = IntentSnapshot(
            action = intent.action,
            component = intent.component,
            packageName = intent.`package`,
        )
    }
}
