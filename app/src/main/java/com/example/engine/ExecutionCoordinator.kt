package com.example.engine

import com.example.protocol.CommandAction
import com.example.protocol.CommandError
import com.example.protocol.CommandRequest
import com.example.protocol.CommandResponse
import com.example.protocol.CommandSource
import com.example.protocol.CommandStatus
import com.example.protocol.ErrorCode
import java.util.LinkedHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

enum class CoordinatorPhase {
  IDLE,
  AWAITING_APPROVAL,
  RUNNING,
}

data class PendingApproval(
  val requestId: String,
  val source: CommandSource,
  val sourceOrigin: String,
  val action: CommandAction,
  val targetSummary: String,
  val fillTextPreview: String?,
  val payloadHash: String,
  val createdElapsedMs: Long,
  val expiresAtElapsedMs: Long,
  val remainingSeconds: Int,
)

data class AutomationResultSnapshot(
  val requestId: String,
  val action: CommandAction,
  val status: CommandStatus,
  val source: CommandSource,
  val timestampIso: String,
  val durationMs: Long,
  val summary: String,
  val rawJson: String,
)

/**
 * Shared command execution coordinator implementing the single-execution lock,
 * 30s approval gate, 90s total job TTL, session/foreground guards, idempotency,
 * cancellation, and redacted activity logging.
 */
