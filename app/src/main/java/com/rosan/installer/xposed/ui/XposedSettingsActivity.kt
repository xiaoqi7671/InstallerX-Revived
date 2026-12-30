// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
package com.rosan.installer.xposed.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rosan.installer.R
import com.rosan.installer.domain.settings.model.preferences.theme.UiFamily
import com.rosan.installer.domain.settings.provider.ThemeStateProvider
import com.rosan.installer.ui.md3.theme.Material3InstallerTheme
import com.rosan.installer.ui.theme.InstallerSettingsTheme
import com.rosan.installer.ui.theme.InstallerTheme
import com.rosan.installer.xposed.prefs.PrefsProvider
import com.rosan.installer.xposed.ui.settings.XposedSettingsProvider
import com.rosan.installer.xposed.ui.settings.XposedSettingsRegistry
import com.rosan.installer.xposed.ui.widget.SettingsGroup
import com.rosan.installer.xposed.ui.widget.SettingsItem
import com.rosan.installer.xposed.ui.widget.StableSettingsList
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Module settings entry for the bundled Xposed features.
 * Declared with the Xposed MODULE_SETTINGS category so LSPosed can open it from its module list.
 */
class XposedSettingsActivity : ComponentActivity(), KoinComponent {
    private val themeStateProvider by inject<ThemeStateProvider>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val uiState by themeStateProvider.themeStateFlow.collectAsStateWithLifecycle()
            if (!uiState.isLoaded) return@setContent
            InstallerSettingsTheme(uiState) { _, pageTheme ->
                pageTheme {
                    if (uiState.uiFamily == UiFamily.MIUIX) {
                        XposedMiuixSettingsHost(
                            enableBlur = uiState.useBlur,
                            onBack = { finish() },
                        )
                    } else {
                        Material3InstallerTheme(colorScheme = InstallerTheme.colorScheme) {
                            XposedSettingsHost()
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun XposedSettingsHost() {
    val providers = remember { XposedSettingsRegistry.all() }
    var selectedId by rememberSaveable {
        mutableStateOf(if (providers.size == 1) providers.single().id else null)
    }
    val selectedProvider = providers.firstOrNull { it.id == selectedId }
    val showHub = providers.size > 1 && selectedProvider == null
    val activity = LocalContext.current as? ComponentActivity

    BackHandler(enabled = !showHub && providers.size > 1) {
        selectedId = null
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = selectedProvider?.let { stringResource(it.titleRes) }
                            ?: stringResource(R.string.inxlocker_xposed_settings_title),
                    )
                },
                navigationIcon = {
                    IconButton(onClick = {
                        if (!showHub && providers.size > 1) {
                            selectedId = null
                        } else {
                            activity?.finish()
                        }
                    }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.inxlocker_close),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        if (showHub) {
            XposedSettingsHub(
                providers = providers,
                contentPadding = innerPadding,
                onProviderClick = { selectedId = it.id },
            )
        } else if (selectedProvider != null) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item { ModuleStatusCard() }
                item { selectedProvider.Content() }
            }
        }
    }
}

@Composable
private fun XposedSettingsHub(
    providers: List<XposedSettingsProvider>,
    contentPadding: PaddingValues,
    onProviderClick: (XposedSettingsProvider) -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item { ModuleStatusCard() }
        item {
            Text(
                text = stringResource(R.string.inxlocker_xposed_hub_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item {
            SettingsGroup(
                title = stringResource(R.string.inxlocker_xposed_settings_title),
                items = StableSettingsList(
                    providers.map { provider ->
                        SettingsItem(
                            title = stringResource(provider.titleRes),
                            subtitle = stringResource(provider.descriptionRes),
                            onClick = { onProviderClick(provider) },
                        )
                    },
                ),
            )
        }
    }
}

@Composable
private fun ModuleStatusCard() {
    val revision = rememberXposedPrefsRevision()
    val isActive = remember(revision) { PrefsProvider.isModuleActive() }
    val containerColor = if (isActive) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
    } else {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f)
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = if (isActive) Icons.Default.Info else Icons.Default.Warning,
                contentDescription = null,
                tint = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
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
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = stringResource(
                        if (isActive) {
                            R.string.inxlocker_module_status_active_desc
                        } else {
                            R.string.inxlocker_module_status_inactive_desc
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
