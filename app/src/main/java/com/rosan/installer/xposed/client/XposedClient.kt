// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
package com.rosan.installer.xposed.client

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

    fun init() {
        if (!initialized.compareAndSet(false, true)) return
        XposedServiceHelper.registerListener(object : XposedServiceHelper.OnServiceListener {
            override fun onServiceBind(service: XposedService) {
                XposedServiceHolder.set(service)
                PrefsProvider.initForApp(service, XposedConstants.PREFS_GROUP)
                _moduleActive.value = PrefsProvider.isModuleActive()
            }

            override fun onServiceDied(service: XposedService) {
                XposedServiceHolder.set(null)
                PrefsProvider.release()
                _moduleActive.value = false
            }
        })
    }

    fun isModuleActiveNow(): Boolean {
        return _moduleActive.value || PrefsProvider.isModuleActive()
    }
}
