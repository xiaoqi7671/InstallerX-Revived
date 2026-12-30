// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
// Derived from InxLocker (https://github.com/Chimioo/InxLocker), GPL-3.0
package com.rosan.installer.xposed.feature.inxlocker

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Build
import com.rosan.installer.xposed.core.XposedFeature
import com.rosan.installer.xposed.core.XposedFeatureContext
import com.rosan.installer.xposed.core.XposedHookSpec
import com.rosan.installer.xposed.core.XposedLog
import com.rosan.installer.xposed.core.hookId
import com.rosan.installer.xposed.prefs.PrefsProvider
import com.rosan.installer.xposed.util.ComponentResolver
import com.rosan.installer.xposed.util.IntentAnalyzer
import com.rosan.installer.xposed.util.IntentRedirector
import io.github.libxposed.api.XposedInterface
import java.io.File
import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * Install/uninstall redirection feature ported from InxLocker.
 *
 * All hook specs are collected here; XposedModuleHost installs them and manages hot reload.
 */
class InxLockerFeature : XposedFeature {
    override val id: String = FEATURE_ID

    private val isFixingPermissions = ThreadLocal<Boolean>()

    override fun onHotReloading(context: XposedFeatureContext) {
        ComponentResolver.invalidate()
    }

    override fun collectSystemServerHooks(
        context: XposedFeatureContext,
        classLoader: ClassLoader,
    ): List<XposedHookSpec> {
        val hooks = mutableListOf<XposedHookSpec>()
        hooks += activityStarterHooks(classLoader)
        if (Build.VERSION.SDK_INT >= 34) {
            hooks += packageInstallerSessionHooks(classLoader)
        }
        hooks += colorOsHooks(classLoader)
        return hooks
    }

    override fun collectAppProcessHooks(
        context: XposedFeatureContext,
        classLoader: ClassLoader,
    ): List<XposedHookSpec> {
        val hooks = mutableListOf<XposedHookSpec>()

        runCatching {
            val method = classLoader.loadClass("android.content.ContextWrapper")
                .getDeclaredMethod("startActivity", Intent::class.java)
            hooks += hookSpec("cw_start_activity", method) { chain ->
                runCatching {
                    val intent = chain.getArg(0) as? Intent
                    if (intent != null) handleIntentIfNeeded(intent, "ContextWrapper.startActivity")
                }
                chain.proceed()
            }
        }.onFailure { XposedLog.w(TAG, "Hook ContextWrapper.startActivity failed", it) }

        runCatching {
            val method = classLoader.loadClass("android.app.Activity")
                .getDeclaredMethod("startActivity", Intent::class.java)
            hooks += hookSpec("act_start_activity", method) { chain ->
                runCatching {
                    val intent = chain.getArg(0) as? Intent
                    if (intent != null) handleIntentIfNeeded(intent, "Activity.startActivity")
                }
                chain.proceed()
            }
        }.onFailure { XposedLog.w(TAG, "Hook Activity.startActivity failed", it) }

        runCatching {
            val method = classLoader.loadClass("android.app.Activity")
                .getDeclaredMethod("startActivityForResult", Intent::class.java, Int::class.javaPrimitiveType!!)
            hooks += hookSpec("act_start_for_result", method) { chain ->
                runCatching {
                    val intent = chain.getArg(0) as? Intent
                    if (intent != null) {
                        handleIntentIfNeeded(intent, "Activity.startActivityForResult", forResult = true)
                    }
                }
                chain.proceed()
            }
        }.onFailure { XposedLog.w(TAG, "Hook Activity.startActivityForResult failed", it) }

        return hooks
    }

