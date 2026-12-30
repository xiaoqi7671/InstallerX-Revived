// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
package com.rosan.installer.xposed.core

import com.rosan.installer.xposed.XposedConstants
import com.rosan.installer.xposed.prefs.PrefsProvider
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam

/**
 * Entry point declared in META-INF/xposed/java_init.list.
 *
 * The host binds the shared remote preferences once, lets every registered [XposedFeature]
 * contribute hooks, and handles hook-ID namespacing plus hot-reload replacement/unhook centrally.
 */
class XposedModuleHost : XposedModule() {
    private val features: List<XposedFeature> by lazy { XposedFeatureRegistry.createAll() }
    private var featureContext: XposedFeatureContext? = null

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        initXposed(this)
        featureContext = createContext()
        features.forEach { feature ->
            runCatching { feature.onModuleLoaded(requireContext()) }
                .onFailure { XposedLog.e(TAG, "onModuleLoaded failed for ${feature.id}", it) }
        }
        XposedLog.i(TAG, "InstallerX Xposed module loaded, features=${features.map { it.id }}")
    }

    override fun onSystemServerStarting(param: SystemServerStartingParam) {
        val context = requireContext()
        installHooks(
            specs = collectHooks { feature ->
                feature.collectSystemServerHooks(context, param.classLoader)
            },
        )
        PrefsProvider.markSystemServerHookActiveIfNeeded()
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (!param.isFirstPackage) return
        val context = requireContext()
        installHooks(
            specs = collectHooks { feature ->
                feature.collectAppProcessHooks(context, param.classLoader)
            },
        )
    }

    override fun onHotReloading(param: HotReloadingParam): Boolean {
        val context = featureContext ?: return true
        features.forEach { feature ->
            runCatching { feature.onHotReloading(context) }
                .onFailure { XposedLog.e(TAG, "onHotReloading failed for ${feature.id}", it) }
        }
        PrefsProvider.release()
        return true
    }

    override fun onHotReloaded(param: HotReloadedParam) {
        val context = createContext()
        featureContext = context
        features.forEach { feature ->
            runCatching { feature.onModuleLoaded(context) }
                .onFailure { XposedLog.e(TAG, "onModuleLoaded failed during hot reload for ${feature.id}", it) }
        }
        val classLoader = param.oldHookHandles.firstOrNull()
            ?.executable
            ?.declaringClass
            ?.classLoader
            ?: context.moduleClassLoader
        val specs = collectHooks { feature ->
            if (param.isSystemServer) {
                feature.collectSystemServerHooks(context, classLoader)
            } else {
                feature.collectAppProcessHooks(context, classLoader)
            }
        }
        reconcileHooks(specs, param.oldHookHandles)
        if (param.isSystemServer) {
            PrefsProvider.markSystemServerHookActiveIfNeeded()
        }
        XposedLog.i(TAG, "Hot reloaded ${specs.size} hook(s), isSystemServer=${param.isSystemServer}")
    }

    private fun createContext(): XposedFeatureContext {
        val prefs = getRemotePreferences(XposedConstants.PREFS_GROUP)
        PrefsProvider.init(prefs)
        return XposedFeatureContext(this, prefs, javaClass.classLoader)
    }

    private fun requireContext(): XposedFeatureContext {
        return featureContext ?: createContext().also { featureContext = it }
    }

    private fun collectHooks(
        collector: (XposedFeature) -> List<XposedHookSpec>,
    ): List<XposedHookSpec> {
        val result = mutableListOf<XposedHookSpec>()
        features.forEach { feature ->
            runCatching { collector(feature) }
                .onSuccess { specs -> result += specs }
                .onFailure { XposedLog.e(TAG, "Collect hooks failed for ${feature.id}", it) }
        }
        return result
    }

    private fun installHooks(specs: List<XposedHookSpec>) {
        val seenIds = mutableSetOf<String>()
        specs.forEach { spec ->
            if (!seenIds.add(spec.id)) {
                XposedLog.w(TAG, "Duplicate hook id skipped: ${spec.id}")
                return@forEach
            }
            runCatching { hookMethod(spec) }
                .onSuccess { XposedLog.i(TAG, "Hooked ${spec.id} -> ${spec.method}") }
                .onFailure { XposedLog.e(TAG, "Failed to hook ${spec.id} -> ${spec.method}", it) }
        }
    }

    private fun hookMethod(spec: XposedHookSpec) {
        val builder = hook(spec.method)
        if (apiVersion >= 102) {
            runCatching { builder.setId(spec.id) }
        }
        builder.intercept(spec.hooker)
    }

    private fun reconcileHooks(
        specs: List<XposedHookSpec>,
        oldHandles: List<XposedInterface.HookHandle>,
    ) {
        val newSpecs = linkedMapOf<String, XposedHookSpec>()
        specs.forEach { spec ->
            if (newSpecs.put(spec.id, spec) != null) {
                XposedLog.w(TAG, "Duplicate hook id skipped during hot reload: ${spec.id}")
            }
        }
        val oldById = oldHandles.associateBy { it.id }

        newSpecs.forEach { (id, spec) ->
            val old = oldById[id]
            if (old != null) {
                runCatching { old.replaceHook(spec.hooker) }
                    .onSuccess { XposedLog.i(TAG, "Replaced hook $id") }
                    .onFailure {
                        XposedLog.w(TAG, "replaceHook failed for $id, installing a fresh hook", it)
                        runCatching { hookMethod(spec) }
                            .onFailure { error -> XposedLog.e(TAG, "Fresh hook failed for $id", error) }
                    }
            } else {
                runCatching { hookMethod(spec) }
                    .onSuccess { XposedLog.i(TAG, "Hooked new $id") }
                    .onFailure { XposedLog.e(TAG, "Failed to hook new $id", it) }
            }
        }

        oldById.forEach { (id, handle) ->
            if (id !in newSpecs) {
                runCatching { handle.unhook() }
                    .onSuccess { XposedLog.i(TAG, "Unhooked removed hook $id") }
                    .onFailure { XposedLog.w(TAG, "Failed to unhook $id", it) }
            }
        }
    }

    companion object {
        private const val TAG = "XposedModuleHost"
    }
}
