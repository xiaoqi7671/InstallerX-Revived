// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
// Derived from InxLocker (https://github.com/Chimioo/InxLocker), GPL-3.0
package com.rosan.installer.xposed.ui.widget

import android.graphics.drawable.Drawable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.vector.ImageVector

@Immutable
data class SettingsItem(
    val icon: ImageVector? = null,
    val drawableIcon: Drawable? = null,
    val title: String,
    val subtitle: String = "",
    val onClick: () -> Unit,
)