    private fun activityStarterHooks(classLoader: ClassLoader): List<XposedHookSpec> {
        val targetClassName = if (Build.VERSION.SDK_INT >= 29) {
            "com.android.server.wm.ActivityStarter"
        } else {
            "com.android.server.am.ActivityStarter"
        }
        val targetClass = try {
            classLoader.loadClass(targetClassName)
        } catch (_: Exception) {
            return emptyList()
        }

        return if (Build.VERSION.SDK_INT >= 28) {
            runCatching {
                val method = targetClass.getDeclaredMethod("execute")
                listOf(
                    hookSpec("starter_execute", method) { chain ->
                        try {
                            PrefsProvider.markSystemServerHookActiveIfNeeded()
                            val thisObj = chain.thisObject
                            val requestObject = thisObj?.let {
                                findField(it.javaClass, "mRequest")?.get(it)
                            }
                            val intent = requestObject?.let { request ->
                                findField(request.javaClass, "intent")?.get(request) as? Intent
                            }
                            handleIntentIfNeeded(
                                intent,
                                "ActivityStarter.execute",
                                forResult = isRequestForResult(requestObject),
                            ) {
                                if (requestObject != null && intent != null) {
                                    findField(requestObject.javaClass, "intent")?.set(requestObject, intent)
                                }
                            }
                        } catch (e: Exception) {
                            XposedLog.e(TAG, "ActivityStarter.execute hook error: ${e.message}", e)
                        }
                        chain.proceed()
                    },
                )
            }.getOrDefault(emptyList())
        } else {
            runCatching {
                val method = targetClass.declaredMethods.firstOrNull { it.name == "startActivityMayWait" }
                    ?: return@runCatching emptyList()
                listOf(
                    hookSpec("starter_may_wait", method) { chain ->
                        try {
                            PrefsProvider.markSystemServerHookActiveIfNeeded()
                            val args = chain.args
                            val idx = args.indexOfFirst { it is Intent }
                            if (idx != -1) {
                                handleIntentIfNeeded(
                                    args[idx] as Intent,
                                    "ActivityStarter.startActivityMayWait",
                                )
                            }
                        } catch (e: Exception) {
                            XposedLog.e(
                                TAG,
                                "ActivityStarter.startActivityMayWait hook error: ${e.message}",
                                e,
                            )
                        }
                        chain.proceed()
                    },
                )
            }.getOrDefault(emptyList())
        }
    }

    @SuppressLint("PrivateApi")
    private fun packageInstallerSessionHooks(classLoader: ClassLoader): List<XposedHookSpec> {
        val hooks = mutableListOf<XposedHookSpec>()

        runCatching {
            val sessionClass = classLoader.loadClass("com.android.server.pm.PackageInstallerSession")
            val method = sessionClass.declaredMethods.firstOrNull {
                it.name == "generateInfoInternal"
            } ?: return@runCatching
            hooks += hookSpec("pm_generate_info", method) { chain ->
                if (PrefsProvider.getBoolean(PrefsProvider.KEY_FIX_PERMISSIONS, false)) {
                    isFixingPermissions.set(true)
                }
                val result = chain.proceed()
                if (isFixingPermissions.get() == true) {
                    isFixingPermissions.set(false)
                    try {
                        if (result != null) {
                            val infoClass = result.javaClass
                            val currentPath = runCatching {
                                infoClass.getDeclaredField("resolvedBaseCodePath")
                                    .apply { isAccessible = true }
                                    .get(result) as? String
                            }.getOrNull().orEmpty()

                            if (currentPath.isEmpty()) {
                                val thisObj = chain.thisObject
                                val baseFile = thisObj?.let { obj ->
                                    runCatching {
                                        findField(obj.javaClass, "mResolvedBaseFile")?.let { field ->
                                            field.isAccessible = true
                                            field.get(obj) as? File
                                        }
                                    }.getOrNull()
                                }
                                if (baseFile != null) {
                                    runCatching {
                                        infoClass.getDeclaredField("resolvedBaseCodePath")
                                            .apply { isAccessible = true }
                                            .set(result, baseFile.absolutePath)
                                    }
                                    XposedLog.i(
                                        TAG,
                                        "Permission bypass fallback patched path: ${baseFile.absolutePath}",
                                    )
                                }
                            }
                        }
                    } catch (e: Exception) {
                        XposedLog.e(TAG, "generateInfoInternal post-fix error: ${e.message}", e)
                    }
                }
                result
            }
        }.onFailure { XposedLog.w(TAG, "Hook PackageInstallerSession failed", it) }

        runCatching {
            val ctxImplClass = classLoader.loadClass("android.app.ContextImpl")
            val method = ctxImplClass.getDeclaredMethod(
                "checkCallingOrSelfPermission",
                String::class.java,
            )
            hooks += hookSpec("pm_check_permission", method) { chain ->
                val result = chain.proceed()
                try {
                    if (isFixingPermissions.get() == true &&
                        chain.getArg(0) as? String == "android.permission.READ_INSTALLED_SESSION_PATHS"
                    ) {
                        0
                    } else {
                        result
                    }
                } catch (_: Exception) {
                    result
                }
            }
        }.onFailure { XposedLog.w(TAG, "Hook ContextImpl.checkCallingOrSelfPermission failed", it) }

        return hooks
    }

