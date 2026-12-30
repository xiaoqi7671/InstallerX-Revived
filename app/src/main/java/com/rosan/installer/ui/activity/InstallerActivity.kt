// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2023-2026 iamr0s InstallerX Revived contributors
package com.rosan.installer.ui.activity

import android.content.Intent
import android.content.IntentHidden
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.pm.PackageInstallerHidden
import android.content.pm.PackageManagerHidden
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.graphics.drawable.toBitmap
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import com.rosan.installer.R
import com.rosan.installer.core.app.ActivityContracts.KEY_INSTALLER_ID
import com.rosan.installer.core.app.ActivityContracts
import com.rosan.installer.core.bitmask.hasFlag
import com.rosan.installer.core.device.model.Level
import com.rosan.installer.core.env.AppConfig
import com.rosan.installer.domain.device.model.PermissionType
import com.rosan.installer.domain.device.provider.DeviceCapabilityProvider
import com.rosan.installer.domain.device.provider.PermissionChecker
import com.rosan.installer.domain.engine.exception.InstallException
import com.rosan.installer.domain.engine.model.packageinfo.AppEntity
import com.rosan.installer.domain.engine.model.state.requiresManualInstallConfirmation
import com.rosan.installer.domain.session.model.ConfirmationRequestType
import com.rosan.installer.domain.session.model.ForegroundRequest
import com.rosan.installer.domain.session.model.ForegroundRequestType
import com.rosan.installer.domain.session.model.ProgressEntity
import com.rosan.installer.domain.session.model.sessionIdOrNull
import com.rosan.installer.domain.session.repository.InstallerSessionManager
import com.rosan.installer.domain.session.repository.InstallerSessionRepository
import com.rosan.installer.domain.settings.model.config.Authorizer
import com.rosan.installer.domain.settings.model.config.InstallMode
import com.rosan.installer.domain.settings.provider.ThemeStateProvider
import com.rosan.installer.domain.settings.repository.AppSettingsRepository
import com.rosan.installer.domain.settings.repository.BooleanSetting
import com.rosan.installer.framework.auth.BiometricAuthBridge
import com.rosan.installer.framework.packageupdate.SelfUpdateRecoveryManager
import com.rosan.installer.ui.common.permission.PermissionRequester
import com.rosan.installer.ui.feature.queue.ForegroundQueueHost
import com.rosan.installer.ui.feature.queue.ForegroundQueueUiActions
import com.rosan.installer.ui.feature.queue.ForegroundQueueUiState
import com.rosan.installer.util.platformLaunchReferrer
import com.rosan.installer.util.toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import timber.log.Timber

