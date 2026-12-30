// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
package com.rosan.installer.xposed.client

import io.github.libxposed.service.XposedService

object XposedServiceHolder {
    @Volatile
    private var serviceRef: XposedService? = null

    fun set(service: XposedService?) {
        serviceRef = service
    }

    fun get(): XposedService? = serviceRef
}
