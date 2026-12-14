package com.example.transport

import android.content.Context
import com.example.engine.ClockProvider
import com.example.engine.ExecutionCoordinator
import com.example.engine.WebExecutor
import kotlinx.coroutines.CoroutineScope

object PlatformTransportFactory {
  fun createRelayTransport(
    context: Context,
    coordinator: ExecutionCoordinator,
    clock: ClockProvider,
    scope: CoroutineScope,
  ): RelayTransport {
    return ConnectedRelayTransport(
      credentialStore = KeystoreCredentialStore(context),
      apiClient = RelayApiClient(),
      coordinator = coordinator,
      clock = clock,
      scope = scope,
    )
  }

  fun configurePublicDemoRunner(context: Context, webExecutor: WebExecutor) {
    webExecutor.setPublicDemoRunner(AndroidPublicDemoRunner(context))
  }
}
