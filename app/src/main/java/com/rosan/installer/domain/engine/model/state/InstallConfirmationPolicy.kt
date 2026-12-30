// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 InstallerX Revived contributors
package com.rosan.installer.domain.engine.model.state

import com.rosan.installer.domain.engine.model.install.SessionMode
import com.rosan.installer.domain.engine.model.packageinfo.AppEntity
import com.rosan.installer.domain.engine.model.packageinfo.PackageAnalysisResult
import com.rosan.installer.domain.engine.model.packageinfo.PackageIdentityStatus
import com.rosan.installer.domain.engine.model.packageinfo.SignatureMatchStatus
import com.rosan.installer.domain.engine.model.packageinfo.SignatureVerificationStatus

/**
 * Returns true when an install cannot safely proceed without the user seeing the prepare/choice UI.
 * This covers multi-package/choice sessions and warnings such as downgrade, signature mismatch/unknown,
 * identical package reinstall, archived app unarchive, and incompatible minSdk.
 */
fun List<PackageAnalysisResult>.requiresManualInstallConfirmation(systemSdkInt: Int): Boolean {
    if (size != 1) return true
    val result = single()
    if (result.sessionMode != SessionMode.Single) return true

    val selected = result.appEntities.filter { it.selected }
    if (selected.isEmpty()) return true
    val base = selected.firstNotNullOfOrNull { it.app as? AppEntity.BaseEntity } ?: return true

    val installed = result.installedAppInfo
    if (installed != null && !installed.isUninstalled) {
        if (installed.isArchived) return true
        if (base.versionCode < installed.versionCode) return true
        if (result.identityStatus == PackageIdentityStatus.IDENTICAL) return true
    }

    if (result.signatureCheckPerformed) {
        if (result.signatureAnalysis.hasIssues) return true
        if (base.signatureInfo?.verificationStatus == SignatureVerificationStatus.SIGNING_BLOCK_ONLY) return true
        when (result.signatureMatchStatus) {
            SignatureMatchStatus.MISMATCH,
            SignatureMatchStatus.UNKNOWN_ERROR,
            SignatureMatchStatus.CANDIDATE_ROTATION_UNCONFIRMED,
            -> return true

            else -> Unit
        }
    }

    val minSdk = base.minSdk?.toIntOrNull()
    if (minSdk != null && minSdk > systemSdkInt) return true

    return false
}
