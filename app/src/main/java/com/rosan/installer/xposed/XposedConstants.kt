// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
package com.rosan.installer.xposed

object XposedConstants {
    /**
     * LSPosed remote preference group shared by the hook process and the app process.
     * Kept compatible with the standalone InxLocker module so existing configurations can be reused.
     */
    const val PREFS_GROUP = "selected_installer_package"

    const val LOG_TAG = "InstallerXXposed"
}
