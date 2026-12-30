// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
// Derived from InxLocker (https://github.com/Chimioo/InxLocker), GPL-3.0
package com.rosan.installer.xposed.core

import android.util.Log
import io.github.libxposed.api.XposedInterface

private var xposed: XposedInterface? = null

fun initXposed(instance: XposedInterface) {
    xposed = instance
}

private fun isDebugEnabled(): Boolean {
    return try {
        com.rosan.installer.xposed.prefs.PrefsProvider.isDebugLogEnabled()
    } catch (_: Throwable) {
        false
    }
}

object XposedLog {
    fun d(tag: String, message: String) {
        if (!isDebugEnabled()) return
        Log.d(tag, message)
        xposed?.log(Log.DEBUG, tag, message)
    }

    fun i(tag: String, message: String) {
        if (!isDebugEnabled()) return
        Log.i(tag, message)
        xposed?.log(Log.INFO, tag, message)
    }

    fun w(tag: String, message: String, throwable: Throwable? = null) {
        if (!isDebugEnabled()) return
        if (throwable != null) {
            Log.w(tag, message, throwable)
            xposed?.log(Log.WARN, tag, message, throwable)
        } else {
            Log.w(tag, message)
            xposed?.log(Log.WARN, tag, message)
        }
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        if (throwable != null) {
            Log.e(tag, message, throwable)
            xposed?.log(Log.ERROR, tag, message, throwable)
        } else {
            Log.e(tag, message)
            xposed?.log(Log.ERROR, tag, message)
        }
    }
}
