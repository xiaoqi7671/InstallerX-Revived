// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
// Derived from InxLocker (https://github.com/Chimioo/InxLocker), GPL-3.0
package com.rosan.installer.xposed.ui.settings

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.core.net.toUri
import com.rosan.installer.R
import com.rosan.installer.ui.miuix.widgets.MiuixNavigationItemWidget
import com.rosan.installer.ui.miuix.widgets.MiuixSwitchWidget
import com.rosan.installer.xposed.prefs.PrefsProvider
import com.rosan.installer.xposed.ui.rememberXposedPrefsRevision
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog

/**
 * Native Miuix presentation of InxLocker settings.
 * Keeps the same preference keys and behavior as [InxLockerSettingsContent].
 */
@Composable
fun InxLockerMiuixSettingsContent() {
    val context = LocalContext.current
    val revision = rememberXposedPrefsRevision()

    val installerList = remember { getApkInstallerApps(context) }
    val uninstallerList = remember { getUninstallerApps(context) }

    val selectedPackage = remember(revision) {
        PrefsProvider.getString(PrefsProvider.KEY_SELECTED_INSTALLER_PACKAGE)
            ?.takeIf { it.isNotBlank() }
    }
    val forcedComponents = remember(revision) {
        PrefsProvider.getStringSet(PrefsProvider.KEY_FORCED_INSTALLER_COMPONENTS)
    }
    val followUninstallWithInstaller = remember(revision) {
        PrefsProvider.getBoolean(PrefsProvider.KEY_FOLLOW_UNINSTALL_WITH_INSTALLER, true)
    }
    val selectedUninstallerPackage = remember(revision) {
        PrefsProvider.getString(PrefsProvider.KEY_SELECTED_UNINSTALLER_PACKAGE)
            ?.takeIf { it.isNotBlank() }
    }
    val debugLogEnabled = remember(revision) {
        PrefsProvider.getBoolean(PrefsProvider.KEY_ENABLE_DEBUG_LOG, false)
    }
    val interceptUninstallEnabled = remember(revision) {
        PrefsProvider.getBoolean(PrefsProvider.KEY_INTERCEPT_UNINSTALL, false)
    }
    val interceptSessionInstallEnabled = remember(revision) {
        PrefsProvider.getBoolean(PrefsProvider.KEY_INTERCEPT_SESSION_INSTALL, false)
    }
    val bypassColorOsAdbInterceptEnabled = remember(revision) {
        PrefsProvider.getBoolean(PrefsProvider.KEY_BYPASS_COLOROS_ADB_INTERCEPT, false)
    }
    val forceRedirectEnabled = remember(revision) {
        PrefsProvider.getBoolean(PrefsProvider.KEY_FORCE_REDIRECT, false)
    }
    val bypassOemJumpConfirmEnabled = remember(revision) {
        PrefsProvider.getBoolean(PrefsProvider.KEY_BYPASS_OEM_JUMP_CONFIRM, false)
    }
    val queueMultiSelectEnabled = remember(revision) {
        PrefsProvider.getBoolean(PrefsProvider.KEY_QUEUE_MULTI_SELECT, true)
    }

    var showInstallerDialog by remember { mutableStateOf(false) }
    var showUninstallerDialog by remember { mutableStateOf(false) }

    val selectedInstaller = installerList.find { it.packageName == selectedPackage }
    val selectedUninstaller = uninstallerList.find { it.packageName == selectedUninstallerPackage }

    Column(modifier = Modifier.fillMaxWidth()) {
        SmallTitle(text = stringResource(R.string.inxlocker_installer_settings_title))
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .padding(bottom = 12.dp),
        ) {
            MiuixNavigationItemWidget(
                title = selectedInstaller?.label
                    ?: stringResource(R.string.inxlocker_installer_system_default),
                description = selectedInstaller?.packageName
                    ?: stringResource(R.string.inxlocker_installer_system_default_desc),
                onClick = { showInstallerDialog = true },
            )
        }

        SmallTitle(text = stringResource(R.string.inxlocker_settings))
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .padding(bottom = 12.dp)
                .animateContentSize(),
        ) {
            Column {
                MiuixSwitchWidget(
                    title = stringResource(R.string.inxlocker_debug_log_title),
                    description = stringResource(R.string.inxlocker_debug_log_desc),
                    checked = debugLogEnabled,
                    onCheckedChange = { newState ->
                        PrefsProvider.putBoolean(PrefsProvider.KEY_ENABLE_DEBUG_LOG, newState)
                    },
                )

                MiuixSwitchWidget(
                    title = stringResource(R.string.inxlocker_intercept_uninstall_title),
                    description = stringResource(R.string.inxlocker_intercept_uninstall_desc),
                    checked = interceptUninstallEnabled,
                    onCheckedChange = { newState ->
                        PrefsProvider.putBoolean(PrefsProvider.KEY_INTERCEPT_UNINSTALL, newState)
                    },
                )

                AnimatedVisibility(
                    visible = interceptUninstallEnabled,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    Column {
                        MiuixSwitchWidget(
                            title = stringResource(R.string.inxlocker_uninstall_follow_installer_title),
                            description = stringResource(R.string.inxlocker_uninstall_follow_installer_desc),
                            checked = followUninstallWithInstaller,
                            onCheckedChange = { newState ->
                                PrefsProvider.putBoolean(
                                    PrefsProvider.KEY_FOLLOW_UNINSTALL_WITH_INSTALLER,
                                    newState,
                                )
                            },
                        )

                        AnimatedVisibility(
                            visible = !followUninstallWithInstaller,
                            enter = fadeIn() + expandVertically(),
                            exit = fadeOut() + shrinkVertically(),
                        ) {
                            MiuixNavigationItemWidget(
                                title = selectedUninstaller?.label
                                    ?: stringResource(R.string.inxlocker_uninstall_default_uninstaller_title),
                                description = selectedUninstaller?.packageName
                                    ?: stringResource(R.string.inxlocker_uninstall_default_uninstaller_subtitle_default),
                                onClick = { showUninstallerDialog = true },
                            )
                        }
                    }
                }
            }
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .padding(bottom = 12.dp)
                .animateContentSize(),
        ) {
            Column {
                MiuixSwitchWidget(
                    title = stringResource(R.string.inxlocker_intercept_session_install_title),
                    description = stringResource(R.string.inxlocker_intercept_session_install_desc),
                    checked = interceptSessionInstallEnabled,
                    onCheckedChange = { newState ->
                        PrefsProvider.putBoolean(
                            PrefsProvider.KEY_INTERCEPT_SESSION_INSTALL,
                            newState,
                        )
                    },
                )
            }
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .padding(bottom = 12.dp),
        ) {
            MiuixSwitchWidget(
                title = stringResource(R.string.inxlocker_bypass_coloros_adb_intercept_title),
                description = stringResource(R.string.inxlocker_bypass_coloros_adb_intercept_desc),
                checked = bypassColorOsAdbInterceptEnabled,
                onCheckedChange = { newState ->
                    PrefsProvider.putBoolean(
                        PrefsProvider.KEY_BYPASS_COLOROS_ADB_INTERCEPT,
                        newState,
                    )
                },
            )
        }

        SmallTitle(text = stringResource(R.string.inxlocker_experimental_title))
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .padding(bottom = 12.dp)
                .animateContentSize(),
        ) {
            Column {
                MiuixSwitchWidget(
                    title = stringResource(R.string.inxlocker_force_redirect_title),
                    description = stringResource(R.string.inxlocker_force_redirect_desc),
                    checked = forceRedirectEnabled,
                    onCheckedChange = { newState ->
                        PrefsProvider.putBoolean(PrefsProvider.KEY_FORCE_REDIRECT, newState)
                    },
                )

                MiuixSwitchWidget(
                    title = stringResource(R.string.inxlocker_bypass_oem_jump_confirm_title),
                    description = stringResource(R.string.inxlocker_bypass_oem_jump_confirm_desc),
                    checked = bypassOemJumpConfirmEnabled,
                    onCheckedChange = { newState ->
                        PrefsProvider.putBoolean(PrefsProvider.KEY_BYPASS_OEM_JUMP_CONFIRM, newState)
                    },
                )

                MiuixSwitchWidget(
                    title = stringResource(R.string.inxlocker_queue_multi_select_title),
                    description = stringResource(R.string.inxlocker_queue_multi_select_desc),
                    checked = queueMultiSelectEnabled,
                    onCheckedChange = { newState ->
                        PrefsProvider.putBoolean(PrefsProvider.KEY_QUEUE_MULTI_SELECT, newState)
                    },
                )
            }
        }

        SmallTitle(text = stringResource(R.string.inxlocker_instructions_title))
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .padding(bottom = 12.dp),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.inxlocker_instructions_content),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.defaultColors(
                        color = MiuixTheme.colorScheme.secondaryContainer,
                    ),
                ) {
                    BasicComponent(
                        title = stringResource(R.string.inxlocker_view_source_code),
                        summary = stringResource(R.string.inxlocker_source_code_desc),
                        onClick = {
                            val url = context.getString(R.string.inxlocker_github_url)
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
                            } catch (_: Exception) {
                            }
                        },
                    )
                }
            }
        }
    }

    if (showInstallerDialog) {
        MiuixInstallerSelectionDialog(
            installerList = installerList,
            selectedPackage = selectedPackage,
            forcedComponents = forcedComponents,
            onDismiss = { showInstallerDialog = false },
            onInstallerSelected = { packageName ->
                PrefsProvider.putString(PrefsProvider.KEY_SELECTED_INSTALLER_PACKAGE, packageName)
                showInstallerDialog = false
            },
            onClearSelection = {
                PrefsProvider.remove(PrefsProvider.KEY_SELECTED_INSTALLER_PACKAGE)
                showInstallerDialog = false
            },
            onToggleForceComponent = { packageName, className ->
                val key = "$packageName/$className"
                val newSet = forcedComponents.toMutableSet().apply {
                    if (!add(key)) remove(key)
                }.toSet()
                PrefsProvider.putStringSet(PrefsProvider.KEY_FORCED_INSTALLER_COMPONENTS, newSet)
            },
        )
    }

    if (showUninstallerDialog) {
        MiuixUninstallerSelectionDialog(
            uninstallerList = uninstallerList,
            selectedPackage = selectedUninstallerPackage,
            onDismiss = { showUninstallerDialog = false },
            onUninstallerSelected = { packageName ->
                PrefsProvider.putString(PrefsProvider.KEY_SELECTED_UNINSTALLER_PACKAGE, packageName)
                showUninstallerDialog = false
            },
            onClearSelection = {
                PrefsProvider.remove(PrefsProvider.KEY_SELECTED_UNINSTALLER_PACKAGE)
                showUninstallerDialog = false
            },
        )
    }
}

