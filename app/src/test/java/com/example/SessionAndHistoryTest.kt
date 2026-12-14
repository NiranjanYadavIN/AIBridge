package com.example

import com.example.engine.ActivityEntry
import com.example.engine.ActivityHistoryStore
import com.example.engine.ClockProvider
import com.example.engine.SessionManager
import com.example.protocol.CommandAction
import com.example.protocol.CommandSource
import com.example.protocol.CommandStatus
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SessionAndHistoryTest {

  private class MutableClock : ClockProvider {
    var elapsed = 1_000L
    var epoch = 1_765_000_000_000L
    override fun elapsedRealtimeMs(): Long = elapsed
    override fun currentTimeMillis(): Long = epoch
  }

  @Test
  fun `session manager defaults off, expires after 15 min, and stops immediately`() {
    val clock = MutableClock()
    val manager = SessionManager(clock)
    assertFalse(manager.refreshAndCheckActive())

    manager.enableSession()
    assertTrue(manager.refreshAndCheckActive())

    clock.elapsed += 14 * 60 * 1000L
    assertTrue(manager.refreshAndCheckActive())

    clock.elapsed += 61 * 1000L
    assertFalse(manager.refreshAndCheckActive())

    manager.enableSession()
    manager.stopSession()
    assertFalse(manager.refreshAndCheckActive())
  }

  @Test
  fun `activity history caps at 30 entries, prunes older than 24h, exports redacted json, and clears`() {
    val clock = MutableClock()
    val store = ActivityHistoryStore(clock)

    // Record old entry, advance >24h, record 35 new entries
    store.record(
      ActivityEntry(
        requestId = "old-id",
        action = CommandAction.RUN_TEST,
        status = CommandStatus.SUCCEEDED,
        source = CommandSource.MANUAL,
        timestampIso = clock.isoUtcNow(),
        epochMs = clock.epoch,
        durationMs = 50L,
        shortResult = "old",
      )
    )
    clock.epoch += 25 * 60 * 60 * 1000L

    for (i in 1..35) {
      store.record(
        ActivityEntry(
          requestId = "req-$i",
          action = CommandAction.FILL_FIXTURE,
          status = CommandStatus.SUCCEEDED,
          source = CommandSource.RELAY,
          timestampIso = clock.isoUtcNow(),
          epochMs = clock.epoch,
          durationMs = 10L,
          shortResult = "Filled input (5 chars)",
        )
      )
    }

    assertEquals(30, store.entries.value.size)
    assertFalse(store.entries.value.any { it.requestId == "old-id" })

    val exported = JSONObject(store.exportRedactedJson())
    assertEquals("current_session_in_memory", exported.getString("scope"))
    assertEquals(30, exported.getInt("count"))

    store.clear()
    assertTrue(store.entries.value.isEmpty())
  }
}
