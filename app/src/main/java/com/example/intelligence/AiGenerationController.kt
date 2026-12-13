package com.example.intelligence

import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Collections
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

enum class GenerationLifecycleState {
    IDLE,
    PREPARING,
    GENERATING,
    COMPLETED,
    FAILED,
    CANCELLED,
    TIMED_OUT;

    val isActive: Boolean
        get() = this == PREPARING || this == GENERATING

    val isTerminal: Boolean
        get() = this == COMPLETED || this == FAILED || this == CANCELLED || this == TIMED_OUT
}

enum class EngineKind {
    NONE,
    ONLINE_STANDARD,
    ONLINE_BACKUP,
    OFFLINE_LOCAL,
    TOOL_LOCAL
}

data class ActiveGenerationSnapshot(
    val lifecycle: GenerationLifecycleState = GenerationLifecycleState.IDLE,
    val requestId: String? = null,
    val conversationId: String? = null,
    val engineKind: EngineKind = EngineKind.NONE,
    val statusText: String = "",
    val streamingText: String = "",
    val startedAtMs: Long = 0L,
    val firstTokenAtMs: Long = 0L
) {
    val isGenerating: Boolean
        get() = lifecycle.isActive
}

class GenerationSessionHandle internal constructor(
    val requestId: String,
    val conversationId: String,
    val startedAtMs: Long,
    private val controller: AiGenerationController
) {
    private val terminalCommitted = AtomicBoolean(false)
    private var firstTokenRecorded = false

    fun isCurrent(): Boolean = controller.isSessionCurrent(requestId) && !terminalCommitted.get()

    fun attachJob(job: Job) {
        controller.attachJobIfCurrent(requestId, job)
    }

    fun onStatus(status: String) {
        if (!isCurrent()) return
        controller.updateStatus(requestId, status)
    }

    fun onEngineSelected(engineMode: String) {
        if (!isCurrent()) return
        controller.updateEngine(requestId, engineModeToKind(engineMode))
    }

    fun onTokenChunk(fullTextSoFar: String, engineMode: String): Boolean {
        if (!controller.isSessionCurrent(requestId) || terminalCommitted.get()) {
            controller.diagnostics.recordPostCompletionChunkBlocked("controller_token")
            return false
        }
        val isFirst = !firstTokenRecorded
        if (isFirst) {
            firstTokenRecorded = true
        }
        controller.updateStreaming(
            requestId = requestId,
            fullTextSoFar = fullTextSoFar,
            engineKind = engineModeToKind(engineMode),
            isFirstToken = isFirst
        )
        return true
    }

    fun tryCommitCompleted(): Boolean {
        if (!terminalCommitted.compareAndSet(false, true)) {
            controller.diagnostics.recordDuplicateBlocked("double_complete_commit")
            return false
        }
        return controller.finishTerminal(
            requestId = requestId,
            terminalState = GenerationLifecycleState.COMPLETED
        )
    }

    fun tryCommitFailed(timedOut: Boolean = false): Boolean {
        if (!terminalCommitted.compareAndSet(false, true)) {
            controller.diagnostics.recordDuplicateBlocked("double_fail_commit")
            return false
        }
        val state = if (timedOut) GenerationLifecycleState.TIMED_OUT else GenerationLifecycleState.FAILED
        return controller.finishTerminal(requestId = requestId, terminalState = state)
    }

    fun tryCommitCancelled(): Boolean {
        if (!terminalCommitted.compareAndSet(false, true)) {
            return false
        }
        return controller.finishTerminal(
            requestId = requestId,
            terminalState = GenerationLifecycleState.CANCELLED
        )
    }

    companion object {
        fun engineModeToKind(engineMode: String): EngineKind = when {
            engineMode.startsWith("Offline", ignoreCase = true) -> EngineKind.OFFLINE_LOCAL
            engineMode.contains("Backup", ignoreCase = true) ||
                engineMode.contains("Server", ignoreCase = true) -> EngineKind.ONLINE_BACKUP
            engineMode.equals("Standard", ignoreCase = true) -> EngineKind.ONLINE_STANDARD
            else -> EngineKind.TOOL_LOCAL
        }
    }
}

/**
 * Single source of truth for AI generation lifecycle on client/ViewModel side:
 * - Guarantees at most one active request at any instant.
 * - Rejects concurrent duplicate dispatches & post-completion callbacks/chunks.
 * - Supports safe cancellation with synchronous requestId invalidation.
 */