class ExecutionCoordinator(
  private val webExecutor: WebExecutor,
  private val sessionManager: SessionManager,
  private val historyStore: ActivityHistoryStore,
  private val clock: ClockProvider = SystemClockProvider,
  private val connectedModeSupported: Boolean,
  private val approvalTimeoutMs: Long = DEFAULT_APPROVAL_TIMEOUT_MS,
  private val jobTtlMs: Long = DEFAULT_JOB_TTL_MS,
) {
  private data class RecordedExecution(
    val payloadHash: String,
    val response: CommandResponse,
  )

  private sealed interface ApprovalDecision {
    data object AllowOnce : ApprovalDecision
    data class Rejected(val status: CommandStatus, val code: ErrorCode, val message: String) :
      ApprovalDecision
  }

  private val _phase = MutableStateFlow(CoordinatorPhase.IDLE)
  val phase: StateFlow<CoordinatorPhase> = _phase.asStateFlow()

  private val _pendingApproval = MutableStateFlow<PendingApproval?>(null)
  val pendingApproval: StateFlow<PendingApproval?> = _pendingApproval.asStateFlow()

  private val _lastAutomationResult = MutableStateFlow<AutomationResultSnapshot?>(null)
  val lastAutomationResult: StateFlow<AutomationResultSnapshot?> =
    _lastAutomationResult.asStateFlow()

  private val completedByRequestId =
    object : LinkedHashMap<String, RecordedExecution>(MAX_RECORDED_IDS, 0.75f, true) {
      override fun removeEldestEntry(
        eldest: MutableMap.MutableEntry<String, RecordedExecution>?,
      ): Boolean = size > MAX_RECORDED_IDS
    }

  @Volatile private var isForeground: Boolean = false
  @Volatile private var activeRequestId: String? = null
  @Volatile private var activeSource: CommandSource? = null
  private var approvalDeferred: CompletableDeferred<ApprovalDecision>? = null
  private var activeJobCancelReason: Pair<ErrorCode, String>? = null

  fun setForeground(foreground: Boolean) {
    isForeground = foreground
    if (!foreground) {
      cancelPendingAndActive(
        status = CommandStatus.CANCELLED,
        code = ErrorCode.NOT_FOREGROUND,
        message = "App moved to background during external command.",
        cancelRelayOrExternalOnly = true,
      )
    }
  }

  fun isForeground(): Boolean = isForeground

  fun onUserStoppedSession() {
    sessionManager.stopSession()
    cancelPendingAndActive(
      status = CommandStatus.CANCELLED,
      code = ErrorCode.SESSION_REVOKED,
      message = "Session stopped by owner.",
      cancelRelayOrExternalOnly = true,
    )
  }

  fun approvePending(requestId: String, payloadHash: String): Boolean {
    synchronized(this) {
      val pending = _pendingApproval.value ?: return false
      if (pending.requestId != requestId || pending.payloadHash != payloadHash) {
        return false
      }
      if (clock.elapsedRealtimeMs() >= pending.expiresAtElapsedMs) {
        approvalDeferred?.complete(
          ApprovalDecision.Rejected(
            CommandStatus.EXPIRED,
            ErrorCode.EXPIRED,
            "Approval request expired.",
          )
        )
        return false
      }
      return approvalDeferred?.complete(ApprovalDecision.AllowOnce) == true
    }
  }

  fun denyPending(requestId: String? = null) {
    synchronized(this) {
      val pending = _pendingApproval.value ?: return
      if (requestId != null && pending.requestId != requestId) return
      approvalDeferred?.complete(
        ApprovalDecision.Rejected(
          CommandStatus.DENIED,
          ErrorCode.USER_DENIED,
          "Owner denied the external request.",
        )
      )
    }
  }

  fun cancelRequestById(
    requestId: String,
    code: ErrorCode = ErrorCode.CANCELLED,
    message: String = "Job cancelled by controller.",
  ): Boolean {
    synchronized(this) {
      if (activeRequestId != requestId) return false
      val deferred = approvalDeferred
      if (deferred != null && !deferred.isCompleted) {
        deferred.complete(ApprovalDecision.Rejected(CommandStatus.CANCELLED, code, message))
      } else {
        activeJobCancelReason = code to message
        webExecutor.cancelCurrentWork(code, message)
      }
      return true
    }
  }

  private fun cancelPendingAndActive(
    status: CommandStatus,
    code: ErrorCode,
    message: String,
    cancelRelayOrExternalOnly: Boolean,
  ) {
    synchronized(this) {
      val src = activeSource
      if (cancelRelayOrExternalOnly && src == CommandSource.MANUAL) return
      val deferred = approvalDeferred
      if (deferred != null && !deferred.isCompleted) {
        deferred.complete(ApprovalDecision.Rejected(status, code, message))
      }
      if (activeRequestId != null) {
        activeJobCancelReason = code to message
        if (_phase.value == CoordinatorPhase.RUNNING) {
          webExecutor.cancelCurrentWork(code, message)
        }
      }
    }
  }

  suspend fun executeCommand(
    request: CommandRequest,
    requiresForeground: Boolean = true,
    scopeForCountdown: CoroutineScope? = null,
    isExternallyCancelled: (suspend () -> Boolean)? = null,
  ): CommandResponse {
    val startEpoch = clock.currentTimeMillis()
    val startElapsed = clock.elapsedRealtimeMs()
    val startedAtIso = clock.isoUtcFromEpoch(startEpoch)

    if (request.action == CommandAction.OPEN_PUBLIC_DEMO && !connectedModeSupported) {
      return terminalWithoutLock(
        request = request,
        status = CommandStatus.FAILED,
        code = ErrorCode.UNSUPPORTED_ACTION,
        message = "Public demo is disabled in the offline build.",
        startedAtIso = startedAtIso,
        startElapsed = startElapsed,
      )
    }

    // Check deduplication / conflict / busy atomically
    synchronized(this) {
      val recorded = completedByRequestId[request.requestId]
      if (recorded != null) {
        return if (recorded.payloadHash == request.payloadHash) {
          recorded.response
        } else {
          buildErrorResponse(
            request = request,
            status = CommandStatus.FAILED,
            code = ErrorCode.CONFLICT,
            message = "Conflicting payload for duplicate requestId.",
            startedAtIso = startedAtIso,
            startElapsed = startElapsed,
          )
        }
      }
      if (activeRequestId != null) {
        val code = if (activeRequestId == request.requestId) ErrorCode.CONFLICT else ErrorCode.BUSY
        val msg = if (code == ErrorCode.CONFLICT) {
          "Request is already active."
        } else {
          "Another execution is currently in progress."
        }
        return buildErrorResponse(
          request = request,
          status = CommandStatus.FAILED,
          code = code,
          message = msg,
          startedAtIso = startedAtIso,
          startElapsed = startElapsed,
        )
      }

      if (request.source != CommandSource.MANUAL) {
        if (request.source != CommandSource.CHAT_IMPORT && !sessionManager.refreshAndCheckActive()) {
          return terminalWithoutLock(
            request = request,
            status = CommandStatus.FAILED,
            code = ErrorCode.SESSION_REVOKED,
            message = "External session is not enabled or has expired.",
            startedAtIso = startedAtIso,
            startElapsed = startElapsed,
          )
        }
        if (requiresForeground && !isForeground) {
          return terminalWithoutLock(
            request = request,
            status = CommandStatus.CANCELLED,
            code = ErrorCode.NOT_FOREGROUND,
            message = "RevaBridge must be in the foreground to execute external requests.",
            startedAtIso = startedAtIso,
            startElapsed = startElapsed,
          )
        }
      }

      if (
        (request.action == CommandAction.READ_FIXTURE ||
          request.action == CommandAction.CLICK_FIXTURE ||
          request.action == CommandAction.FILL_FIXTURE) &&
        !webExecutor.isFixtureLoaded()
      ) {
        return terminalWithoutLock(
          request = request,
          status = CommandStatus.FAILED,
          code = ErrorCode.NOT_READY,
          message = "Automation fixture is not loaded. Open the fixture first.",
          startedAtIso = startedAtIso,
          startElapsed = startElapsed,
        )
      }

      activeRequestId = request.requestId
      activeSource = request.source
      activeJobCancelReason = null
    }

    try {
      if (request.source != CommandSource.MANUAL) {
        val approvalOutcome = awaitOwnerApproval(
          request = request,
          startElapsed = startElapsed,
          scopeForCountdown = scopeForCountdown,
          isExternallyCancelled = isExternallyCancelled,
        )
        if (approvalOutcome is ApprovalDecision.Rejected) {
          return finishAndRecord(
            request = request,
            status = approvalOutcome.status,
            result = null,
            error = CommandError(approvalOutcome.code, approvalOutcome.message),
            startedAtIso = startedAtIso,
            startElapsed = startElapsed,
          )
        }

        if (request.source != CommandSource.CHAT_IMPORT && !sessionManager.refreshAndCheckActive()) {
          return finishAndRecord(
            request = request,
            status = CommandStatus.CANCELLED,
            result = null,
            error = CommandError(ErrorCode.SESSION_REVOKED, "Session expired before execution."),
            startedAtIso = startedAtIso,
            startElapsed = startElapsed,
          )
        }
        if (requiresForeground && !isForeground) {
          return finishAndRecord(
            request = request,
            status = CommandStatus.CANCELLED,
            result = null,
            error = CommandError(ErrorCode.NOT_FOREGROUND, "App is no longer in foreground."),
            startedAtIso = startedAtIso,
            startElapsed = startElapsed,
          )
        }
        if (isExternallyCancelled != null && isExternallyCancelled()) {
          return finishAndRecord(
            request = request,
            status = CommandStatus.CANCELLED,
            result = null,
            error = CommandError(ErrorCode.CANCELLED, "Cancelled before execution."),
            startedAtIso = startedAtIso,
            startElapsed = startElapsed,
          )
        }
      }

      // Cancellation can arrive after approval resolves but before execution starts.
      // A subsequent resume must never resurrect an already cancelled request.
      activeJobCancelReason?.let { (code, message) ->
        return finishAndRecord(
          request = request,
          status = CommandStatus.CANCELLED,
          result = null,
          error = CommandError(code, message),
          startedAtIso = startedAtIso,
          startElapsed = startElapsed,
        )
      }

      val remainingJobMs = jobTtlMs - (clock.elapsedRealtimeMs() - startElapsed)
      if (remainingJobMs <= 0L) {
        return finishAndRecord(
          request = request,
          status = CommandStatus.EXPIRED,
          result = null,
          error = CommandError(ErrorCode.EXPIRED, "Job TTL expired."),
          startedAtIso = startedAtIso,
          startElapsed = startElapsed,
        )
      }

      _phase.value = CoordinatorPhase.RUNNING
      val outcome = withTimeoutOrNull(remainingJobMs) {
        webExecutor.execute(
          action = request.action,
          args = request.args,
          connectedModeSupported = connectedModeSupported,
        )
      }

      val cancelOverride = activeJobCancelReason
      return when {
        outcome == null -> finishAndRecord(
          request = request,
          status = CommandStatus.EXPIRED,
          result = null,
          error = CommandError(ErrorCode.EXPIRED, "Job exceeded total 90s TTL."),
          startedAtIso = startedAtIso,
          startElapsed = startElapsed,
        )
        cancelOverride != null -> finishAndRecord(
          request = request,
          status = CommandStatus.CANCELLED,
          result = null,
          error = CommandError(cancelOverride.first, cancelOverride.second),
          startedAtIso = startedAtIso,
          startElapsed = startElapsed,
        )
        outcome is WebExecutionOutcome.Succeeded -> finishAndRecord(
          request = request,
          status = CommandStatus.SUCCEEDED,
          result = outcome.result,
          error = null,
          startedAtIso = startedAtIso,
          startElapsed = startElapsed,
        )
        outcome is WebExecutionOutcome.Failed -> {
          val status = when (outcome.code) {
            ErrorCode.CANCELLED -> CommandStatus.CANCELLED
            ErrorCode.EXPIRED -> CommandStatus.EXPIRED
            else -> CommandStatus.FAILED
          }
          finishAndRecord(
            request = request,
            status = status,
            result = null,
            error = CommandError(outcome.code, outcome.message),
            startedAtIso = startedAtIso,
            startElapsed = startElapsed,
          )
        }
        else -> finishAndRecord(
          request = request,
          status = CommandStatus.FAILED,
          result = null,
          error = CommandError(ErrorCode.INTERNAL_ERROR, "Unexpected outcome."),
          startedAtIso = startedAtIso,
          startElapsed = startElapsed,
        )
      }
    } finally {
      synchronized(this) {
        _pendingApproval.value = null
        approvalDeferred = null
        activeRequestId = null
        activeSource = null
        activeJobCancelReason = null
        _phase.value = CoordinatorPhase.IDLE
      }
    }
  }

  private suspend fun awaitOwnerApproval(
    request: CommandRequest,
    startElapsed: Long,
    scopeForCountdown: CoroutineScope?,
    isExternallyCancelled: (suspend () -> Boolean)?,
  ): ApprovalDecision {
    val expiresAt = startElapsed + approvalTimeoutMs
    val deferred = CompletableDeferred<ApprovalDecision>()
    synchronized(this) {
      approvalDeferred = deferred
      _phase.value = CoordinatorPhase.AWAITING_APPROVAL
      _pendingApproval.value = PendingApproval(
        requestId = request.requestId,
        source = request.source,
        sourceOrigin = request.sourceOrigin,
        action = request.action,
        targetSummary = request.targetSummary(),
        fillTextPreview = request.fillPreviewOrNull(),
        payloadHash = request.payloadHash,
        createdElapsedMs = startElapsed,
        expiresAtElapsedMs = expiresAt,
        remainingSeconds = ((approvalTimeoutMs + 999L) / 1000L).toInt(),
      )
    }

    val tickerJob: Job? = scopeForCountdown?.launch {
      while (!deferred.isCompleted) {
        val remaining = expiresAt - clock.elapsedRealtimeMs()
        if (remaining <= 0L) {
          deferred.complete(
            ApprovalDecision.Rejected(
              CommandStatus.EXPIRED,
              ErrorCode.TIMEOUT,
              "Owner approval timed out after ${approvalTimeoutMs / 1000L} seconds.",
            )
          )
          break
        }
        _pendingApproval.value = _pendingApproval.value?.copy(
          remainingSeconds = ((remaining + 999L) / 1000L).toInt()
        )
        if (isExternallyCancelled != null && isExternallyCancelled()) {
          deferred.complete(
            ApprovalDecision.Rejected(
              CommandStatus.CANCELLED,
              ErrorCode.CANCELLED,
              "Cancelled by controller while awaiting approval.",
            )
          )
          break
        }
        delay(500L)
      }
    }

    val decision = withTimeoutOrNull(approvalTimeoutMs) {
      deferred.await()
    } ?: ApprovalDecision.Rejected(
      CommandStatus.EXPIRED,
      ErrorCode.TIMEOUT,
      "Owner approval timed out after ${approvalTimeoutMs / 1000L} seconds.",
    )

    tickerJob?.cancel()
    _pendingApproval.value = null
    return decision
  }

  private fun terminalWithoutLock(
    request: CommandRequest,
    status: CommandStatus,
    code: ErrorCode,
    message: String,
    startedAtIso: String,
    startElapsed: Long,
  ): CommandResponse {
    val response = buildErrorResponse(
      request = request,
      status = status,
      code = code,
      message = message,
      startedAtIso = startedAtIso,
      startElapsed = startElapsed,
    )
    recordHistoryOnly(request, response)
    return response
  }

  private fun buildErrorResponse(
    request: CommandRequest,
    status: CommandStatus,
    code: ErrorCode,
    message: String,
    startedAtIso: String,
    startElapsed: Long,
  ): CommandResponse {
    val finishedAtIso = clock.isoUtcNow()
    val durationMs = (clock.elapsedRealtimeMs() - startElapsed).coerceAtLeast(0L)
    return CommandResponse(
      requestId = request.requestId,
      action = request.action,
      status = status,
      startedAt = startedAtIso,
      finishedAt = finishedAtIso,
      durationMs = durationMs,
      result = null,
      error = CommandError(code, message),
    )
  }

  private fun finishAndRecord(
    request: CommandRequest,
    status: CommandStatus,
    result: org.json.JSONObject?,
    error: CommandError?,
    startedAtIso: String,
    startElapsed: Long,
  ): CommandResponse {
    val finishedAtIso = clock.isoUtcNow()
    val durationMs = (clock.elapsedRealtimeMs() - startElapsed).coerceAtLeast(0L)
    val response = CommandResponse(
      requestId = request.requestId,
      action = request.action,
      status = status,
      startedAt = startedAtIso,
      finishedAt = finishedAtIso,
      durationMs = durationMs,
      result = result,
      error = error,
    )
    synchronized(this) {
      completedByRequestId[request.requestId] = RecordedExecution(request.payloadHash, response)
    }
    recordHistoryOnly(request, response)
    if (request.action != CommandAction.RUN_TEST || request.source != CommandSource.MANUAL) {
      _lastAutomationResult.value = AutomationResultSnapshot(
        requestId = request.requestId,
        action = request.action,
        status = status,
        source = request.source,
        timestampIso = finishedAtIso,
        durationMs = durationMs,
        summary = summarizeResponse(request, response),
        rawJson = response.toJsonObject().toString(2),
      )
    }
    return response
  }

  private fun recordHistoryOnly(request: CommandRequest, response: CommandResponse) {
    historyStore.record(
      ActivityEntry(
        requestId = request.requestId,
        action = request.action,
        status = response.status,
        source = request.source,
        timestampIso = response.finishedAt,
        epochMs = clock.currentTimeMillis(),
        durationMs = response.durationMs,
        shortResult = summarizeResponse(request, response),
        errorCode = response.error?.code,
      )
    )
  }

  private fun summarizeResponse(request: CommandRequest, response: CommandResponse): String {
    if (response.status != CommandStatus.SUCCEEDED) {
      val err = response.error
      return if (err != null) "${err.code.wireName}: ${err.message}" else response.status.wireName
    }
    val res = response.result ?: return "Succeeded"
    return when (request.action) {
      CommandAction.RUN_TEST -> "Code ${res.optString("code")} (${res.optString("title")})"
      CommandAction.OPEN_FIXTURE -> "Opened ${res.optString("title")}"
      CommandAction.READ_FIXTURE -> {
        val field = res.optString("field")
        if (field == "input") {
          "Read input (${res.optString("value").length} chars)"
        } else {
          "Read $field = ${res.optString("value")}"
        }
      }
      CommandAction.CLICK_FIXTURE ->
        "${res.optString("target")} -> counter=${res.optInt("counter")}"
      CommandAction.FILL_FIXTURE ->
        "Filled input (${res.optString("value").length} chars)"
      CommandAction.OPEN_PUBLIC_DEMO ->
        "Demo: ${res.optString("title")} / ${res.optString("heading").ifBlank { res.optString("paragraph") }}"
    }
  }

  companion object {
    const val DEFAULT_APPROVAL_TIMEOUT_MS = 30_000L
    const val DEFAULT_JOB_TTL_MS = 90_000L
    private const val MAX_RECORDED_IDS = 120
  }
}
