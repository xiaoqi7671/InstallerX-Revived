// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
package com.rosan.installer.xposed.client

import android.content.Context
import android.provider.Settings
import com.rosan.installer.xposed.XposedConstants
import com.rosan.installer.xposed.prefs.PrefsProvider
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

/**
 * App-process side connector for the bundled Xposed module.
 *
 * LSPosed binds [XposedService] when the module is active. We mirror that state into
 * [PrefsProvider] (remote preferences) and expose it as a StateFlow for existing installer UI.
 */
object XposedClient {
    private val initialized = AtomicBoolean(false)
    private val _moduleActive = MutableStateFlow(false)
    val moduleActive: StateFlow<Boolean> = _moduleActive.asStateFlow()

    private val _inxLockerEffective = MutableStateFlow(false)
    val inxLockerEffective: StateFlow<Boolean> = _inxLockerEffective.asStateFlow()

    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
        if (!initialized.compareAndSet(false, true)) return
        PrefsProvider.addListener {
            _inxLockerEffective.value = computeInxLockerEffective()
        }
        XposedServiceHelper.registerListener(object : XposedServiceHelper.OnServiceListener {
            override fun onServiceBind(service: XposedService) {
                XposedServiceHolder.set(service)
                PrefsProvider.initForApp(service, XposedConstants.PREFS_GROUP)
                _moduleActive.value = PrefsProvider.isModuleActive()
                _inxLockerEffective.value = computeInxLockerEffective()
            }

            override fun onServiceDied(service: XposedService) {
                XposedServiceHolder.set(null)
                PrefsProvider.release()
                _moduleActive.value = false
                _inxLockerEffective.value = false
            }
        })
    }

    fun isModuleActiveNow(): Boolean {
        return _moduleActive.value || PrefsProvider.isModuleActive()
    }

    /**
     * InxLocker only takes effect when the module is connected, an installer is selected, and the
     * system_server hook has reported itself active during the current boot (i.e. scope is enabled).
     */
    fun isInxLockerEffectiveNow(): Boolean = computeInxLockerEffective()

    private fun computeInxLockerEffective(): Boolean {
        if (!isModuleActiveNow()) return false
        val selectedInstaller = PrefsProvider
            .getString(PrefsProvider.KEY_SELECTED_INSTALLER_PACKAGE, "")
            .orEmpty()
            .isNotBlank()
        if (!selectedInstaller) return false
        val recordedBoot = PrefsProvider.getInt(PrefsProvider.KEY_SYSTEM_SERVER_BOOT_COUNT, -1)
        val currentBoot = readBootCount()
        return recordedBoot >= 0 && currentBoot >= 0 && recordedBoot == currentBoot
    }

    private fun readBootCount(): Int {
        val context = appContext ?: return -1
        return runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
        }.getOrDefault(-1)
    }
}