@Composable
private fun MiuixUninstallerSelectionDialog(
    uninstallerList: List<InstallerApp>,
    selectedPackage: String?,
    onDismiss: () -> Unit,
    onUninstallerSelected: (String) -> Unit,
    onClearSelection: () -> Unit,
) {
    WindowDialog(
        show = true,
        onDismissRequest = onDismiss,
        title = stringResource(R.string.inxlocker_uninstall_default_uninstaller_title),
        content = {
            Column(modifier = Modifier.fillMaxWidth()) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        MiuixInstallerItem(
                            icon = null,
                            label = stringResource(R.string.inxlocker_uninstall_default_uninstaller_system_label),
                            packageName = stringResource(R.string.inxlocker_uninstall_default_uninstaller_system_desc),
                            isSelected = selectedPackage == null,
                            isForced = false,
                            onClick = onClearSelection,
                        )
                    }
                    itemsIndexed(uninstallerList) { _, app ->
                        MiuixInstallerItem(
                            icon = app.icon,
                            label = app.label,
                            packageName = app.packageName,
                            isSelected = selectedPackage == app.packageName,
                            isForced = false,
                            onClick = { onUninstallerSelected(app.packageName) },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                TextButton(
                    modifier = Modifier.fillMaxWidth(),
                    text = stringResource(R.string.cancel),
                    onClick = onDismiss,
                )
            }
        },
    )
}

