package com.example.transport

import android.content.Context
import com.example.engine.ClockProvider
import com.example.engine.ExecutionCoordinator
import com.example.engine.WebExecutor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private class NoOpRelayTransport : RelayTransport {
  private val _state = MutableStateFlow(
    ConnectionUiState(
      connectedFlavorSupported = false,
      status = ConnectionStatus.UNAVAILABLE_IN_OFFLINE,
    )
  )
  override val connectionState: StateFlow<ConnectionUiState> = _state.asStateFlow()

  override suspend fun pair(originInput: String, pairingSecret: String): Result<Unit> =
    Result.failure(IllegalStateException("Remote relay transport is disabled in the offline build."))

  override fun startForegroundPolling() = Unit

  override fun stopPolling(reasonStatus: ConnectionStatus) = Unit

  override suspend fun stopAndRevoke() = Unit

  override fun onAppForegrounded() = Unit

  override fun onAppBackgrounded() = Unit
}

object PlatformTransportFactory {
  fun createRelayTransport(
    context: Context,
    coordinator: ExecutionCoordinator,
    clock: ClockProvider,
    scope: CoroutineScope,
  ): RelayTransport = NoOpRelayTransport()

  fun configurePublicDemoRunner(context: Context, webExecutor: WebExecutor) {
    webExecutor.setPublicDemoRunner(null)
  }
}
