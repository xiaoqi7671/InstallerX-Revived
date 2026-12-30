// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package com.rosan.installer.domain.session.repository

import android.content.Intent
import com.rosan.installer.domain.session.model.ForegroundRequest
import kotlinx.coroutines.flow.StateFlow

interface InstallerSessionManager {
    fun getOrCreate(id: String?): InstallerSessionRepository

    /** Unified foreground queue containing both install and uninstall requests. */
    val foregroundRequests: StateFlow<List<ForegroundRequest>>

    val activeForegroundRequestId: StateFlow<String?>

    fun addForegroundRequest(request: ForegroundRequest)

    fun getForegroundRequest(id: String): ForegroundRequest?

    fun updateForegroundRequest(id: String, update: (ForegroundRequest) -> ForegroundRequest)

    fun removeForegroundRequest(id: String): ForegroundRequest?

    fun setActiveForegroundRequest(id: String?)

    fun enqueueForegroundConfirmation(intent: Intent, callerUid: Int)

    fun takeNextForegroundConfirmation(): Pair<Intent, Int>?
}
