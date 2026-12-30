// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
package com.rosan.installer.ui.activity

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rosan.installer.R
import com.rosan.installer.domain.settings.provider.ThemeStateProvider
import com.rosan.installer.ui.theme.InstallerTheme
import kotlinx.coroutines.delay
import org.koin.compose.koinInject

/**
 * Covers the startup window (Ready/resolving/analysing/preparing) with a small cancellable dialog
 * after a short delay, so the Activity never stays transparent while blocking touches.
 */
@Composable
fun InstallerStartupLoadingOverlay(
    timedOut: Boolean,
    onCancel: () -> Unit,
    themeStateProvider: ThemeStateProvider = koinInject(),
) {
    val uiState by themeStateProvider.themeStateFlow.collectAsStateWithLifecycle()
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(500)
        visible = true
    }
    if (!uiState.isLoaded || !visible) return

    InstallerTheme(
        uiFamily = uiState.uiFamily,
        miuixOptions = uiState.miuixOptions.copy(useOs4 = false),
        themeMode = uiState.themeMode,
        paletteStyle = uiState.paletteStyle,
        colorSpec = uiState.colorSpec,
        useDynamicColor = uiState.useDynamicColor,
        seedColor = Color(uiState.seedColor),
    ) {
        val colorScheme = InstallerTheme.colorScheme
        Dialog(
            onDismissRequest = onCancel,
            properties = DialogProperties(
                dismissOnBackPress = true,
                dismissOnClickOutside = true,
            ),
        ) {
            Column(
                modifier = Modifier
                    .widthIn(min = 240.dp, max = 320.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 24.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(40.dp),
                    color = colorScheme.primary,
                    trackColor = colorScheme.surfaceContainerHighest,
                    strokeWidth = 4.dp,
                )
                Spacer(Modifier.height(16.dp))
                BasicText(
                    text = stringResource(
                        if (timedOut) R.string.installer_startup_timeout
                        else R.string.installer_startup_loading,
                    ),
                    style = TextStyle(
                        color = colorScheme.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                    ),
                )
                Spacer(Modifier.height(18.dp))
                BasicText(
                    text = stringResource(if (timedOut) R.string.close else R.string.cancel),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(colorScheme.primaryContainer)
                        .clickable(onClick = onCancel)
                        .padding(horizontal = 22.dp, vertical = 9.dp),
                    style = TextStyle(
                        color = colorScheme.onPrimaryContainer,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                )
            }
        }
    }
}