class AiGenerationController(
    internal val diagnostics: AiPerformanceDiagnostics = AiPerformanceDiagnostics.shared,
    private val clockMillis: () -> Long = System::currentTimeMillis
) {
    private val stateLock = Any()
    private val activeJobRef = AtomicReference<Job?>(null)
    private val _snapshot = MutableStateFlow(ActiveGenerationSnapshot())
    val snapshot: StateFlow<ActiveGenerationSnapshot> = _snapshot.asStateFlow()

    private val completedIds: MutableSet<String> = Collections.newSetFromMap(
        object : LinkedHashMap<String, Boolean>(64, 0.75f, false) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>): Boolean = size > 64
        }
    )

    fun startSession(
        conversationId: String,
        initialStatus: String = "Sending...",
        dedupeKey: String? = null
    ): GenerationSessionHandle? {
        synchronized(stateLock) {
            val current = _snapshot.value
            if (current.lifecycle.isActive) {
                diagnostics.recordDuplicateBlocked("concurrent_active_session")
                return null
            }
            if (!dedupeKey.isNullOrBlank() && completedIds.contains(dedupeKey)) {
                diagnostics.recordDuplicateBlocked("duplicate_idempotency_key")
                return null
            }
            val requestId = dedupeKey?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
            val now = clockMillis()
            _snapshot.value = ActiveGenerationSnapshot(
                lifecycle = GenerationLifecycleState.PREPARING,
                requestId = requestId,
                conversationId = conversationId,
                engineKind = EngineKind.NONE,
                statusText = initialStatus,
                streamingText = "",
                startedAtMs = now,
                firstTokenAtMs = 0L
            )
            return GenerationSessionHandle(
                requestId = requestId,
                conversationId = conversationId,
                startedAtMs = now,
                controller = this
            )
        }
    }

    internal fun attachJobIfCurrent(requestId: String, job: Job) {
        synchronized(stateLock) {
            if (_snapshot.value.requestId == requestId && _snapshot.value.lifecycle.isActive) {
                val previous = activeJobRef.getAndSet(job)
                if (previous != null && previous !== job && previous.isActive) {
                    previous.cancel()
                }
            } else {
                job.cancel()
            }
        }
    }

    fun isSessionCurrent(requestId: String): Boolean {
        val current = _snapshot.value
        return current.requestId == requestId && current.lifecycle.isActive
    }

    fun markGenerating(requestId: String, statusText: String = "Thinking...") {
        synchronized(stateLock) {
            val current = _snapshot.value
            if (current.requestId != requestId || !current.lifecycle.isActive) return
            _snapshot.value = current.copy(
                lifecycle = GenerationLifecycleState.GENERATING,
                statusText = statusText
            )
        }
    }

    internal fun updateStatus(requestId: String, statusText: String) {
        synchronized(stateLock) {
            val current = _snapshot.value
            if (current.requestId != requestId || !current.lifecycle.isActive) return
            _snapshot.value = current.copy(
                lifecycle = GenerationLifecycleState.GENERATING,
                statusText = statusText
            )
        }
    }

    internal fun updateEngine(requestId: String, engineKind: EngineKind) {
        synchronized(stateLock) {
            val current = _snapshot.value
            if (current.requestId != requestId || !current.lifecycle.isActive) return
            _snapshot.value = current.copy(engineKind = engineKind)
        }
    }

    internal fun updateStreaming(
        requestId: String,
        fullTextSoFar: String,
        engineKind: EngineKind,
        isFirstToken: Boolean
    ) {
        synchronized(stateLock) {
            val current = _snapshot.value
            if (current.requestId != requestId || !current.lifecycle.isActive) return
            _snapshot.value = current.copy(
                lifecycle = GenerationLifecycleState.GENERATING,
                engineKind = engineKind,
                statusText = if (fullTextSoFar.isNotBlank()) "" else current.statusText,
                streamingText = fullTextSoFar,
                firstTokenAtMs = if (isFirstToken && current.firstTokenAtMs == 0L) {
                    clockMillis()
                } else {
                    current.firstTokenAtMs
                }
            )
        }
    }

    internal fun finishTerminal(
        requestId: String,
        terminalState: GenerationLifecycleState
    ): Boolean {
        synchronized(stateLock) {
            val current = _snapshot.value
            if (current.requestId != requestId || current.lifecycle.isTerminal) {
                return false
            }
            completedIds.add(requestId)
            activeJobRef.set(null)
            _snapshot.value = current.copy(
                lifecycle = terminalState,
                statusText = "",
                streamingText = ""
            )
            return true
        }
    }

    fun cancelActive(reason: String = "user_stop"): Job? {
        val jobToCancel: Job?
        synchronized(stateLock) {
            val current = _snapshot.value
            jobToCancel = activeJobRef.getAndSet(null)
            if (current.requestId != null) {
                completedIds.add(current.requestId)
            }
            if (current.lifecycle.isActive) {
                diagnostics.recordCancelled(reason)
            }
            _snapshot.value = current.copy(
                lifecycle = GenerationLifecycleState.CANCELLED,
                requestId = null,
                statusText = "",
                streamingText = ""
            )
        }
        jobToCancel?.cancel()
        return jobToCancel
    }

    fun resetToIdle() {
        cancelActive("reset_idle")
        synchronized(stateLock) {
            _snapshot.value = ActiveGenerationSnapshot()
        }
    }
}
