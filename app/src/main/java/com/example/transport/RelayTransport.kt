package com.example.transport

import kotlinx.coroutines.flow.StateFlow

enum class ConnectionStatus(val label: String) {
  UNAVAILABLE_IN_OFFLINE("Offline Build"),
  DISCONNECTED("Disconnected"),
  PAIRING("Pairing"),
  CONNECTED("Connected"),
  OFFLINE("Offline"),
  EXPIRED("Expired"),
  ERROR("Error"),
}

data class ConnectionUiState(
  val connectedFlavorSupported: Boolean,
  val status: ConnectionStatus,
  val relayOrigin: String = "",
  val deviceId: String = "",
  val lastContactIso: String? = null,
  val pollingActive: Boolean = false,
  val hasStoredCredentials: Boolean = false,
  val errorMessage: String? = null,
)

interface RelayTransport {
  val connectionState: StateFlow<ConnectionUiState>

  suspend fun pair(originInput: String, pairingSecret: String): Result<Unit>

  fun startForegroundPolling()

  fun stopPolling(reasonStatus: ConnectionStatus = ConnectionStatus.DISCONNECTED)

  suspend fun stopAndRevoke()

  fun onAppForegrounded()

  fun onAppBackgrounded()
}
