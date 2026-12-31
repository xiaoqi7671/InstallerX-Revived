// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
// Derived from InxLocker (https://github.com/Chimioo/InxLocker), GPL-3.0
package com.rosan.installer.xposed.feature.inxlocker

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ActivityInfo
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
import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * Install/uninstall redirection feature ported from InxLocker.
 *
 * All hook specs are collected here; XposedModuleHost installs them and manages hot reload.
 */
class InxLockerFeature : XposedFeature {
    override val id: String = FEATURE_ID


    override fun onHotReloading(context: XposedFeatureContext) {
        ComponentResolver.invalidate()
    }

    override fun collectSystemServerHooks(
        context: XposedFeatureContext,
        classLoader: ClassLoader,
    ): List<XposedHookSpec> {
        val hooks = mutableListOf<XposedHookSpec>()
        hooks += activityStarterHooks(classLoader)
        hooks += miuiJumpConfirmHooks(classLoader)
        hooks += colorOsJumpConfirmHooks(classLoader)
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
                        OemJumpConfirmBypass.beginRequestScope()
                        try {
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
                                OemJumpConfirmBypass.markIfInstallerRequest(intent)
                            } catch (e: Exception) {
                                XposedLog.e(TAG, "ActivityStarter.execute hook error: ${e.message}", e)
                            }
                            chain.proceed()
                        } finally {
                            OemJumpConfirmBypass.endRequestScope()
                        }
                    },
                )
            }.getOrDefault(emptyList())
        } else {
            runCatching {
                val method = targetClass.declaredMethods.firstOrNull { it.name == "startActivityMayWait" }
                    ?: return@runCatching emptyList()
                listOf(
                    hookSpec("starter_may_wait", method) { chain ->
                        OemJumpConfirmBypass.beginRequestScope()
                        try {
                            try {
                                PrefsProvider.markSystemServerHookActiveIfNeeded()
                                val args = chain.args
                                val idx = args.indexOfFirst { it is Intent }
                                if (idx != -1) {
                                    val intent = args[idx] as Intent
                                    handleIntentIfNeeded(
                                        intent,
                                        "ActivityStarter.startActivityMayWait",
                                    )
                                    OemJumpConfirmBypass.markIfInstallerRequest(intent)
                                }
                            } catch (e: Exception) {
                                XposedLog.e(
                                    TAG,
                                    "ActivityStarter.startActivityMayWait hook error: ${e.message}",
                                    e,
                                )
                            }
                            chain.proceed()
                        } finally {
                            OemJumpConfirmBypass.endRequestScope()
                        }
                    },
                )
            }.getOrDefault(emptyList())
        }
    }

    /**
     * MIUI/HyperOS: SecurityManagerService$LocalService.checkAllowStartActivity is called in
     * system_server for "allow app A to open app B" checks. We return true only when the current
     * ActivityStarter launch is one of our redirected install/uninstall requests targeting the
     * selected installer; otherwise the original check runs unchanged.
     */
    @SuppressLint("PrivateApi")
    private fun miuiJumpConfirmHooks(classLoader: ClassLoader): List<XposedHookSpec> {
        val targetClass = try {
            classLoader.loadClass("com.miui.server.SecurityManagerService\$LocalService")
        } catch (_: Exception) {
            return emptyList()
        }
        val methods = targetClass.declaredMethods.filter { method ->
            method.name == "checkAllowStartActivity" &&
                method.returnType == Boolean::class.javaPrimitiveType &&
                method.parameterCount >= 2
        }
        if (methods.isEmpty()) return emptyList()
        XposedLog.i(TAG, "MIUI/HyperOS jump confirm class found, hooks=${methods.size}")

        val hooks = mutableListOf<XposedHookSpec>()
        for (method in methods) {
            runCatching {
                val signatureId = Integer.toHexString(method.toGenericString().hashCode())
                hooks += hookSpec("miui_jump_confirm_$signatureId", method) { chain ->
                    val bypass = runCatching {
                        if (!OemJumpConfirmBypass.isEnabled()) return@runCatching false
                        val args = chain.args
                        val intent = args.filterIsInstance<Intent>().firstOrNull()
                        val targetPackage = OemJumpConfirmBypass.extractMiuiTargetPackage(args)
                        OemJumpConfirmBypass.shouldBypassMiui(intent, targetPackage)
                    }.getOrElse {
                        XposedLog.w(TAG, "MIUI jump confirm hook error", it)
                        false
                    }
                    if (bypass) {
                        XposedLog.i(TAG, "Bypassed MIUI/HyperOS app-start confirmation for selected installer")
                        true
                    } else {
                        chain.proceed()
                    }
                }
            }.onFailure {
                XposedLog.w(TAG, "Hook MIUI ${method.name} failed", it)
            }
        }
        return hooks
    }

    /**
     * ColorOS/OxygenOS: OplusAppStartConfirmManager#checkStartActivityForConfirm returns a Pair
     * where a non-null first value means the confirmation dialog is needed, and
     * Pair(null, true) means the start is rejected. We only turn a confirmation-needed result
     * into null (allow) for our selected-installer install/uninstall requests. Direct denial and
     * all unrelated requests keep the framework result untouched.
     */
    @SuppressLint("PrivateApi")
    private fun colorOsJumpConfirmHooks(classLoader: ClassLoader): List<XposedHookSpec> {
        val targetClass = try {
            classLoader.loadClass("com.android.server.wm.OplusAppStartConfirmManager")
        } catch (_: Exception) {
            return emptyList()
        }
        val method = targetClass.declaredMethods.firstOrNull { method ->
            method.name == "checkStartActivityForConfirm" &&
                method.parameterCount == 9 &&
                android.util.Pair::class.java.isAssignableFrom(method.returnType)
        } ?: return emptyList()
        XposedLog.i(TAG, "ColorOS app-start confirm class found, adding bypass hook")

        return listOf(
            hookSpec("coloros_app_start_confirm", method) { chain ->
                val original = chain.proceed()
                val bypass = runCatching {
                    if (!OemJumpConfirmBypass.isEnabled()) return@runCatching false
                    if (original !is android.util.Pair<*, *>) return@runCatching false
                    if (original.first == null || original.second == true) return@runCatching false
                    val args = chain.args
                    val activityInfo = args.getOrNull(1) as? ActivityInfo
                    val intent = args.getOrNull(2) as? Intent
                    val targetPackage = activityInfo?.packageName?.takeIf { it.isNotBlank() }
                        ?: activityInfo?.applicationInfo?.packageName?.takeIf { it.isNotBlank() }
                        ?: intent?.component?.packageName?.takeIf { it.isNotBlank() }
                        ?: intent?.`package`?.takeIf { it.isNotBlank() }
                    OemJumpConfirmBypass.shouldBypassColorOs(intent, targetPackage)
                }.getOrElse {
                    XposedLog.w(TAG, "ColorOS jump confirm hook error", it)
                    false
                }
                if (bypass) {
                    XposedLog.i(TAG, "Bypassed ColorOS app-start confirmation for selected installer")
                    null
                } else {
                    original
                }
            },
        )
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