@Composable
private fun MiuixInstallerSelectionDialog(
    installerList: List<InstallerApp>,
    selectedPackage: String?,
    forcedComponents: Set<String>,
    onDismiss: () -> Unit,
    onInstallerSelected: (String) -> Unit,
    onClearSelection: () -> Unit,
    onToggleForceComponent: (packageName: String, className: String) -> Unit,
) {
    WindowDialog(
        show = true,
        onDismissRequest = onDismiss,
        title = stringResource(R.string.inxlocker_installer_selection_dialog_title),
        content = {
            Column(modifier = Modifier.fillMaxWidth()) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        MiuixInstallerItem(
                            icon = null,
                            label = stringResource(R.string.inxlocker_installer_system_default),
                            packageName = stringResource(R.string.inxlocker_installer_system_default_desc),
                            isSelected = selectedPackage == null,
                            isForced = false,
                            onClick = onClearSelection,
                        )
                    }
                    itemsIndexed(installerList) { _, installer ->
                        val className = installer.resolveInfo.activityInfo.name
                        val forceKey = "${installer.packageName}/$className"
                        val isForced = forcedComponents.contains(forceKey)
                        MiuixInstallerItem(
                            icon = installer.icon,
                            label = installer.label,
                            packageName = if (isForced) "${installer.packageName}\n$className" else installer.packageName,
                            isSelected = selectedPackage == installer.packageName,
                            isForced = isForced,
                            onClick = { onInstallerSelected(installer.packageName) },
                            onLongClick = {
                                onToggleForceComponent(installer.packageName, className)
                            },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                TextButton(
                    modifier = Modifier.fillMaxWidth(),
                    text = stringResource(R.string.cancel),
                    onClick = onDismiss,
                )
            }
        },
    )
}

@Composable
private fun MiuixInstallerItem(
    icon: StableDrawable?,
    label: String,
    packageName: String,
    isSelected: Boolean,
    isForced: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(
            color = if (isSelected) {
                MiuixTheme.colorScheme.secondaryContainer
            } else {
                MiuixTheme.colorScheme.surfaceContainer
            },
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = { onLongClick?.invoke() },
                )
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (icon != null) {
                val drawable = icon.value
                val width = if (drawable.intrinsicWidth > 0) drawable.intrinsicWidth else 128
                val height = if (drawable.intrinsicHeight > 0) drawable.intrinsicHeight else 128
                Image(
                    bitmap = drawable.toBitmap(width, height).asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier.size(40.dp),
                    contentScale = ContentScale.Fit,
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.Build,
                    contentDescription = null,
                    modifier = Modifier.size(40.dp),
                    tint = MiuixTheme.colorScheme.primary,
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MiuixTheme.textStyles.title4,
                    color = if (isSelected) {
                        MiuixTheme.colorScheme.onSecondaryContainerVariant
                    } else {
                        MiuixTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = packageName,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }

            if (isForced) {
                Icon(
                    imageVector = Icons.Filled.Lock,
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }

            if (isSelected) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = stringResource(R.string.inxlocker_selected),
                    tint = MiuixTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}
