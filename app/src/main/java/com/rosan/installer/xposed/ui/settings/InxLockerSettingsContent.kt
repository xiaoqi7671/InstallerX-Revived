// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
// Derived from InxLocker (https://github.com/Chimioo/InxLocker), GPL-3.0
package com.rosan.installer.xposed.ui.settings

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.core.net.toUri
import com.rosan.installer.R
import com.rosan.installer.xposed.prefs.PrefsProvider
import com.rosan.installer.xposed.ui.rememberXposedPrefsRevision
import com.rosan.installer.xposed.ui.theme.Dimensions
import com.rosan.installer.xposed.ui.widget.SettingsGroup
import com.rosan.installer.xposed.ui.widget.SettingsItem
import com.rosan.installer.xposed.ui.widget.SettingsItemRow
import com.rosan.installer.xposed.ui.widget.SettingsSwitchRow
import com.rosan.installer.xposed.ui.widget.StableSettingsList
import com.rosan.installer.xposed.ui.widget.SwitchItem

@Immutable
data class StableDrawable(val value: Drawable)

@Immutable
data class InstallerApp(
    val resolveInfo: ResolveInfo,
    val label: String,
    val packageName: String,
    val icon: StableDrawable,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InxLockerSettingsContent() {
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

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SettingsGroup(
            title = stringResource(R.string.inxlocker_installer_settings_title),
            items = StableSettingsList(
                listOf(
                    SettingsItem(
                        icon = if (selectedPackage == null) Icons.Default.Build else null,
                        drawableIcon = installerList.find { it.packageName == selectedPackage }?.icon?.value,
                        title = installerList.find { it.packageName == selectedPackage }?.label
                            ?: stringResource(R.string.inxlocker_installer_system_default),
                        subtitle = installerList.find { it.packageName == selectedPackage }?.packageName
                            ?: stringResource(R.string.inxlocker_installer_system_default_desc),
                        onClick = { showInstallerDialog = true },
                    ),
                ),
            ),
        )

        Text(
            text = stringResource(R.string.inxlocker_settings),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = Dimensions.SpaceXS),
        )

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(),
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Column {
                SettingsSwitchRow(
                    item = SwitchItem(
                        icon = Icons.Default.DateRange,
                        title = stringResource(R.string.inxlocker_debug_log_title),
                        subtitle = stringResource(R.string.inxlocker_debug_log_desc),
                        isChecked = debugLogEnabled,
                        onCheckedChange = { newState ->
                            PrefsProvider.putBoolean(PrefsProvider.KEY_ENABLE_DEBUG_LOG, newState)
                        },
                    ),
                    showDivider = true,
                )

                SettingsSwitchRow(
                    item = SwitchItem(
                        icon = Icons.Default.Delete,
                        title = stringResource(R.string.inxlocker_intercept_uninstall_title),
                        subtitle = stringResource(R.string.inxlocker_intercept_uninstall_desc),
                        isChecked = interceptUninstallEnabled,
                        onCheckedChange = { newState ->
                            PrefsProvider.putBoolean(PrefsProvider.KEY_INTERCEPT_UNINSTALL, newState)
                        },
                    ),
                    showDivider = interceptUninstallEnabled,
                )

                AnimatedVisibility(
                    visible = interceptUninstallEnabled,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    Column {
                        SettingsSwitchRow(
                            item = SwitchItem(
                                icon = Icons.Default.Build,
                                title = stringResource(R.string.inxlocker_uninstall_follow_installer_title),
                                subtitle = stringResource(R.string.inxlocker_uninstall_follow_installer_desc),
                                isChecked = followUninstallWithInstaller,
                                onCheckedChange = { newState ->
                                    PrefsProvider.putBoolean(
                                        PrefsProvider.KEY_FOLLOW_UNINSTALL_WITH_INSTALLER,
                                        newState,
                                    )
                                },
                            ),
                            showDivider = !followUninstallWithInstaller,
                        )

                        AnimatedVisibility(
                            visible = !followUninstallWithInstaller,
                            enter = fadeIn() + expandVertically(),
                            exit = fadeOut() + shrinkVertically(),
                        ) {
                            val selectedUninstaller = uninstallerList
                                .find { it.packageName == selectedUninstallerPackage }
                            SettingsItemRow(
                                item = SettingsItem(
                                    icon = if (selectedUninstaller == null) Icons.Default.Delete else null,
                                    drawableIcon = selectedUninstaller?.icon?.value,
                                    title = selectedUninstaller?.label
                                        ?: stringResource(R.string.inxlocker_uninstall_default_uninstaller_title),
                                    subtitle = selectedUninstaller?.packageName
                                        ?: stringResource(R.string.inxlocker_uninstall_default_uninstaller_subtitle_default),
                                    onClick = { showUninstallerDialog = true },
                                ),
                                showDivider = false,
                            )
                        }
                    }
                }
            }
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(),
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Column {
                SettingsSwitchRow(
                    item = SwitchItem(
                        icon = Icons.Default.Notifications,
                        title = stringResource(R.string.inxlocker_intercept_session_install_title),
                        subtitle = stringResource(R.string.inxlocker_intercept_session_install_desc),
                        isChecked = interceptSessionInstallEnabled,
                        onCheckedChange = { newState ->
                            PrefsProvider.putBoolean(
                                PrefsProvider.KEY_INTERCEPT_SESSION_INSTALL,
                                newState,
                            )
                        },
                    ),
                    showDivider = false,
                )
            }
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(),
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Column {
                SettingsSwitchRow(
                    item = SwitchItem(
                        icon = Icons.Default.Warning,
                        title = stringResource(R.string.inxlocker_bypass_coloros_adb_intercept_title),
                        subtitle = stringResource(R.string.inxlocker_bypass_coloros_adb_intercept_desc),
                        isChecked = bypassColorOsAdbInterceptEnabled,
                        onCheckedChange = { newState ->
                            PrefsProvider.putBoolean(
                                PrefsProvider.KEY_BYPASS_COLOROS_ADB_INTERCEPT,
                                newState,
                            )
                        },
                    ),
                    showDivider = false,
                )
            }
        }

        Text(
            text = stringResource(R.string.inxlocker_experimental_title),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = Dimensions.SpaceXS),
        )

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(),
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Column {
                SettingsSwitchRow(
                    item = SwitchItem(
                        icon = Icons.Default.Build,
                        title = stringResource(R.string.inxlocker_force_redirect_title),
                        subtitle = stringResource(R.string.inxlocker_force_redirect_desc),
                        isChecked = forceRedirectEnabled,
                        onCheckedChange = { newState ->
                            PrefsProvider.putBoolean(PrefsProvider.KEY_FORCE_REDIRECT, newState)
                        },
                    ),
                    showDivider = true,
                )

                SettingsSwitchRow(
                    item = SwitchItem(
                        icon = Icons.Default.Warning,
                        title = stringResource(R.string.inxlocker_bypass_oem_jump_confirm_title),
                        subtitle = stringResource(R.string.inxlocker_bypass_oem_jump_confirm_desc),
                        isChecked = bypassOemJumpConfirmEnabled,
                        onCheckedChange = { newState ->
                            PrefsProvider.putBoolean(PrefsProvider.KEY_BYPASS_OEM_JUMP_CONFIRM, newState)
                        },
                    ),
                    showDivider = true,
                )

                SettingsSwitchRow(
                    item = SwitchItem(
                        icon = Icons.Default.CheckCircle,
                        title = stringResource(R.string.inxlocker_queue_multi_select_title),
                        subtitle = stringResource(R.string.inxlocker_queue_multi_select_desc),
                        isChecked = queueMultiSelectEnabled,
                        onCheckedChange = { newState ->
                            PrefsProvider.putBoolean(PrefsProvider.KEY_QUEUE_MULTI_SELECT, newState)
                        },
                    ),
                    showDivider = false,
                )
            }
        }

        InstructionCard()
    }

    if (showInstallerDialog) {
        InstallerSelectionDialog(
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
        UninstallerSelectionDialog(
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

internal fun getApkInstallerApps(context: Context): List<InstallerApp> {
    return try {
        val dummyApkUri = "content://nya.apk".toUri()
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(dummyApkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pm = context.packageManager
        val resolveInfos = pm.queryIntentActivities(
            intent,
            PackageManager.MATCH_ALL or PackageManager.MATCH_DEFAULT_ONLY,
        )
        resolveInfos.filter { resolveInfo -> resolveInfo.activityInfo.exported }
            .map { resolveInfo ->
                InstallerApp(
                    resolveInfo = resolveInfo,
                    label = resolveInfo.loadLabel(pm).toString(),
                    packageName = resolveInfo.activityInfo.packageName,
                    icon = StableDrawable(resolveInfo.loadIcon(pm)),
                )
            }.sortedBy { it.label }
    } catch (_: Exception) {
        emptyList()
    }
}

internal fun getUninstallerApps(context: Context): List<InstallerApp> {
    return try {
        val dummyPackageUri = "package:meow".toUri()
        val intent = Intent(Intent.ACTION_DELETE).apply {
            data = dummyPackageUri
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pm = context.packageManager
        val resolveInfos = pm.queryIntentActivities(
            intent,
            PackageManager.MATCH_ALL or PackageManager.MATCH_DEFAULT_ONLY,
        )
        resolveInfos.filter { it.activityInfo.exported }.map { resolveInfo ->
            InstallerApp(
                resolveInfo = resolveInfo,
                label = resolveInfo.loadLabel(pm).toString(),
                packageName = resolveInfo.activityInfo.packageName,
                icon = StableDrawable(resolveInfo.loadIcon(pm)),
            )
        }.distinctBy { it.packageName }.sortedBy { it.label }
    } catch (_: Exception) {
        emptyList()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UninstallerSelectionDialog(
    uninstallerList: List<InstallerApp>,
    selectedPackage: String?,
    onDismiss: () -> Unit,
    onUninstallerSelected: (String) -> Unit,
    onClearSelection: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f),
        ) {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    InstallerItem(
                        icon = null,
                        label = stringResource(R.string.inxlocker_uninstall_default_uninstaller_system_label),
                        packageName = stringResource(R.string.inxlocker_uninstall_default_uninstaller_system_desc),
                        isSelected = selectedPackage == null,
                        isForced = false,
                        onClick = onClearSelection,
                    )
                }

                itemsIndexed(uninstallerList) { _, app ->
                    InstallerItem(
                        icon = app.icon,
                        label = app.label,
                        packageName = app.packageName,
                        isSelected = selectedPackage == app.packageName,
                        isForced = false,
                        onClick = { onUninstallerSelected(app.packageName) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InstallerSelectionDialog(
    installerList: List<InstallerApp>,
    selectedPackage: String?,
    forcedComponents: Set<String>,
    onDismiss: () -> Unit,
    onInstallerSelected: (String) -> Unit,
    onClearSelection: () -> Unit,
    onToggleForceComponent: (packageName: String, className: String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f),
        ) {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    InstallerItem(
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
                    InstallerItem(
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
        }
    }
}

@Composable
private fun InstallerItem(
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
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
            },
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = { onLongClick?.invoke() },
                )
                .padding(16.dp),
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
                    modifier = Modifier.size(48.dp),
                    contentScale = ContentScale.Fit,
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.Build,
                    contentDescription = null,
                    modifier = Modifier.size(48.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Text(
                    text = packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                    },
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (isForced) {
                Icon(
                    imageVector = Icons.Filled.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }

            if (isSelected) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = stringResource(R.string.inxlocker_selected),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

@Composable
private fun InstructionCard() {
    val context = LocalContext.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.inxlocker_instructions_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )

            Text(
                text = stringResource(R.string.inxlocker_instructions_content),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = MaterialTheme.typography.bodyMedium.lineHeight * 1.4,
            )

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f),
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            val url = context.getString(R.string.inxlocker_github_url)
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
                            } catch (_: Exception) {
                            }
                        }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text(
                            text = stringResource(R.string.inxlocker_view_source_code),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = stringResource(R.string.inxlocker_source_code_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ExitToApp,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}
