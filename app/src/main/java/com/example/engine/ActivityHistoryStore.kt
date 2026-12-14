package com.example.engine

import com.example.protocol.CommandAction
import com.example.protocol.CommandSource
import com.example.protocol.CommandStatus
import com.example.protocol.ErrorCode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class ActivityEntry(
  val requestId: String,
  val action: CommandAction,
  val status: CommandStatus,
  val source: CommandSource,
  val timestampIso: String,
  val epochMs: Long,
  val durationMs: Long,
  val shortResult: String,
  val errorCode: ErrorCode? = null,
)

/**
 * Bounded in-memory diagnostic history for the current app session.
 * Retains at most 30 entries and prunes entries older than 24 hours.
 * Never records secrets, device tokens, or raw user fill input.
 */
class ActivityHistoryStore(
  private val clock: ClockProvider = SystemClockProvider,
) {
  private val _entries = MutableStateFlow<List<ActivityEntry>>(emptyList())
  val entries: StateFlow<List<ActivityEntry>> = _entries.asStateFlow()

  @Synchronized
  fun record(entry: ActivityEntry) {
    val cutoffEpoch = clock.currentTimeMillis() - MAX_AGE_MS
    val updated = (listOf(entry) + _entries.value)
      .filter { it.epochMs >= cutoffEpoch }
      .take(MAX_ENTRIES)
    _entries.value = updated
  }

  @Synchronized
  fun pruneExpired() {
    val cutoffEpoch = clock.currentTimeMillis() - MAX_AGE_MS
    _entries.value = _entries.value.filter { it.epochMs >= cutoffEpoch }.take(MAX_ENTRIES)
  }

  @Synchronized
  fun clear() {
    _entries.value = emptyList()
  }

  fun exportRedactedJson(): String {
    pruneExpired()
    val array = JSONArray()
    _entries.value.forEach { entry ->
      array.put(
        JSONObject()
          .put("requestId", entry.requestId)
          .put("action", entry.action.wireName)
          .put("status", entry.status.wireName)
          .put("source", entry.source.label)
          .put("timestamp", entry.timestampIso)
          .put("durationMs", entry.durationMs)
          .put("summary", entry.shortResult)
          .put("errorCode", entry.errorCode?.wireName ?: JSONObject.NULL)
      )
    }
    return JSONObject()
      .put("scope", "current_session_in_memory")
      .put("count", array.length())
      .put("entries", array)
      .toString(2)
  }

  companion object {
    const val MAX_ENTRIES = 30
    const val MAX_AGE_MS = 24 * 60 * 60 * 1000L
  }
}
