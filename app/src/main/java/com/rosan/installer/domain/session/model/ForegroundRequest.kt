// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
package com.rosan.installer.domain.session.model

import android.content.Intent
import android.graphics.Bitmap
import android.os.Process
import java.util.UUID

enum class ForegroundRequestType {
    INSTALL,
    UNINSTALL,
    CONFIRMATION,
}

/**
 * A foreground install/uninstall/confirmation request.
 *
 * The queue lives in the session manager so requests arriving while a dialog is already showing
 * are kept in order and can be switched between, instead of being dropped by singleInstance.
 */
data class ForegroundRequest(
    val id: String = UUID.randomUUID().toString(),
    val type: ForegroundRequestType,
    val intent: Intent,
    val callerUid: Int = Process.INVALID_UID,
    val packageName: String? = null,
    val label: String,
    val detail: String? = null,
    val icon: Bitmap? = null,
    val sessionId: String? = null,
    val started: Boolean = false,
    val returnInstallResultRequested: Boolean = false,
)
