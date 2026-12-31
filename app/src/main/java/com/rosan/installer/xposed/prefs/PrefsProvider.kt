// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
// Derived from InxLocker (https://github.com/Chimioo/InxLocker), GPL-3.0
package com.rosan.installer.xposed.prefs

import android.content.SharedPreferences
import io.github.libxposed.service.XposedService
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Shared remote-preferences bridge used by both the hook process and the settings UI.
 *
 * Hook-side code must stay independent from Compose/AndroidX UI so loading it inside system_server
 * does not drag the application UI graph into the framework process.
 */
object PrefsProvider {
    const val KEY_SELECTED_INSTALLER_PACKAGE = "selected_installer_package"
    const val KEY_FORCED_INSTALLER_COMPONENTS = "forced_installer_components"
    const val KEY_FOLLOW_UNINSTALL_WITH_INSTALLER = "follow_uninstall_with_installer"
    const val KEY_SELECTED_UNINSTALLER_PACKAGE = "selected_uninstaller_package"
    const val KEY_HIDE_LAUNCHER_ICON = "hide_launcher_icon"
    const val KEY_ENABLE_DEBUG_LOG = "enable_debug_log"
    const val KEY_INTERCEPT_UNINSTALL = "intercept_uninstall"
    const val KEY_INTERCEPT_SESSION_INSTALL = "intercept_session_install"
    const val KEY_BYPASS_COLOROS_ADB_INTERCEPT = "bypass_coloros_adb_intercept"
    const val KEY_FORCE_REDIRECT = "force_redirect_explicit_components"
    const val KEY_BYPASS_OEM_JUMP_CONFIRM = "bypass_oem_jump_confirm"
    const val KEY_QUEUE_MULTI_SELECT = "queue_multi_select"
    const val KEY_SYSTEM_SERVER_BOOT_COUNT = "system_server_boot_count"

    private const val TAG = "PrefsProvider"

    @Volatile
    private var prefs: SharedPreferences? = null
    private val cache = ConcurrentHashMap<String, Any>()
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    @Volatile
    private var moduleActive = false

    @Volatile
    private var systemServerHooked = false

    private val changeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        key?.let {
            val newValue = prefs?.all?.get(it)
            if (newValue != null) cache[it] = newValue else cache.remove(it)
            if (it == KEY_SELECTED_INSTALLER_PACKAGE ||
                it == KEY_SELECTED_UNINSTALLER_PACKAGE ||
                it == KEY_FORCED_INSTALLER_COMPONENTS
            ) {
                com.rosan.installer.xposed.util.ComponentResolver.invalidate()
            }
        }
        notifyChanged()
    }

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private fun notifyChanged() {
        listeners.forEach { listener ->
            runCatching { listener() }
        }
    }

    fun isModuleActive(): Boolean = moduleActive

    fun isDebugLogEnabled(): Boolean = getBoolean(KEY_ENABLE_DEBUG_LOG, false)

    /**
     * Written only by the system_server hook process once per boot. The app side compares this
     * boot count with the current boot to tell "module connected" apart from "actually hooked in
     * system_server".
     */
    fun markSystemServerHookActiveIfNeeded() {
        if (systemServerHooked) return
        val bootCount = readSystemServerBootCount()
        if (bootCount < 0) return
        systemServerHooked = true
        prefs?.edit()?.putInt(KEY_SYSTEM_SERVER_BOOT_COUNT, bootCount)?.apply()
        cache[KEY_SYSTEM_SERVER_BOOT_COUNT] = bootCount
        notifyChanged()
    }

    private fun readSystemServerBootCount(): Int = runCatching {
        val activityThreadClass = Class.forName("android.app.ActivityThread")
        val current = activityThreadClass.getMethod("currentActivityThread").invoke(null)
            ?: return@runCatching -1
        val context = activityThreadClass.getMethod("getSystemContext").invoke(current) as? android.content.Context
            ?: return@runCatching -1
        android.provider.Settings.Global.getInt(
            context.contentResolver,
            android.provider.Settings.Global.BOOT_COUNT,
            -1,
        )
    }.getOrDefault(-1)

    fun init(hookPrefs: SharedPreferences) {
        prefs?.unregisterOnSharedPreferenceChangeListener(changeListener)
        prefs = hookPrefs
        cache.clear()
        hookPrefs.all.forEach { (key, value) ->
            if (value != null) cache[key] = value
        }
        hookPrefs.registerOnSharedPreferenceChangeListener(changeListener)
        moduleActive = true
        notifyChanged()
    }

    fun initForApp(service: XposedService, group: String) {
        try {
            init(service.getRemotePreferences(group))
        } catch (t: Throwable) {
            com.rosan.installer.xposed.core.XposedLog.w(TAG, "Remote preferences unavailable", t)
            release()
        }
    }

    fun getString(key: String, defValue: String? = null): String? {
        return cache[key] as? String ?: defValue
    }

    fun getBoolean(key: String, defValue: Boolean = false): Boolean {
        return cache[key] as? Boolean ?: defValue
    }

    fun getInt(key: String, defValue: Int = -1): Int {
        return cache[key] as? Int ?: defValue
    }

    fun getStringSet(key: String, defValue: Set<String> = emptySet()): Set<String> {
        @Suppress("UNCHECKED_CAST")
        return (cache[key] as? Set<String>)?.toSet() ?: defValue
    }

    fun putString(key: String, value: String) {
        prefs?.edit()?.putString(key, value)?.apply()
        cache[key] = value
        notifyChanged()
    }

    fun putBoolean(key: String, value: Boolean) {
        prefs?.edit()?.putBoolean(key, value)?.apply()
        cache[key] = value
        notifyChanged()
    }

    fun putStringSet(key: String, value: Set<String>) {
        val snapshot = value.toSet()
        prefs?.edit()?.putStringSet(key, snapshot)?.apply()
        cache[key] = snapshot
        notifyChanged()
    }

    fun remove(key: String) {
        prefs?.edit()?.remove(key)?.apply()
        cache.remove(key)
        notifyChanged()
    }

    fun release() {
        runCatching {
            prefs?.unregisterOnSharedPreferenceChangeListener(changeListener)
        }
        prefs = null
        cache.clear()
        moduleActive = false
        systemServerHooked = false
        notifyChanged()
    }
}
