// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
package com.rosan.installer.xposed.ui

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.rosan.installer.xposed.prefs.PrefsProvider

/**
 * Returns a revision counter that changes whenever [PrefsProvider] changes (local edit, remote
 * preference update, service bind/unbind). Read preference values keyed on this revision.
 */
@Composable
fun rememberXposedPrefsRevision(): Int {
    var revision by remember { mutableIntStateOf(0) }
    val handler = remember { Handler(Looper.getMainLooper()) }
    DisposableEffect(Unit) {
        val listener: () -> Unit = {
            handler.post {
                revision++
            }
        }
        PrefsProvider.addListener(listener)
        onDispose {
            PrefsProvider.removeListener(listener)
            handler.removeCallbacksAndMessages(null)
        }
    }
    return revision
}
