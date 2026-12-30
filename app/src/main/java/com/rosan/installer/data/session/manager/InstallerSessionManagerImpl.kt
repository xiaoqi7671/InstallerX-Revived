// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2025-2026 InstallerX Revived contributors
package com.rosan.installer.data.session.manager

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.rosan.installer.data.session.repository.InstallerSessionRepositoryImpl
import com.rosan.installer.domain.session.model.ForegroundRequest
import com.rosan.installer.domain.session.repository.InstallerSessionManager
import com.rosan.installer.domain.session.repository.InstallerSessionRepository
import com.rosan.installer.framework.service.InstallerService
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import timber.log.Timber

/**
 * Manager class responsible for controlling the lifecycle of InstallerRepo instances.
 * Managed as a Singleton by Koin.
 */
class InstallerSessionManagerImpl(private val context: Context) : InstallerSessionManager {

    // Thread-safe map to store active installer sessions
    private val sessions = ConcurrentHashMap<String, InstallerSessionRepositoryImpl>()

    private val _foregroundRequests = MutableStateFlow<List<ForegroundRequest>>(emptyList())
    override val foregroundRequests: StateFlow<List<ForegroundRequest>> = _foregroundRequests.asStateFlow()

    private val _activeForegroundRequestId = MutableStateFlow<String?>(null)
    override val activeForegroundRequestId: StateFlow<String?> = _activeForegroundRequestId.asStateFlow()

    // Platform confirmations stay separate: they are bound to a platform session and are never
    // offered to the batch install/uninstall UI.
    private val foregroundConfirmationQueue = ArrayDeque<Pair<Intent, Int>>()

    /**
     * Retrieves an existing session or creates a new one.
     */
    override fun getOrCreate(id: String?): InstallerSessionRepository {
        id?.let { existingId ->
            sessions[existingId]?.let {
                Timber.d("InstallerSessionManager: Returning existing session for id: $existingId")
                return it
            }
        }

        val newId = id ?: UUID.randomUUID().toString()
        Timber.d("InstallerSessionManager: Creating new session with id: $newId")

        // Define cleanup action: remove from map when session closes
        val onCloseAction: () -> Unit = {
            remove(newId)
        }

        val repo = InstallerSessionRepositoryImpl(
            id = newId,
            onClose = onCloseAction,
        )
        sessions[newId] = repo

        // Ensure Service is running and aware of this session
        startService(newId)
        return repo
    }

    fun get(id: String): InstallerSessionRepositoryImpl? = sessions[id]

    /**
     * Returns a snapshot of all active sessions.
     * Crucial for the Service to restore handlers if the process was restarted.
     */
    fun getAllSessions(): List<InstallerSessionRepositoryImpl> = sessions.values.toList()

    override fun addForegroundRequest(request: ForegroundRequest) {
        _foregroundRequests.update { current ->
            if (current.any { it.id == request.id }) current else current + request
        }
        Timber.d(
            "InstallerSessionManager: Foreground request added id=${request.id} type=${request.type} " +
                "pending=${_foregroundRequests.value.size}",
        )
    }

    override fun getForegroundRequest(id: String): ForegroundRequest? =
        _foregroundRequests.value.firstOrNull { it.id == id }

    override fun updateForegroundRequest(id: String, update: (ForegroundRequest) -> ForegroundRequest) {
        _foregroundRequests.update { current ->
            val index = current.indexOfFirst { it.id == id }
            if (index < 0) return@update current
            val old = current[index]
            val next = update(old)
            if (next == old) current else current.toMutableList().also { it[index] = next }
        }
    }

    override fun removeForegroundRequest(id: String): ForegroundRequest? {
        var removed: ForegroundRequest? = null
        _foregroundRequests.update { current ->
            val index = current.indexOfFirst { it.id == id }
            if (index < 0) return@update current
            removed = current[index]
            current.toMutableList().also { it.removeAt(index) }
        }
        removed?.let {
            Timber.d("InstallerSessionManager: Foreground request removed id=$id pending=${_foregroundRequests.value.size}")
        }
        return removed
    }

    override fun setActiveForegroundRequest(id: String?) {
        _activeForegroundRequestId.value = id
        Timber.d("InstallerSessionManager: Active foreground request id=$id")
    }

    override fun enqueueForegroundConfirmation(intent: Intent, callerUid: Int) {
        synchronized(foregroundConfirmationQueue) {
            foregroundConfirmationQueue.addLast(Intent(intent) to callerUid)
            Timber.d(
                "InstallerSessionManager: Confirmation deferred. " +
                    "Pending count=${foregroundConfirmationQueue.size}",
            )
        }
    }

    override fun takeNextForegroundConfirmation(): Pair<Intent, Int>? = synchronized(foregroundConfirmationQueue) {
        foregroundConfirmationQueue.removeFirstOrNull()?.also {
            Timber.d(
                "InstallerSessionManager: Confirmation dequeued. " +
                    "Pending count=${foregroundConfirmationQueue.size}",
            )
        }
    }

    /**
     * Removes a session from the manager.
     * This should usually be called by the session's onClose callback.
     */
    private fun remove(id: String) {
        if (sessions.remove(id) != null) {
            Timber.d("InstallerSessionManager: Session $id removed from memory.")
        }
    }

    /**
     * Starts the foreground service to ensure execution context exists.
     */
    private fun startService(id: String) {
        val intent = Intent(context, InstallerService::class.java).apply {
            action = InstallerService.Action.Ready.value
            putExtra(InstallerService.EXTRA_ID, id)
        }
        // Using startForegroundService ensures the service promotes itself quickly
        ContextCompat.startForegroundService(context, intent)
    }
}