class InstallerActivity :
    ComponentActivity(),
    KoinComponent {
    private companion object {
        const val KEY_RETURN_INSTALL_RESULT_REQUESTED = "return_install_result_requested"
        const val KEY_RESULT_ALREADY_FINISHED = "result_already_finished"
        const val KEY_CONFIRM_CALLER_UID = "confirm_caller_uid"
        const val KEY_ACTIVE_REQUEST_ID = "active_foreground_request_id"
        const val EXTRA_PACKAGE_NAME = "package_name"
        const val STARTUP_STALL_TIMEOUT_MS = 15_000L
    }

    private val appSettingsRepo by inject<AppSettingsRepository>()
    private val themeStateProvider: ThemeStateProvider by inject()
    private var disableNotificationOnDismiss = false

    private val sessionManager: InstallerSessionManager by inject()
    private var session by mutableStateOf<InstallerSessionRepository?>(null)
    private var job: Job? = null

    private var activeRequestId: String? = null
    private var systemConfirmActive by mutableStateOf(false)

    private var latestProgress: ProgressEntity = ProgressEntity.Ready
    private var latestInstallResultProgress: ProgressEntity? = null
    private var lastProgressAt: Long = SystemClock.elapsedRealtime()
    private var startupTimedOut by mutableStateOf(false)
    private var watchdogJob: Job? = null
    private var returnInstallResultRequested = false
    private var resultAlreadyFinished = false
    private var confirmCallerUid = Process.INVALID_UID

    private var batchRunning by mutableStateOf(false)
    private var batchType: ForegroundRequestType = ForegroundRequestType.INSTALL
    private var batchIds: List<String> = emptyList()
    private var batchIndex: Int = -1
    private var batchCurrentId: String? = null
    private var batchSuccessCount = 0
    private var batchFailureCount = 0
    private var batchTerminalHandled = false
    private var batchTransitionPending = false
    private val batchAutoTriggered = mutableSetOf<String>()

    private val deviceCapabilityProvider: DeviceCapabilityProvider by inject()
    private val permissionChecker: PermissionChecker by inject()
    private val selfUpdateRecoveryManager: SelfUpdateRecoveryManager by inject()
    private lateinit var permissionRequester: PermissionRequester

    // Flag to track if the activity is stopped due to a permission request
    private var isRequestingPermission = false
    private var unknownSourceSettingsLaunchedForFailure = false

    private val unknownSourceSettingsLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            isRequestingPermission = false
            unknownSourceSettingsLaunchedForFailure = false

            if (packageManager.canRequestPackageInstalls()) {
                Timber.d("Unknown source permission granted. Retrying install.")
                val currentSession = session
                if (currentSession != null &&
                    latestProgress is ProgressEntity.InstallWaitingUnknownSource &&
                    currentSession.multiInstallQueue.isNotEmpty()
                ) {
                    currentSession.installMultiple(currentSession.multiInstallQueue, triggerAuth = false)
                } else {
                    currentSession?.install(false)
                }
            } else {
                Timber.d("Unknown source permission was not granted. Keeping installer in waiting state.")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (AppConfig.isDebug && AppConfig.LEVEL == Level.UNSTABLE) logIntentDetails("onCreate", intent)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Timber.d("onCreate. SavedInstanceState is ${if (savedInstanceState == null) "null" else "not null"}")

        lifecycleScope.launch {
            // Re-check after configuration recreation as well: a previous lifecycle coroutine may
            // have been cancelled while waiting for the recovery DataStore transaction.
            if (recoverFromAndroid17SelfUpdate()) return@launch
            initializeInstaller(savedInstanceState)
        }
    }

    private fun initializeInstaller(savedInstanceState: Bundle?) {
        when {
            savedInstanceState != null -> {
                returnInstallResultRequested = savedInstanceState.getBoolean(KEY_RETURN_INSTALL_RESULT_REQUESTED)
                resultAlreadyFinished = savedInstanceState.getBoolean(KEY_RESULT_ALREADY_FINISHED)
                confirmCallerUid = savedInstanceState.getInt(
                    KEY_CONFIRM_CALLER_UID,
                    Process.INVALID_UID,
                )
            }

            intent.isSystemConfirmAction() -> {
                confirmCallerUid = launchedFromUidCompat()
                systemConfirmActive = true
            }

            else -> {
                updateReturnResultStateFromIntent(intent)
            }
        }

        lifecycleScope.launch {
            // Collect disable notification on dismiss state
            appSettingsRepo.getBoolean(BooleanSetting.DialogDisableNotificationOnDismiss).collect {
                disableNotificationOnDismiss = it
            }
        }

        permissionRequester = PermissionRequester(this, permissionChecker)
        // Set up the callback to intercept the settings launch event
        permissionRequester.onBeforeLaunchSettings = {
            Timber.d("Launching settings for permission, preventing session closure in onStop.")
            isRequestingPermission = true
        }

        val originalSessionId = if (savedInstanceState == null) {
            intent?.getStringExtra(KEY_INSTALLER_ID)
        } else {
            savedInstanceState.getString(KEY_INSTALLER_ID)
        }

        when {
            savedInstanceState != null -> {
                val savedRequestId = savedInstanceState.getString(KEY_ACTIVE_REQUEST_ID)
                val restoredRequest = savedRequestId?.let { sessionManager.getForegroundRequest(it) }
                    ?: sessionManager.foregroundRequests.value.firstOrNull()
                if (restoredRequest != null) {
                    activateRequest(restoredRequest, requestPermissionsBeforeStart = true)
                } else if (intent.isSystemConfirmAction()) {
                    systemConfirmActive = true
                    restoreLegacySession(originalSessionId, systemConfirm = true)
                    checkPermissionsAndStartProcess()
                } else if (originalSessionId != null) {
                    recoverLegacySessionIntent(originalSessionId, systemConfirm = false)
                } else {
                    startFreshForegroundRequest(intent)
                }
            }

            intent.isSystemConfirmAction() -> {
                Timber.d("onCreate: Resolving system confirmation intent after session restore.")
                restoreLegacySession(originalSessionId, systemConfirm = true)
                checkPermissionsAndStartProcess()
            }

            originalSessionId != null -> {
                val matchingRequest = sessionManager.foregroundRequests.value.firstOrNull {
                    it.sessionId == originalSessionId || it.id == activeRequestId
                }
                if (matchingRequest != null) {
                    Timber.d("onCreate: Re-attaching to queued request ${matchingRequest.id}.")
                    activateRequest(matchingRequest, requestPermissionsBeforeStart = false)
                } else {
                    Timber.d("onCreate: Re-attaching to existing installer ($originalSessionId).")
                    recoverLegacySessionIntent(originalSessionId, systemConfirm = false)
                }
            }

            else -> {
                Timber.d("onCreate: Fresh launch. Adding foreground request to queue.")
                startFreshForegroundRequest(intent)
            }
        }

        startStartupWatchdog()
        showContent()
    }

    private fun startFreshForegroundRequest(sourceIntent: Intent) {
        if (sessionManager.foregroundRequests.value.isEmpty() &&
            sourceIntent.flags.hasFlag(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)
        ) {
            Timber.d("Fresh launch from history without a recoverable request; finishing.")
            finishWithInstallResultIfRequested()
            return
        }
        val resultBound = sourceIntent.getBooleanExtra(Intent.EXTRA_RETURN_RESULT, false)
        val pending = sessionManager.foregroundRequests.value
        if (resultBound && pending.isNotEmpty()) {
            Timber.w("Rejecting result-bound foreground request while ${pending.size} request(s) are queued.")
            toast(R.string.installer_result_pending)
            finishWithInstallResultIfRequested()
            return
        }
        if (!resultBound && pending.any { it.returnInstallResultRequested }) {
            Timber.w("Rejecting foreground request while a result-bound request is queued.")
            toast(R.string.installer_result_pending)
            finishWithInstallResultIfRequested()
            return
        }
        val request = createForegroundRequest(sourceIntent)
        sessionManager.addForegroundRequest(request)
        sessionManager.setActiveForegroundRequest(request.id)
        activeRequestId = request.id
        activateRequest(request, requestPermissionsBeforeStart = true)
    }

    /**
     * Captures the identity of the caller at enqueue time. Config resolution for queued requests
     * must never read it from the live Activity, which may belong to another caller by then.
     */
    private fun resolveRequestCallerUid(): Int {
        currentCallerUid().takeIf { it != Process.INVALID_UID }?.let { return it }
        launchedFromUidCompat().takeIf { it != Process.INVALID_UID }?.let { return it }
        val packageName = callingPackage?.takeIf { it.isNotBlank() } ?: return Process.INVALID_UID
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageUid(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageUid(packageName, 0)
            }
        }.getOrDefault(Process.INVALID_UID)
    }

    private fun createForegroundRequest(sourceIntent: Intent): ForegroundRequest {
        val type = if (sourceIntent.isUninstallIntent()) {
            ForegroundRequestType.UNINSTALL
        } else {
            ForegroundRequestType.INSTALL
        }
        val cleanIntent = Intent(sourceIntent).apply {
            removeExtra(KEY_INSTALLER_ID)
            removeExtra(ActivityContracts.KEY_UNINSTALLER_ID)
        }
        val packageName = if (type == ForegroundRequestType.UNINSTALL) {
            cleanIntent.extractUninstallPackageName()
        } else {
            null
        }
        val callerUid = resolveRequestCallerUid()
        return when (type) {
            ForegroundRequestType.UNINSTALL -> buildUninstallRequest(cleanIntent, packageName, callerUid)
            else -> {
                val label = cleanIntent.data?.lastPathSegment
                    ?.takeIf { it.isNotBlank() }
                    ?: cleanIntent.clipData?.description?.label?.toString()?.takeIf { it.isNotBlank() }
                    ?: getString(R.string.install)
                ForegroundRequest(
                    type = type,
                    intent = cleanIntent,
                    callerUid = callerUid,
                    label = label,
                    returnInstallResultRequested = cleanIntent.getBooleanExtra(Intent.EXTRA_RETURN_RESULT, false),
                )
            }
        }
    }

    private fun buildUninstallRequest(
        intent: Intent,
        packageName: String?,
        callerUid: Int,
    ): ForegroundRequest {
        val pm = packageManager
        var label: String? = null
        var detail: String? = packageName
        var icon: Bitmap? = null
        if (!packageName.isNullOrBlank()) {
            runCatching {
                val packageInfo = pm.getPackageInfo(packageName, 0)
                val appInfo = packageInfo.applicationInfo
                if (appInfo != null) {
                    label = pm.getApplicationLabel(appInfo).toString()
                    icon = runCatching {
                        pm.getApplicationIcon(appInfo).toBitmap(96, 96)
                    }.getOrNull()
                }
                detail = packageInfo.versionName?.takeIf { it.isNotBlank() } ?: packageName
            }.onFailure {
                Timber.w(it, "Unable to load uninstall metadata for $packageName")
            }
        }
        return ForegroundRequest(
            type = ForegroundRequestType.UNINSTALL,
            intent = intent,
            callerUid = callerUid,
            packageName = packageName,
            label = label?.takeIf { it.isNotBlank() } ?: packageName ?: getString(R.string.uninstall),
            detail = detail,
            icon = icon,
        )
    }

    private fun activateRequest(
        request: ForegroundRequest,
        requestPermissionsBeforeStart: Boolean,
    ) {
        val reqId = request.id
        val currentRequest = sessionManager.getForegroundRequest(reqId) ?: return
        activeRequestId = reqId
        sessionManager.setActiveForegroundRequest(reqId)
        systemConfirmActive = false
        returnInstallResultRequested = currentRequest.returnInstallResultRequested
        resultAlreadyFinished = false

        job?.cancel()
        job = null

        val targetSession = if (currentRequest.started && currentRequest.sessionId != null) {
            sessionManager.getOrCreate(currentRequest.sessionId)
        } else {
            sessionManager.getOrCreate(null)
        }
        if (targetSession.id != currentRequest.sessionId) {
            sessionManager.updateForegroundRequest(reqId) { it.copy(sessionId = targetSession.id) }
        }
        targetSession.background(false)
        session = targetSession
        latestInstallResultProgress = null
        latestProgress = (targetSession.progress as? StateFlow<ProgressEntity>)?.value ?: ProgressEntity.Ready
        lastProgressAt = SystemClock.elapsedRealtime()
        startupTimedOut = false
        bindSessionCollectors(targetSession, reqId, systemConfirm = false)

        if (!currentRequest.started || latestProgress is ProgressEntity.Ready) {
            val start = { startRequest(reqId) }
            if (requestPermissionsBeforeStart) {
                requestPermissionsAndStart(start)
            } else {
                start()
            }
        }
    }

    private fun startRequest(requestId: String) {
        val request = sessionManager.getForegroundRequest(requestId) ?: return
        val currentSession = session ?: return
        sessionManager.updateForegroundRequest(requestId) { it.copy(started = true) }
        when (request.type) {
            ForegroundRequestType.UNINSTALL -> {
                val packageName = request.packageName
                    ?: request.intent.extractUninstallPackageName()
                if (packageName.isNullOrBlank()) {
                    Timber.e("Foreground uninstall request without package name.")
                    handleActiveRequestFinished(requestId)
                    return
                }
                currentSession.resolveUninstall(this, packageName, request.intent, request.callerUid)
            }

            ForegroundRequestType.INSTALL -> {
                currentSession.resolveInstall(this, request.intent, request.callerUid)
            }

            ForegroundRequestType.CONFIRMATION -> Unit
        }
    }

    private fun requestPermissionsAndStart(onGranted: () -> Unit) {
        if (intent.flags.hasFlag(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)) {
            Timber.d("requestPermissionsAndStart: Launched from history, skipping permission checks.")
            onGranted()
            return
        }
        permissionRequester.requestEssentialPermissions(
            onGranted = {
                Timber.d("All essential permissions are granted.")
                onGranted()
            },
            onDenied = { reason ->
                when (reason) {
                    PermissionType.NOTIFICATION -> {
                        Timber.w("Notification permission was denied.")
                        this.toast(R.string.enable_notification_hint)
                    }

                    PermissionType.STORAGE -> {
                        Timber.w("Storage permission was denied.")
                        this.toast(R.string.enable_storage_permission_hint)
                    }
                }
                closeCurrentRequest()
                cancelRemainingRequestsAfterPermissionDenial()
                finishWithInstallResultIfRequested()
            },
        )
    }

    private fun cancelRemainingRequestsAfterPermissionDenial() {
        val remaining = sessionManager.foregroundRequests.value
        if (remaining.isEmpty()) return
        remaining.forEach { sessionManager.removeForegroundRequest(it.id) }
        sessionManager.setActiveForegroundRequest(null)
        Timber.w("Permission denied; explicitly cancelled ${remaining.size} remaining queued request(s).")
        toast(getString(R.string.queue_requests_cancelled_permission_denied, remaining.size))
    }

    private fun closeCurrentRequest() {
        job?.cancel()
        job = null
        session?.close()
        session = null
        activeRequestId?.let { sessionManager.removeForegroundRequest(it) }
        activeRequestId = null
        sessionManager.setActiveForegroundRequest(null)
    }

    private fun restoreLegacySession(sessionId: String?, systemConfirm: Boolean) {
        job?.cancel()
        job = null
        val targetSession = sessionManager.getOrCreate(sessionId)
        targetSession.background(false)
        session = targetSession
        latestProgress = (targetSession.progress as? StateFlow<ProgressEntity>)?.value ?: ProgressEntity.Ready
        latestInstallResultProgress = null
        lastProgressAt = SystemClock.elapsedRealtime()
        startupTimedOut = false
        intent?.putExtra(KEY_INSTALLER_ID, targetSession.id)
        bindSessionCollectors(targetSession, requestId = null, systemConfirm = systemConfirm)
    }

    private fun recoverLegacySessionIntent(sessionId: String?, systemConfirm: Boolean) {
        restoreLegacySession(sessionId, systemConfirm)
        if (systemConfirm) return
        val currentSession = session ?: return
        val currentProgress = (currentSession.progress as? StateFlow<ProgressEntity>)?.value
            ?: ProgressEntity.Ready
        if (currentProgress !== ProgressEntity.Ready) return

        val recoveryIntent = intent
        if (recoveryIntent == null ||
            recoveryIntent.flags.hasFlag(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) ||
            !recoveryIntent.isRecoverableInstallIntent()
        ) {
            failLegacySessionRecovery()
            return
        }

        val snapshot = Intent(recoveryIntent).apply {
            removeExtra(KEY_INSTALLER_ID)
            removeExtra(ActivityContracts.KEY_UNINSTALLER_ID)
        }
        val callerUid = resolveRequestCallerUid()
        if (snapshot.isUninstallIntent()) {
            val packageName = snapshot.extractUninstallPackageName()
            if (packageName.isNullOrBlank()) {
                failLegacySessionRecovery()
                return
            }
            currentSession.resolveUninstall(this, packageName, snapshot, callerUid)
        } else {
            currentSession.resolveInstall(this, snapshot, callerUid)
        }
        Timber.d("Recovered Ready legacy session $sessionId by re-resolving original intent.")
    }

    private fun failLegacySessionRecovery() {
        Timber.w("Unable to recover the installation task; showing hint and finishing.")
        toast(R.string.installer_session_recovery_failed)
        session?.close()
        session = null
        activeRequestId = null
        sessionManager.setActiveForegroundRequest(null)
        startupTimedOut = false
        if (!isFinishing) finishWithInstallResultIfRequested()
    }

    private fun Intent.isRecoverableInstallIntent(): Boolean {
        if (isUninstallIntent()) {
            return !extractUninstallPackageName().isNullOrBlank()
        }
        val isInstallAction = action == Intent.ACTION_VIEW ||
            action == Intent.ACTION_INSTALL_PACKAGE ||
            action == Intent.ACTION_SEND ||
            action == Intent.ACTION_SEND_MULTIPLE
        val hasPayload = data != null || clipData != null || hasExtra(Intent.EXTRA_STREAM)
        return isInstallAction && (hasPayload || type != null)
    }

    private fun bindSessionCollectors(
        targetSession: InstallerSessionRepository,
        requestId: String?,
        systemConfirm: Boolean,
    ) {
        job?.cancel()
        val scope = CoroutineScope(Dispatchers.Main.immediate)
        job = scope.launch {
            launch {
                targetSession.progress.collect { progress ->
                    if (this@InstallerActivity.session !== targetSession) return@collect
                    Timber.d("[id=${targetSession.id}] Activity collected progress: ${progress::class.simpleName}")
                    latestProgress = progress
                    lastProgressAt = SystemClock.elapsedRealtime()
                    startupTimedOut = false
                    updateLatestInstallResultProgress(progress)
                    handleUnknownSourceInstallPermission(progress)
                    if (requestId != null) {
                        updateRequestMetadataFromSession(requestId, targetSession)
                    }

                    if (systemConfirmActive || systemConfirm) {
                        if (progress is ProgressEntity.Finish) {
                            handleSystemConfirmationFinished()
                        }
                        return@collect
                    }

                    if (batchRunning && requestId != null && batchCurrentId == requestId) {
                        if (handleBatchProgress(requestId, targetSession, progress)) {
                            return@collect
                        }
                    }

                    if (!batchRunning &&
                        shouldReturnInstallResult() &&
                        progress.isInstallTerminalResult()
                    ) {
                        Timber.d("[id=${targetSession.id}] Result-bound install terminal state detected. Returning result.")
                        removeForegroundRequestOnly(requestId)
                        finishWithInstallResultIfRequested(closeSession = true)
                        return@collect
                    }

                    if (progress is ProgressEntity.Finish) {
                        Timber.d("[id=${targetSession.id}] Finish progress detected.")
                        if (shouldReturnInstallResult()) {
                            removeForegroundRequestOnly(requestId)
                            finishWithInstallResultIfRequested()
                        } else {
                            handleActiveRequestFinished(requestId)
                        }
                    }
                }
            }
            launch {
                targetSession.background.collect { isBackground ->
                    if (this@InstallerActivity.session !== targetSession) return@collect
                    if (!isBackground) return@collect
                    Timber.d("[id=${targetSession.id}] Activity collected background: true")
                    if (launchSelfUnknownSourceSettingsIfNeeded()) {
                        Timber.d("[id=${targetSession.id}] Background request ignored while opening install source settings.")
                        targetSession.background(false)
                        return@collect
                    }
                    if (shouldReturnInstallResult()) {
                        Timber.d("[id=${targetSession.id}] Result-bound install is backgrounded. Waiting for final result.")
                        return@collect
                    }
                    if (batchRunning) {
                        return@collect
                    }
                    if (launchNextPendingConfirmation()) {
                        Timber.d("[id=${targetSession.id}] Background mode released foreground slot for deferred confirmation.")
                        return@collect
                    }
                    Timber.d("[id=${targetSession.id}] Background mode detected, continuing with queue.")
                    continueAfterBackgroundedSession(targetSession)
                }
            }
        }
    }

    private fun continueAfterBackgroundedSession(backgroundedSession: InstallerSessionRepository) {
        val finishedId = activeRequestId
        job?.cancel()
        job = null
        if (session === backgroundedSession) session = null
        finishedId?.let { sessionManager.removeForegroundRequest(it) }
        activeRequestId = null
        sessionManager.setActiveForegroundRequest(null)
        // The backgrounded session intentionally stays open; its notification/background work
        // continues in the service after it leaves the foreground queue.
        if (launchNextPendingConfirmation()) return
        val remaining = sessionManager.foregroundRequests.value
        if (remaining.isNotEmpty()) {
            Timber.d("Backgrounded foreground request; activating next queued request ${remaining.first().id}.")
            activateRequest(remaining.first(), requestPermissionsBeforeStart = true)
        } else {
            finishWithInstallResultIfRequested()
        }
    }

    private fun updateRequestMetadataFromSession(requestId: String, targetSession: InstallerSessionRepository) {
        val analysis = targetSession.analysisResults.firstOrNull() ?: return
        val app = analysis.appEntities.firstOrNull()?.app
        val base = app as? AppEntity.BaseEntity
        val label = base?.label?.takeIf { it.isNotBlank() }
            ?: app?.packageName
            ?: analysis.packageName
        val detail = base?.versionName?.takeIf { it.isNotBlank() }
        val icon = analysis.displayIcon
        val current = sessionManager.getForegroundRequest(requestId) ?: return
        if (current.packageName != analysis.packageName ||
            current.label != label ||
            current.detail != detail && detail != null ||
            icon != null && current.icon == null
        ) {
            sessionManager.updateForegroundRequest(requestId) { request ->
                request.copy(
                    packageName = analysis.packageName,
                    label = label,
                    detail = detail ?: request.detail,
                    icon = icon ?: request.icon,
                )
            }
        }
    }

    private fun handleBatchProgress(
        requestId: String,
        targetSession: InstallerSessionRepository,
        progress: ProgressEntity,
    ): Boolean {
        if (batchTransitionPending) return true

        when (progress) {
            is ProgressEntity.UninstallReady -> {
                if (batchAutoTriggered.add("$requestId:uninstall")) {
                    val packageName = targetSession.uninstallInfo.value?.packageName
                        ?: sessionManager.getForegroundRequest(requestId)?.packageName
                    if (packageName.isNullOrBlank()) {
                        scheduleBatchCompletion(false)
                        return true
                    }
                    targetSession.uninstall(packageName)
                }
            }

            is ProgressEntity.InstallAnalysedSuccess -> {
                if (targetSession.analysisResults.requiresManualInstallConfirmation(Build.VERSION.SDK_INT)) {
                    pauseBatchForManualConfirmation(targetSession)
                    return true
                }
                val mode = targetSession.config.installMode
                val handledAutomatically = (mode == InstallMode.AutoDialog ||
                    mode == InstallMode.AutoNotification) && targetSession.analysisResults.size == 1
                if (!handledAutomatically && batchAutoTriggered.add("$requestId:install")) {
                    targetSession.install(triggerAuth = true)
                }
            }

            else -> Unit
        }

        val isTerminal = progress.isBatchTerminalProgress()
        if (!isTerminal || batchTerminalHandled) return false
        batchTerminalHandled = true
        val success = when (progress) {
            is ProgressEntity.InstallSuccess, is ProgressEntity.UninstallSuccess -> true
            is ProgressEntity.InstallCompleted -> progress.results.isNotEmpty() && progress.results.all { it.success }
            is ProgressEntity.Finish -> latestInstallResultProgress?.isInstallSuccess() == true ||
                latestProgress is ProgressEntity.UninstallSuccess
            else -> false
        }
        scheduleBatchCompletion(success)
        return true
    }

    private fun pauseBatchForManualConfirmation(targetSession: InstallerSessionRepository) {
        Timber.d("[id=${targetSession.id}] Batch paused because the package requires manual confirmation.")
        batchRunning = false
        batchTransitionPending = false
        batchCurrentId = null
        batchTerminalHandled = false
        batchAutoTriggered.clear()
        targetSession.background(false)
        toast(R.string.queue_batch_paused_for_confirmation)
    }

    private fun ProgressEntity.isBatchTerminalProgress(): Boolean = this is ProgressEntity.InstallSuccess ||
        this is ProgressEntity.InstallCompleted ||
        this is ProgressEntity.InstallFailed ||
        this is ProgressEntity.InstallAnalysedFailed ||
        this is ProgressEntity.InstallAnalysedUnsupported ||
        this is ProgressEntity.InstallResolvedFailed ||
        this is ProgressEntity.UninstallSuccess ||
        this is ProgressEntity.UninstallFailed ||
        this is ProgressEntity.UninstallResolveFailed ||
        this is ProgressEntity.Finish

    private fun scheduleBatchCompletion(success: Boolean) {
        if (batchTransitionPending) return
        batchTransitionPending = true
        lifecycleScope.launch {
            completeCurrentBatchItem(success)
        }
    }

    private fun completeCurrentBatchItem(success: Boolean) {
        if (!batchRunning) {
            batchTransitionPending = false
            return
        }
        val completedId = batchCurrentId
        val oldSession = session
        job?.cancel()
        job = null
        session = null
        activeRequestId = null
        sessionManager.setActiveForegroundRequest(null)
        if (completedId != null) {
            sessionManager.removeForegroundRequest(completedId)
        }
        oldSession?.close()
        if (success) batchSuccessCount++ else batchFailureCount++
        batchCurrentId = null
        batchTerminalHandled = false
        lifecycleScope.launch {
            delay(120)
            batchTransitionPending = false
            startNextBatchItem()
        }
    }

    private fun startNextBatchItem() {
        if (!batchRunning) return
        while (batchIndex + 1 < batchIds.size) {
            batchIndex++
            val nextId = batchIds[batchIndex]
            val request = sessionManager.getForegroundRequest(nextId)
            if (request != null && request.type == batchType) {
                batchCurrentId = request.id
                batchTerminalHandled = false
                activateRequest(request, requestPermissionsBeforeStart = false)
                return
            }
        }
        finishBatch()
    }

    private fun finishBatch() {
        batchRunning = false
        batchTransitionPending = false
        batchCurrentId = null
        batchTerminalHandled = false
        toast(getString(R.string.queue_batch_result, batchSuccessCount, batchFailureCount))

        val remaining = sessionManager.foregroundRequests.value
        if (remaining.isNotEmpty()) {
            activateRequest(remaining.first(), requestPermissionsBeforeStart = true)
            return
        }
        activeRequestId = null
        session = null
        sessionManager.setActiveForegroundRequest(null)
        if (launchNextPendingConfirmation()) return
        if (!isFinishing) finish()
    }

    private fun startBatch(type: ForegroundRequestType, selectedIds: Set<String>) {
        if (batchRunning) return
        val ids = sessionManager.foregroundRequests.value
            .filter { it.type == type && it.id in selectedIds }
            .map { it.id }
        if (ids.isEmpty()) return
        batchRunning = true
        batchType = type
        batchIds = ids
        batchIndex = -1
        batchCurrentId = null
        batchSuccessCount = 0
        batchFailureCount = 0
        batchTerminalHandled = false
        batchTransitionPending = false
        batchAutoTriggered.clear()
        startNextBatchItem()
    }

    private fun selectRequest(requestId: String) {
        if (batchRunning) return
        if (requestId == activeRequestId && session != null) return
        val request = sessionManager.getForegroundRequest(requestId) ?: return
        activateRequest(request, requestPermissionsBeforeStart = true)
    }

    private fun handleActiveRequestFinished(requestId: String?) {
        if (batchRunning && activeRequestId == requestId) {
            if (!batchTerminalHandled) {
                batchTerminalHandled = true
                scheduleBatchCompletion(false)
            }
            return
        }
        val finishedId = requestId ?: activeRequestId
        if (finishedId != null) {
            sessionManager.removeForegroundRequest(finishedId)
        }
        job?.cancel()
        job = null
        session = null
        activeRequestId = null
        sessionManager.setActiveForegroundRequest(null)

        if (launchNextPendingConfirmation()) return
        val remaining = sessionManager.foregroundRequests.value
        if (remaining.isNotEmpty()) {
            activateRequest(remaining.first(), requestPermissionsBeforeStart = true)
        } else if (!isFinishing) {
            finishWithInstallResultIfRequested()
        }
    }

    private fun handleSystemConfirmationFinished() {
        if (launchNextPendingConfirmation()) return
        systemConfirmActive = false
        val pendingId = activeRequestId
        if (pendingId != null && sessionManager.getForegroundRequest(pendingId) != null) {
            handleActiveRequestFinished(pendingId)
            return
        }
        val remaining = sessionManager.foregroundRequests.value
        if (remaining.isNotEmpty()) {
            activateRequest(remaining.first(), requestPermissionsBeforeStart = true)
            return
        }
        if (!isFinishing) {
            finishWithInstallResultIfRequested()
        }
    }

    private fun removeForegroundRequestOnly(requestId: String?) {
        val id = requestId ?: activeRequestId ?: return
        sessionManager.removeForegroundRequest(id)
        if (activeRequestId == id) {
            activeRequestId = null
            sessionManager.setActiveForegroundRequest(null)
        }
    }

    private suspend fun recoverFromAndroid17SelfUpdate(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN) return false

        // WM Shell rebuilds the task base intent after an Android 17 package update, but it does
        // not preserve the original URI grants or ClipData. Intercept it before creating a session
        // so the incomplete VIEW/SEND intent is treated as completion instead of a new install.
        val platformReferrerPackage = platformLaunchReferrer()
            ?.takeIf { it.scheme == "android-app" }
            ?.host
        val recovered = selfUpdateRecoveryManager.consumeSystemUiRecovery(
            launchedFromUid = launchedFromUid,
            platformReferrerPackage = platformReferrerPackage,
            intentFlags = intent.flags,
        )
        if (!recovered) return false

        Timber.i("Redirecting InstallerActivity restored by SystemUI after self-update.")
        startActivity(SettingsActivity.createSelfUpdateRecoveryIntent(this))
        finishAndRemoveTask()
        return true
    }

    private fun checkPermissionsAndStartProcess() {
        if (intent.flags.hasFlag(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)) {
            Timber.d("checkPermissionsAndStartProcess: Launched from history, skipping permission checks.")
            if (latestProgress === ProgressEntity.Ready) {
                Timber.w("Session is still Ready after history launch; finishing.")
                session?.close()
                session = null
                activeRequestId = null
                sessionManager.setActiveForegroundRequest(null)
                startupTimedOut = false
                finishWithInstallResultIfRequested()
            }
            return
        }
        Timber.d("checkPermissionsAndStartProcess: Starting permission check flow.")
        permissionRequester.requestEssentialPermissions(
            onGranted = {
                Timber.d("All essential permissions are granted.")
                when (intent.action) {
                    PackageInstallerHidden.ACTION_CONFIRM_INSTALL,
                    PackageInstallerHidden.ACTION_CONFIRM_PERMISSIONS,
                    PackageInstallerHidden.ACTION_CONFIRM_PRE_APPROVAL,
                    -> resolveConfirm(intent, confirmCallerUid)

                    else -> {
                        Timber.d("checkPermissionsAndStartProcess: Dispatching resolveInstall")
                        session?.resolveInstall(this)
                    }
                }
            },
            onDenied = { reason ->
                when (reason) {
                    PermissionType.NOTIFICATION -> {
                        Timber.w("Notification permission was denied.")
                        this.toast(R.string.enable_notification_hint)
                    }

                    PermissionType.STORAGE -> {
                        Timber.w("Storage permission was denied.")
                        this.toast(R.string.enable_storage_permission_hint)
                    }
                }
                session?.close()
                finishWithInstallResultIfRequested()
            },
        )
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(KEY_INSTALLER_ID, session?.id)
        outState.putString(KEY_ACTIVE_REQUEST_ID, activeRequestId)
        outState.putBoolean(KEY_RETURN_INSTALL_RESULT_REQUESTED, returnInstallResultRequested)
        outState.putBoolean(KEY_RESULT_ALREADY_FINISHED, resultAlreadyFinished)
        outState.putInt(KEY_CONFIRM_CALLER_UID, confirmCallerUid)
        Timber.d("onSaveInstanceState: Saving id: ${session?.id}, request=$activeRequestId")
        super.onSaveInstanceState(outState)
    }

    override fun onNewIntent(intent: Intent) {
        Timber.d("onNewIntent: Received new intent.")
        if (AppConfig.isDebug && AppConfig.LEVEL == Level.UNSTABLE) {
            logIntentDetails("onNewIntent", intent)
        }

        val isSystemConfirmAction = intent.isSystemConfirmAction()
        val incomingCallerUid = if (isSystemConfirmAction) currentCallerUid() else Process.INVALID_UID

        super.onNewIntent(intent)

        if (isSystemConfirmAction) {
            val sysSessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
            if (sysSessionId != -1) {
                val currentSession = session
                val activeConfirmationId = currentSession?.confirmationState?.value?.sessionIdOrNull()
                val isOwnPlatformSession = currentSession != null &&
                    sysSessionId in currentSession.activePlatformSessionIds.value
                val shouldDefer = !isOwnPlatformSession &&
                    if (activeConfirmationId != null) {
                        activeConfirmationId != sysSessionId
                    } else {
                        latestProgress.isActiveInstallProgress()
                    }
                if (shouldDefer) {
                    sessionManager.enqueueForegroundConfirmation(
                        Intent(intent).apply { removeExtra(KEY_INSTALLER_ID) },
                        incomingCallerUid,
                    )
                    Timber.d("onNewIntent: Deferred platform confirmation $sysSessionId while session is active.")
                    return
                }

                this.intent = intent
                confirmCallerUid = incomingCallerUid
                systemConfirmActive = true
                val requestType = intent.confirmationRequestType()
                if (currentSession != null) {
                    Timber.d("onNewIntent: Sending confirm request to ACTIVE session [id=${currentSession.id}]")
                    currentSession.resolveConfirmInstall(this, sysSessionId, requestType, incomingCallerUid)
                } else {
                    Timber.d("onNewIntent: No active session found. Restoring for system confirm.")
                    restoreLegacySession(null, systemConfirm = true)
                    session?.resolveConfirmInstall(this, sysSessionId, requestType, incomingCallerUid)
                }
            } else {
                Timber.e("onNewIntent: ${intent.action} intent missing EXTRA_SESSION_ID")
                finishWithInstallResultIfRequested()
            }
            return
        }

        if (sessionFeedbackRejectsResultIntent(intent)) {
            return
        }

        if (isCurrentRequestStuck()) {
            Timber.w("onNewIntent: Replacing stalled foreground request $activeRequestId with new intent.")
            closeCurrentRequest()
            startupTimedOut = false
        }

        this.intent = intent
        val request = createForegroundRequest(intent)
        sessionManager.addForegroundRequest(request)
        Timber.d("onNewIntent: Added foreground request ${request.id} type=${request.type}")

        if (batchRunning) {
            Timber.d("onNewIntent: Batch is running; request queued without interrupting.")
            return
        }
        if (activeRequestId == null || session == null) {
            activateRequest(request, requestPermissionsBeforeStart = true)
        }
    }

    private fun sessionFeedbackRejectsResultIntent(newIntent: Intent): Boolean {
        val activeRequest = activeRequestId?.let { sessionManager.getForegroundRequest(it) }
        val currentWantsResult = activeRequest?.returnInstallResultRequested == true ||
            returnInstallResultRequested ||
            sessionManager.foregroundRequests.value.any { it.returnInstallResultRequested }
        val nextWantsResult = newIntent.getBooleanExtra(Intent.EXTRA_RETURN_RESULT, false)
        val hasForegroundWork = activeRequestId != null ||
            session != null ||
            batchRunning ||
            systemConfirmActive ||
            sessionManager.foregroundRequests.value.isNotEmpty()

        if (nextWantsResult && hasForegroundWork) {
            Timber.w("onNewIntent: Rejecting result-bound request while another foreground request is active.")
            toast(R.string.installer_result_pending)
            return true
        }
        if (currentWantsResult) {
            Timber.w("onNewIntent: Rejecting request while a result-bound request is active.")
            toast(R.string.installer_result_pending)
            return true
        }
        return false
    }

    override fun onStop() {
        super.onStop()

        if (BiometricAuthBridge.isAuthenticating) {
            Timber.d("onStop: Ignored background trigger due to active biometric authentication.")
            return
        }
        val powerManager = getSystemService(POWER_SERVICE) as PowerManager
        val isScreenOn = powerManager.isInteractive
        if (!isScreenOn) {
            Timber.d("onStop: Screen is turned off. Ignoring.")
            return
        }
        if (!isFinishing && !isChangingConfigurations && !isRequestingPermission) {
            session?.let { currentSession ->
                if (currentSession.closeRequested.value) {
                    Timber.d("onStop: Close already requested. Ignoring background trigger.")
                    return
                }
                val currentProgress = latestProgress
                if (currentProgress is ProgressEntity.InstallConfirming) {
                    val details = currentSession.confirmationDetails.value
                    if (details != null) {
                        if (!details.isCallerVerified) {
                            Timber.w("onStop: Closing unverified confirmation UI without rejecting.")
                            currentSession.close()
                            return
                        }
                        Timber.d("onStop: User left install confirmation. Denying system session ${details.sessionId}.")
                        currentSession.approveConfirmation(details.sessionId, false)
                    } else {
                        currentSession.close()
                    }
                    return
                }
                val isRunning = currentProgress is ProgressEntity.InstallResolving ||
                    currentProgress is ProgressEntity.InstallAnalysing ||
                    currentProgress is ProgressEntity.InstallPreparing ||
                    currentProgress is ProgressEntity.Installing ||
                    currentProgress is ProgressEntity.InstallingModule ||
                    currentProgress is ProgressEntity.UninstallResolving ||
                    currentProgress is ProgressEntity.Uninstalling
                if (isRunning) {
                    Timber.d("onStop: User left activity while running. Triggering background mode.")
                    currentSession.background(true)
                } else {
                    if (disableNotificationOnDismiss) {
                        currentSession.close()
                    } else {
                        currentSession.background(true)
                    }
                }
            }
        } else if (isRequestingPermission) {
            Timber.d("onStop: Ignored background trigger due to active permission request.")
            isRequestingPermission = false
        }
    }

    override fun onDestroy() {
        job?.cancel()
        job = null
        watchdogJob?.cancel()
        watchdogJob = null
        Timber.d("onDestroy: Activity is being destroyed. Job cancelled.")
        super.onDestroy()
    }

    private fun launchNextPendingConfirmation(): Boolean {
        val (nextIntent, callerUid) = sessionManager.takeNextForegroundConfirmation() ?: return false
        Timber.d("Launching deferred platform confirmation.")
        job?.cancel()
        job = null
        this.intent = nextIntent
        confirmCallerUid = callerUid
        systemConfirmActive = true
        activeRequestId = null
        sessionManager.setActiveForegroundRequest(null)
        returnInstallResultRequested = false
        resultAlreadyFinished = false
        restoreLegacySession(nextIntent.getStringExtra(KEY_INSTALLER_ID), systemConfirm = true)
        checkPermissionsAndStartProcess()
        return true
    }

    private fun ProgressEntity.isActiveInstallProgress(): Boolean = this is ProgressEntity.InstallResolving ||
        this is ProgressEntity.InstallResolvedFailed ||
        this is ProgressEntity.InstallResolveSuccess ||
        this is ProgressEntity.InstallPreparing ||
        this is ProgressEntity.InstallAnalysing ||
        this is ProgressEntity.InstallAnalysedFailed ||
        this is ProgressEntity.InstallAnalysedUnsupported ||
        this is ProgressEntity.InstallAnalysedSuccess ||
        this is ProgressEntity.InstallConfirming ||
        this is ProgressEntity.InstallWaitingUnknownSource ||
        this is ProgressEntity.Installing ||
        this is ProgressEntity.InstallCompleted ||
        this is ProgressEntity.InstallFailed ||
        this is ProgressEntity.InstallSuccess ||
        this is ProgressEntity.InstallingModule ||
        this is ProgressEntity.UninstallResolving ||
        this is ProgressEntity.UninstallReady ||
        this is ProgressEntity.Uninstalling ||
        this is ProgressEntity.UninstallSuccess ||
        this is ProgressEntity.UninstallFailed ||
        this is ProgressEntity.UninstallResolveFailed

    private fun resolveConfirm(intent: Intent, callerUid: Int) {
        val sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        if (sessionId == -1) {
            Timber.e("${intent.action} intent missing EXTRA_SESSION_ID")
            finishWithInstallResultIfRequested()
            return
        }
        val requestType = intent.confirmationRequestType()
        Timber.d("Dispatching resolveConfirmInstall for session $sessionId, type=$requestType")
        session?.resolveConfirmInstall(this, sessionId, requestType, callerUid)
    }

    private fun launchedFromUidCompat(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        Api34Impl.launchedFromUid(this)
    } else {
        Process.INVALID_UID
    }

    private fun currentCallerUid(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        Api35Impl.currentCallerUid(this)
    } else {
        Process.INVALID_UID
    }

    private fun handleUnknownSourceInstallPermission(progress: ProgressEntity) {
        if (progress !is ProgressEntity.InstallWaitingUnknownSource) {
            unknownSourceSettingsLaunchedForFailure = false
            return
        }
        if (unknownSourceSettingsLaunchedForFailure) return
        unknownSourceSettingsLaunchedForFailure = true
        launchUnknownSourceSettings()
    }

    private fun launchSelfUnknownSourceSettingsIfNeeded(): Boolean {
        val currentSession = session ?: return false
        if (currentSession.config.authorizer != Authorizer.None) return false
        if (deviceCapabilityProvider.isSystemApp) return false
        if (packageManager.canRequestPackageInstalls()) return false
        launchUnknownSourceSettings()
        return true
    }

    /** Only no-privilege installs need this permission, so it is always requested for this app. */
    fun launchUnknownSourceSettings() {
        if (isRequestingPermission) {
            Timber.d("Unknown source settings request already active. Ignoring duplicate launch.")
            return
        }
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
            .setData("package:$packageName".toUri())
        isRequestingPermission = true
        runCatching {
            unknownSourceSettingsLauncher.launch(intent)
        }.onFailure { error ->
            isRequestingPermission = false
            unknownSourceSettingsLaunchedForFailure = false
            Timber.e(error, "Failed to launch unknown source settings")
        }
    }

    private fun Intent.isSystemConfirmAction(): Boolean = action == PackageInstallerHidden.ACTION_CONFIRM_INSTALL ||
        action == PackageInstallerHidden.ACTION_CONFIRM_PERMISSIONS ||
        action == PackageInstallerHidden.ACTION_CONFIRM_PRE_APPROVAL

    private fun Intent.isUninstallIntent(): Boolean =
        getBooleanExtra(ActivityContracts.EXTRA_UNINSTALL_REQUEST, false) ||
            action == Intent.ACTION_DELETE ||
            action == Intent.ACTION_UNINSTALL_PACKAGE ||
            action == Intent.ACTION_SHOW_APP_INFO

    private fun Intent.extractUninstallPackageName(): String? {
        if (action == Intent.ACTION_SHOW_APP_INFO) {
            return getStringExtra(Intent.EXTRA_PACKAGE_NAME)
        }
        getStringExtra(EXTRA_PACKAGE_NAME)?.let { if (it.isNotBlank()) return it }
        @Suppress("DEPRECATION")
        val isUninstallAction = action == Intent.ACTION_UNINSTALL_PACKAGE || action == Intent.ACTION_DELETE
        if (!isUninstallAction) return null
        return data?.schemeSpecificPart
    }

    private fun Intent.confirmationRequestType(): ConfirmationRequestType = when (action) {
        PackageInstallerHidden.ACTION_CONFIRM_PERMISSIONS -> ConfirmationRequestType.PERMISSIONS
        PackageInstallerHidden.ACTION_CONFIRM_PRE_APPROVAL -> ConfirmationRequestType.PRE_APPROVAL
        else -> ConfirmationRequestType.INSTALL
    }

    private fun updateLatestInstallResultProgress(progress: ProgressEntity) {
        if (progress.isInstallTerminalResult()) {
            latestInstallResultProgress = progress
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private object Api34Impl {
        fun launchedFromUid(activity: InstallerActivity): Int = runCatching { activity.launchedFromUid }.getOrDefault(Process.INVALID_UID)
    }

    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    private object Api35Impl {
        fun currentCallerUid(activity: InstallerActivity): Int = runCatching { activity.currentCaller.uid }.getOrDefault(Process.INVALID_UID)
    }

    private fun updateReturnResultStateFromIntent(intent: Intent) {
        returnInstallResultRequested = intent.getBooleanExtra(Intent.EXTRA_RETURN_RESULT, false)
        resultAlreadyFinished = false
    }

    private fun shouldReturnInstallResult(): Boolean = returnInstallResultRequested

    private fun finishWithInstallResultIfRequested(closeSession: Boolean = false) {
        if (resultAlreadyFinished) return
        resultAlreadyFinished = true

        if (shouldReturnInstallResult()) {
            val progress = latestInstallResultProgress
            when {
                progress.isInstallSuccess() -> {
                    val result = Intent().putExtra(
                        IntentHidden.EXTRA_INSTALL_RESULT,
                        PackageManagerHidden.INSTALL_SUCCEEDED,
                    )
                    setResult(RESULT_OK, result)
                }

                progress.isInstallFailure() -> {
                    val result = Intent().putExtra(
                        IntentHidden.EXTRA_INSTALL_RESULT,
                        installFailureLegacyCode(progress),
                    )
                    setResult(RESULT_FIRST_USER, result)
                }

                else -> setResult(RESULT_CANCELED)
            }
        }

        if (closeSession) {
            session?.close()
        }
        if (!isFinishing) finish()
    }

    private fun ProgressEntity.isInstallTerminalResult(): Boolean = this is ProgressEntity.InstallSuccess ||
        this is ProgressEntity.InstallCompleted ||
        this is ProgressEntity.InstallFailed ||
        this is ProgressEntity.InstallAnalysedFailed ||
        this is ProgressEntity.InstallAnalysedUnsupported ||
        this is ProgressEntity.InstallResolvedFailed

    private fun ProgressEntity?.isInstallSuccess(): Boolean = this is ProgressEntity.InstallSuccess ||
        (this is ProgressEntity.InstallCompleted && results.isNotEmpty() && results.all { it.success })

    private fun ProgressEntity?.isInstallFailure(): Boolean = this is ProgressEntity.InstallFailed ||
        this is ProgressEntity.InstallAnalysedFailed ||
        this is ProgressEntity.InstallAnalysedUnsupported ||
        this is ProgressEntity.InstallResolvedFailed ||
        (this is ProgressEntity.InstallCompleted && results.isNotEmpty() && !results.all { it.success })

    private fun installFailureLegacyCode(progress: ProgressEntity?): Int = (session?.error as? InstallException)?.errorType?.legacyCode
        ?: (
            (progress as? ProgressEntity.InstallCompleted)
                ?.results
                ?.firstNotNullOfOrNull { (it.error as? InstallException)?.errorType?.legacyCode }
            )
        ?: PackageManagerHidden.INSTALL_FAILED_INTERNAL_ERROR

    private fun cancelStartupAndAdvance() {
        Timber.d("Cancelling startup/loading state and advancing.")
        closeCurrentRequest()
        startupTimedOut = false
        if (launchNextPendingConfirmation()) return
        val remaining = sessionManager.foregroundRequests.value
        if (remaining.isNotEmpty()) {
            activateRequest(remaining.first(), requestPermissionsBeforeStart = true)
        } else if (!isFinishing) {
            finishWithInstallResultIfRequested()
        }
    }

    private fun startStartupWatchdog() {
        watchdogJob?.cancel()
        watchdogJob = lifecycleScope.launch {
            while (isActive) {
                delay(1_000)
                val currentSession = session
                if (currentSession == null) {
                    startupTimedOut = false
                    continue
                }
                if (isBackgroundOrNotificationMode(currentSession) || !latestProgress.isStartupProgress()) {
                    startupTimedOut = false
                    continue
                }
                if (SystemClock.elapsedRealtime() - lastProgressAt >= STARTUP_STALL_TIMEOUT_MS) {
                    if (!startupTimedOut) {
                        Timber.w("Installation startup has made no progress for ${STARTUP_STALL_TIMEOUT_MS}ms.")
                    }
                    startupTimedOut = true
                }
            }
        }
    }

    private fun isCurrentRequestStuck(): Boolean {
        if (batchRunning || systemConfirmActive) return false
        val currentSession = session ?: return false
        if (isBackgroundOrNotificationMode(currentSession)) return false
        if (!latestProgress.isStartupProgress()) return false
        return startupTimedOut ||
            SystemClock.elapsedRealtime() - lastProgressAt >= STARTUP_STALL_TIMEOUT_MS
    }

    private fun isBackgroundOrNotificationMode(targetSession: InstallerSessionRepository): Boolean {
        val isBackground = (targetSession.background as? StateFlow<Boolean>)?.value == true
        if (isBackground) return true
        return targetSession.config.installMode == InstallMode.Notification ||
            targetSession.config.installMode == InstallMode.AutoNotification
    }

    private fun ProgressEntity.isStartupProgress(): Boolean = this === ProgressEntity.Ready ||
        this is ProgressEntity.InstallResolving ||
        this is ProgressEntity.InstallResolveSuccess ||
        this is ProgressEntity.InstallPreparing ||
        this is ProgressEntity.InstallAnalysing ||
        this is ProgressEntity.UninstallResolving ||
        this is ProgressEntity.UnarchiveResolving

    private fun showContent() {
        setContent {
            val currentSession = session ?: return@setContent
            val requests by sessionManager.foregroundRequests.collectAsState()
            val managerActiveId by sessionManager.activeForegroundRequestId.collectAsState()
            val background by currentSession.background.collectAsState(false)
            val progress by currentSession.progress.collectAsState(ProgressEntity.Ready)

            if (background || progress is ProgressEntity.Finish) {
                return@setContent
            }

            if (progress.isStartupProgress()) {
                InstallerStartupLoadingOverlay(
                    timedOut = startupTimedOut,
                    onCancel = ::cancelStartupAndAdvance,
                )
                return@setContent
            }

            val queueHost = if (systemConfirmActive || batchRunning) {
                null
            } else {
                ForegroundQueueHost(
                    state = ForegroundQueueUiState(
                        requests = requests,
                        activeRequestId = managerActiveId ?: activeRequestId,
                        batchRunning = batchRunning,
                    ),
                    actions = ForegroundQueueUiActions(
                        onSelectRequest = ::selectRequest,
                        onBatchExecute = ::startBatch,
                    ),
                )
            }
            InstallerActivityContent(
                session = currentSession,
                themeStateProvider = themeStateProvider,
                queueHost = queueHost,
            )
        }
    }

    private fun logIntentDetails(tag: String, intent: Intent?) {
        if (intent == null) {
            Timber.d("$tag: Intent is null")
            return
        }
        Timber.d("$tag: Action: ${intent.action}")
        Timber.d("$tag: Data: ${intent.dataString}")
        Timber.d("$tag: Type: ${intent.type}")
        Timber.d("$tag: Flags: ${Integer.toHexString(intent.flags)}")
        intent.extras?.let { extras ->
            for (key in extras.keySet()) {
                val value =
                    @Suppress("DEPRECATION")
                    extras.get(key)
                Timber.d("$tag: Extra: $key = $value")
            }
        }
    }
}
