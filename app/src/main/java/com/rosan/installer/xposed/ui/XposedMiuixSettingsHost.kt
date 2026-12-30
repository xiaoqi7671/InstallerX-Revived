// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
package com.rosan.installer.xposed.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.rosan.installer.R
import com.rosan.installer.ui.family.miuix.widgets.InstallerMiuixBackButton
import com.rosan.installer.ui.family.miuix.widgets.InstallerMiuixTopAppBar
import com.rosan.installer.ui.family.miuix.widgets.installerMiuixTopBarScroll
import com.rosan.installer.ui.miuix.theme.rememberMiuixBlurBackdrop
import com.rosan.installer.ui.miuix.widgets.InstallerMiuixBackdropSurface
import com.rosan.installer.ui.miuix.widgets.rememberMiuixPageContentInsets
import com.rosan.installer.ui.theme.InstallerTheme
import com.rosan.installer.xposed.prefs.PrefsProvider
import com.rosan.installer.xposed.ui.settings.XposedSettingsProvider
import com.rosan.installer.xposed.ui.settings.XposedSettingsRegistry
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * Native Miuix presentation of the bundled Xposed module settings.
 * Mirrors the Material3 host: module status card, optional multi-module hub and provider content.
 */
@Composable
internal fun XposedMiuixSettingsHost(
    enableBlur: Boolean,
    onBack: () -> Unit,
) {
    val providers = remember { XposedSettingsRegistry.all() }
    var selectedId by rememberSaveable {
        mutableStateOf(if (providers.size == 1) providers.single().id else null)
    }
    val selectedProvider = providers.firstOrNull { it.id == selectedId }
    val showHub = providers.size > 1 && selectedProvider == null

    BackHandler(enabled = !showHub && providers.size > 1) {
        selectedId = null
    }

    val title = selectedProvider?.let { stringResource(it.titleRes) }
        ?: stringResource(R.string.inxlocker_xposed_settings_title)
    val scrollBehavior = MiuixScrollBehavior()
    val listState = rememberLazyListState()
    val isContentScrolled by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0
        }
    }
    val backdrop = rememberMiuixBlurBackdrop(enableBlur = enableBlur)
    val layoutDirection = LocalLayoutDirection.current

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = rememberMiuixPageContentInsets(),
        topBar = {
            InstallerMiuixTopAppBar(
                title = title,
                isContentScrolled = isContentScrolled,
                useOs4 = InstallerTheme.useMiuixOs4,
                backdrop = backdrop,
                scrollBehavior = scrollBehavior,
                navigationIcon = {
                    InstallerMiuixBackButton(
                        onClick = {
                            if (!showHub && providers.size > 1) {
                                selectedId = null
                            } else {
                                onBack()
                            }
                        },
                    )
                },
            )
        },
    ) { innerPadding ->
        InstallerMiuixBackdropSurface(
            backdrop = backdrop,
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .scrollEndHaptic()
                    .installerMiuixTopBarScroll(scrollBehavior),
                contentPadding = PaddingValues(
                    start = innerPadding.calculateStartPadding(layoutDirection),
                    top = innerPadding.calculateTopPadding() + 12.dp,
                    end = innerPadding.calculateEndPadding(layoutDirection),
                    bottom = innerPadding.calculateBottomPadding() + 24.dp,
                ),
                overscrollEffect = null,
            ) {
                item { MiuixModuleStatusCard() }
                if (showHub) {
                    item { Spacer(modifier = Modifier.height(12.dp)) }
                    item {
                        Text(
                            text = stringResource(R.string.inxlocker_xposed_hub_desc),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        )
                    }
                    item { Spacer(modifier = Modifier.height(4.dp)) }
                    item {
                        SmallTitle(text = stringResource(R.string.inxlocker_xposed_settings_title))
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp)
                                .padding(bottom = 12.dp),
                        ) {
                            Column {
                                providers.forEach { provider ->
                                    BasicComponent(
                                        title = stringResource(provider.titleRes),
                                        summary = stringResource(provider.descriptionRes),
                                        onClick = { selectedId = provider.id },
                                    )
                                }
                            }
                        }
                    }
                } else if (selectedProvider != null) {
                    item { Spacer(modifier = Modifier.height(12.dp)) }
                    item { selectedProvider.MiuixContent() }
                }
            }
        }
    }
}

@Composable
private fun MiuixModuleStatusCard() {
    val revision = rememberXposedPrefsRevision()
    val isActive = remember(revision) { PrefsProvider.isModuleActive() }
    val containerColor = if (isActive) {
        MiuixTheme.colorScheme.secondaryContainer
    } else {
        MiuixTheme.colorScheme.errorContainer
    }
    val accentColor = if (isActive) {
        MiuixTheme.colorScheme.primary
    } else {
        MiuixTheme.colorScheme.error
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        colors = CardDefaults.defaultColors(color = containerColor),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = if (isActive) Icons.Default.Info else Icons.Default.Warning,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(28.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(
                        if (isActive) {
                            R.string.inxlocker_module_status_active
                        } else {
                            R.string.inxlocker_module_status_inactive
                        },
                    ),
                    style = MiuixTheme.textStyles.title4,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(
                        if (isActive) {
                            R.string.inxlocker_module_status_active_desc
                        } else {
                            R.string.inxlocker_module_status_inactive_desc
                        },
                    ),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}
