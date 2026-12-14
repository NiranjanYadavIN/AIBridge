package com.example.transport

import com.example.engine.ClockProvider
import com.example.engine.ExecutionCoordinator
import com.example.protocol.CommandError
import com.example.protocol.CommandResponse
import com.example.protocol.CommandSource
import com.example.protocol.CommandStatus
import com.example.protocol.CommandValidationResult
import com.example.protocol.CommandValidator
import com.example.protocol.ErrorCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Foreground-only polling relay client for the connected flavor.
 * Never polls automatically on app launch; stops and aborts in-flight requests
 * immediately when backgrounded or disconnected, with exponential backoff capped at 30s.
 */
class ConnectedRelayTransport(
  private val credentialStore: KeystoreCredentialStore,
  private val apiClient: RelayApiClient,
  private val coordinator: ExecutionCoordinator,
  private val clock: ClockProvider,
  private val scope: CoroutineScope,
) : RelayTransport {

  private val _connectionState = MutableStateFlow(initialState())
  override val connectionState: StateFlow<ConnectionUiState> = _connectionState.asStateFlow()

  private var pollingJob: Job? = null
  @Volatile private var wantsPolling: Boolean = false
  @Volatile private var isForeground: Boolean = false

  private fun initialState(): ConnectionUiState {
    val creds = credentialStore.load()
    return ConnectionUiState(
      connectedFlavorSupported = true,
      status = ConnectionStatus.DISCONNECTED,
      relayOrigin = creds?.relayOrigin.orEmpty(),
      deviceId = creds?.deviceId.orEmpty(),
      hasStoredCredentials = creds != null,
      pollingActive = false,
    )
  }

  override suspend fun pair(originInput: String, pairingSecret: String): Result<Unit> {
    val originResult = RelayApiClient.validateAndNormalizeHttpsOrigin(originInput)
    val normalizedOrigin = originResult.getOrElse { return Result.failure(it) }
    val cleanSecret = pairingSecret.trim()
    if (cleanSecret.length < 12) {
      return Result.failure(IllegalArgumentException("Pairing code appears too short."))
    }

    stopPolling(ConnectionStatus.PAIRING)
    _connectionState.value = _connectionState.value.copy(
      status = ConnectionStatus.PAIRING,
      relayOrigin = normalizedOrigin,
      errorMessage = null,
    )

    val result = withContext(Dispatchers.IO) {
      apiClient.pair(normalizedOrigin, cleanSecret)
    }

    return when (result) {
      is RelayCallResult.Success -> {
        credentialStore.save(result.value)
        _connectionState.value = ConnectionUiState(
          connectedFlavorSupported = true,
          status = ConnectionStatus.DISCONNECTED,
          relayOrigin = result.value.relayOrigin,
          deviceId = result.value.deviceId,
          lastContactIso = clock.isoUtcNow(),
          pollingActive = false,
          hasStoredCredentials = true,
          errorMessage = null,
        )
        Result.success(Unit)
      }
      is RelayCallResult.NetworkFailure -> {
        _connectionState.value = _connectionState.value.copy(
          status = ConnectionStatus.OFFLINE,
          errorMessage = result.message,
        )
        Result.failure(IllegalStateException(result.message))
      }
      is RelayCallResult.Unauthorized -> {
        _connectionState.value = _connectionState.value.copy(
          status = ConnectionStatus.ERROR,
          errorMessage = result.message,
        )
        Result.failure(IllegalStateException(result.message))
      }
      is RelayCallResult.ApiFailure -> {
        _connectionState.value = _connectionState.value.copy(
          status = ConnectionStatus.ERROR,
          errorMessage = result.message,
        )
        Result.failure(IllegalStateException(result.message))
      }
    }
  }

  override fun startForegroundPolling() {
    val creds = credentialStore.load()
    if (creds == null) {
      _connectionState.value = _connectionState.value.copy(
        status = ConnectionStatus.DISCONNECTED,
        pollingActive = false,
        hasStoredCredentials = false,
        errorMessage = "Pair with a relay before enabling remote polling.",
      )
      return
    }
    wantsPolling = true
    if (isForeground) {
      launchPollLoopIfNeeded(creds)
    }
  }

  override fun stopPolling(reasonStatus: ConnectionStatus) {
    wantsPolling = false
    pollingJob?.cancel()
    pollingJob = null
    apiClient.cancelAllInFlight()
    val creds = credentialStore.load()
    _connectionState.value = _connectionState.value.copy(
      status = reasonStatus,
      pollingActive = false,
      hasStoredCredentials = creds != null,
      relayOrigin = creds?.relayOrigin ?: _connectionState.value.relayOrigin,
      deviceId = creds?.deviceId ?: _connectionState.value.deviceId,
    )
  }

  override suspend fun stopAndRevoke() {
    wantsPolling = false
    pollingJob?.cancel()
    pollingJob = null
    apiClient.cancelAllInFlight()
    val creds = credentialStore.load()
    if (creds != null) {
      withContext(Dispatchers.IO) {
        apiClient.revoke(creds)
      }
    }
    credentialStore.clear()
    _connectionState.value = ConnectionUiState(
      connectedFlavorSupported = true,
      status = ConnectionStatus.DISCONNECTED,
      relayOrigin = creds?.relayOrigin.orEmpty(),
      deviceId = "",
      lastContactIso = null,
      pollingActive = false,
      hasStoredCredentials = false,
      errorMessage = null,
    )
  }

  override fun onAppForegrounded() {
    isForeground = true
    if (wantsPolling) {
      val creds = credentialStore.load()
      if (creds != null) {
        launchPollLoopIfNeeded(creds)
      }
    }
  }

  override fun onAppBackgrounded() {
    isForeground = false
    wantsPolling = false
    pollingJob?.cancel()
    pollingJob = null
    apiClient.cancelAllInFlight()
    val creds = credentialStore.load()
    _connectionState.value = _connectionState.value.copy(
      status = ConnectionStatus.DISCONNECTED,
      pollingActive = false,
      hasStoredCredentials = creds != null,
    )
  }

  private fun launchPollLoopIfNeeded(initialCreds: StoredDeviceCredentials) {
    if (pollingJob?.isActive == true) return
    pollingJob = scope.launch(Dispatchers.IO) {
      var backoffMs = BASE_POLL_INTERVAL_MS
      while (isActive && wantsPolling && isForeground) {
        val creds = credentialStore.load() ?: break
        when (val pollResult = apiClient.pollNextJob(creds)) {
          is RelayCallResult.Success -> {
            backoffMs = BASE_POLL_INTERVAL_MS
            _connectionState.value = _connectionState.value.copy(
              status = ConnectionStatus.CONNECTED,
              relayOrigin = creds.relayOrigin,
              deviceId = creds.deviceId,
              lastContactIso = clock.isoUtcNow(),
              pollingActive = true,
              hasStoredCredentials = true,
              errorMessage = null,
            )
            val leased = pollResult.value
            if (leased != null) {
              handleLeasedJob(creds, leased)
            }
          }
          is RelayCallResult.Unauthorized -> {
            credentialStore.clear()
            wantsPolling = false
            _connectionState.value = ConnectionUiState(
              connectedFlavorSupported = true,
              status = ConnectionStatus.EXPIRED,
              relayOrigin = creds.relayOrigin,
              deviceId = "",
              lastContactIso = _connectionState.value.lastContactIso,
              pollingActive = false,
              hasStoredCredentials = false,
              errorMessage = "Device credential expired or revoked.",
            )
            break
          }
          is RelayCallResult.NetworkFailure -> {
            _connectionState.value = _connectionState.value.copy(
              status = ConnectionStatus.OFFLINE,
              pollingActive = true,
              errorMessage = pollResult.message,
            )
            backoffMs = (backoffMs * 2L).coerceAtMost(MAX_BACKOFF_MS)
          }
          is RelayCallResult.ApiFailure -> {
            _connectionState.value = _connectionState.value.copy(
              status = ConnectionStatus.ERROR,
              pollingActive = true,
              errorMessage = pollResult.message,
            )
            backoffMs = (backoffMs * 2L).coerceAtMost(MAX_BACKOFF_MS)
          }
        }
        delay(backoffMs)
      }
      if (!wantsPolling) {
        _connectionState.value = _connectionState.value.copy(pollingActive = false)
      }
    }
  }

  private suspend fun handleLeasedJob(
    creds: StoredDeviceCredentials,
    leased: LeasedRelayJob,
  ) {
    when (
      val validation = CommandValidator.validateJson(
        rawJson = leased.rawJobJson,
        source = CommandSource.RELAY,
        sourceOrigin = creds.relayOrigin,
        leaseId = leased.leaseId,
      )
    ) {
      is CommandValidationResult.Invalid -> {
        val reqId = validation.requestId ?: return
        val action = validation.action ?: return
        val nowIso = clock.isoUtcNow()
        val errorResponse = CommandResponse(
          requestId = reqId,
          action = action,
          status = CommandStatus.FAILED,
          startedAt = nowIso,
          finishedAt = nowIso,
          durationMs = 0L,
          result = null,
          error = CommandError(validation.code, validation.message),
        )
        apiClient.completeJob(creds, reqId, leased.leaseId, errorResponse.toJsonObject())
      }
      is CommandValidationResult.Valid -> {
        val request = validation.request
        val response = coordinator.executeCommand(
          request = request,
          requiresForeground = true,
          scopeForCountdown = scope,
          isExternallyCancelled = {
            withContext(Dispatchers.IO) {
              apiClient.isJobCancelledOrTerminal(creds, request.requestId)
            }
          },
        )
        apiClient.completeJob(creds, request.requestId, leased.leaseId, response.toJsonObject())
      }
    }
  }

  companion object {
    const val BASE_POLL_INTERVAL_MS = 2_000L
    const val MAX_BACKOFF_MS = 30_000L
  }
}
