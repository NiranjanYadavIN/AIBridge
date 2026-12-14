package com.example.engine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SessionSnapshot(
  val active: Boolean = false,
  val expiresAtElapsedMs: Long = 0L,
  val remainingSeconds: Long = 0L,
)

/**
 * Manages the opt-in 15-minute execution session for external callers
 * (local debug controller and authenticated relay). Never persists across process death.
 */
class SessionManager(
  private val clock: ClockProvider = SystemClockProvider,
  private val sessionDurationMs: Long = DEFAULT_SESSION_DURATION_MS,
) {
  private val _state = MutableStateFlow(SessionSnapshot())
  val state: StateFlow<SessionSnapshot> = _state.asStateFlow()

  @Synchronized
  fun enableSession(): SessionSnapshot {
    val now = clock.elapsedRealtimeMs()
    val expiresAt = now + sessionDurationMs
    val snapshot = SessionSnapshot(
      active = true,
      expiresAtElapsedMs = expiresAt,
      remainingSeconds = sessionDurationMs / 1000L,
    )
    _state.value = snapshot
    return snapshot
  }

  @Synchronized
  fun stopSession(): SessionSnapshot {
    val snapshot = SessionSnapshot(active = false, expiresAtElapsedMs = 0L, remainingSeconds = 0L)
    _state.value = snapshot
    return snapshot
  }

  @Synchronized
  fun refreshAndCheckActive(): Boolean {
    val current = _state.value
    if (!current.active) return false
    val now = clock.elapsedRealtimeMs()
    val remainingMs = current.expiresAtElapsedMs - now
    return if (remainingMs <= 0L) {
      _state.value = SessionSnapshot(active = false, expiresAtElapsedMs = 0L, remainingSeconds = 0L)
      false
    } else {
      _state.value = current.copy(remainingSeconds = (remainingMs + 999L) / 1000L)
      true
    }
  }

  companion object {
    const val DEFAULT_SESSION_DURATION_MS = 15 * 60 * 1000L
  }
}
