package com.example.engine

import android.os.SystemClock
import java.time.Instant
import java.time.format.DateTimeFormatter

interface ClockProvider {
  fun elapsedRealtimeMs(): Long
  fun currentTimeMillis(): Long
  fun isoUtcNow(): String = isoUtcFromEpoch(currentTimeMillis())
  fun isoUtcFromEpoch(epochMs: Long): String =
    DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochMilli(epochMs))
}

object SystemClockProvider : ClockProvider {
  override fun elapsedRealtimeMs(): Long = SystemClock.elapsedRealtime()
  override fun currentTimeMillis(): Long = System.currentTimeMillis()
}