    @SuppressLint("PrivateApi")
    private fun colorOsHooks(classLoader: ClassLoader): List<XposedHookSpec> {
        val targetClass = try {
            classLoader.loadClass("com.android.server.pm.OplusPackageInstallInterceptManager")
        } catch (_: Exception) {
            XposedLog.i(TAG, "OplusPackageInstallInterceptManager not found, skipping ColorOS hooks")
            return emptyList()
        }
        XposedLog.i(TAG, "OplusPackageInstallInterceptManager found, adding ColorOS bypass hooks")

        val methodsToHook = listOf(
            "handleForAdbSessionInstaller",
            "allowInterceptAdbInstallInInstallStage",
            "allowInterceptSilentInstallerInStallStage",
        )
        val hooks = mutableListOf<XposedHookSpec>()
        for (methodName in methodsToHook) {
            runCatching {
                val method = targetClass.declaredMethods.firstOrNull {
                    it.name == methodName && it.returnType == Boolean::class.javaPrimitiveType
                } ?: return@runCatching
                hooks += hookSpec("coloros_bypass_$methodName", method) { chain ->
                    if (PrefsProvider.getBoolean(PrefsProvider.KEY_BYPASS_COLOROS_ADB_INTERCEPT, false)) {
                        XposedLog.i(TAG, "Bypassing ColorOS ADB intercept: $methodName")
                        false
                    } else {
                        chain.proceed()
                    }
                }
            }.onFailure { XposedLog.w(TAG, "Hook ColorOS $methodName failed", it) }
        }
        return hooks
    }

    private fun hookSpec(
        localId: String,
        method: Method,
        hooker: XposedInterface.Hooker,
    ): XposedHookSpec = XposedHookSpec(hookId(localId), method, hooker)

    private fun handleIntentIfNeeded(
        intent: Intent?,
        source: String,
        forResult: Boolean = false,
        onRedirect: (() -> Unit)? = null,
    ) {
        if (intent == null) return
        if (PrefsProvider.isDebugLogEnabled()) {
            XposedLog.d(
                TAG,
                "$source: Processing intent action=${intent.action}, component=${intent.component}, package=${intent.`package`}",
            )
        }
        when (IntentAnalyzer.analyze(intent)) {
            is IntentAnalyzer.Result.ShouldRedirect -> {
                IntentRedirector.redirect(intent, TAG, forResult = forResult)
                onRedirect?.invoke()
            }

            is IntentAnalyzer.Result.ShouldNotRedirect -> {
                XposedLog.i(TAG, "$source: Intent does not need redirect")
            }
        }
    }

    private fun isRequestForResult(requestObject: Any?): Boolean {
        if (requestObject == null) return false
        return runCatching {
            val clazz = requestObject.javaClass
            findField(clazz, "resultTo")?.get(requestObject)?.let { return@runCatching true }
            val requestCode = findField(clazz, "requestCode")?.get(requestObject) as? Int
            requestCode != null && requestCode >= 0
        }.getOrDefault(false)
    }

    private fun findField(clazz: Class<*>, name: String): Field? {
        var current: Class<*>? = clazz
        while (current != null) {
            try {
                val field = current.getDeclaredField(name)
                field.isAccessible = true
                return field
            } catch (_: NoSuchFieldException) {
                current = current.superclass
            }
        }
        return null
    }

    companion object {
        private const val TAG = "InxLockerFeature"
        const val FEATURE_ID = "inxlocker"
    }
}
