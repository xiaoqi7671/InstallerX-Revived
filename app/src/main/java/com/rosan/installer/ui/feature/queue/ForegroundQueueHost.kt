// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
package com.rosan.installer.ui.feature.queue

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import com.rosan.installer.domain.session.model.ForegroundRequest
import com.rosan.installer.domain.session.model.ForegroundRequestType

@Immutable
data class ForegroundQueueUiState(
    val requests: List<ForegroundRequest> = emptyList(),
    val activeRequestId: String? = null,
    val batchRunning: Boolean = false,
)

class ForegroundQueueUiActions(
    val onSelectRequest: (String) -> Unit = {},
    val onBatchExecute: (ForegroundRequestType, Set<String>) -> Unit = { _, _ -> },
)

@Immutable
data class ForegroundQueueHost(
    val state: ForegroundQueueUiState,
    val actions: ForegroundQueueUiActions,
)

val LocalForegroundQueue = staticCompositionLocalOf<ForegroundQueueHost?> { null }
