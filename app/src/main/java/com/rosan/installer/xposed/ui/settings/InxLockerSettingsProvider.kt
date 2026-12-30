// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
package com.rosan.installer.xposed.ui.settings

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import com.rosan.installer.R
import com.rosan.installer.xposed.feature.inxlocker.InxLockerFeature

object InxLockerSettingsProvider : XposedSettingsProvider {
    override val id: String = InxLockerFeature.FEATURE_ID

    @StringRes
    override val titleRes: Int = R.string.inxlocker_installer_settings_title

    @StringRes
    override val descriptionRes: Int = R.string.inxlocker_installer_settings_desc

    @Composable
    override fun Content() {
        InxLockerSettingsContent()
    }

    @Composable
    override fun MiuixContent() {
        InxLockerMiuixSettingsContent()
    }
}
