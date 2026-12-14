package com.example

import com.example.browser.UrlAllowlist
import com.example.engine.ActivityHistoryStore
import com.example.engine.ClockProvider
import com.example.engine.ExecutionCoordinator
import com.example.engine.LocalWebViewBridge
import com.example.engine.SessionManager
import com.example.engine.WebExecutor
import com.example.protocol.CommandAction
import com.example.protocol.CommandArgs
import com.example.protocol.CommandRequest
import com.example.protocol.CommandSource
import com.example.protocol.CommandStatus
import com.example.protocol.CommandValidationResult
import com.example.protocol.CommandValidator
import com.example.protocol.ErrorCode
import com.example.protocol.FixtureField
import com.example.protocol.FixtureTarget
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExecutionCoordinatorTest {

  private class FakeClock : ClockProvider {
    var elapsedMs = 10_000L
    var epochMs = 1_765_000_000_000L
    override fun elapsedRealtimeMs(): Long = elapsedMs
    override fun currentTimeMillis(): Long = epochMs
  }

  private val dispatcher = StandardTestDispatcher()

  @Before
  fun setUp() {
    Dispatchers.setMain(dispatcher)
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  private fun makeReq(
    action: CommandAction,
    args: CommandArgs = CommandArgs.Empty,
    source: CommandSource = CommandSource.LOCAL_CONTROLLER,
    requestId: String = UUID.randomUUID().toString(),
  ): CommandRequest {
    val raw = CommandValidator.buildRequestJson(requestId, action, args)
    return (CommandValidator.validateJson(raw, source, "test.origin") as CommandValidationResult.Valid).request
  }

  private fun setupCoordinator(
    connectedModeSupported: Boolean = false,
    approvalTimeoutMs: Long = 30_000L,
  ): Triple<FakeClock, WebExecutor, ExecutionCoordinator> {
    val clock = FakeClock()
    val executor = WebExecutor()
    val session = SessionManager(clock)
    session.enableSession()
    val history = ActivityHistoryStore(clock)
    val coordinator = ExecutionCoordinator(
      webExecutor = executor,
      sessionManager = session,
      historyStore = history,
      clock = clock,
      connectedModeSupported = connectedModeSupported,
      approvalTimeoutMs = approvalTimeoutMs,
    )
    coordinator.setForeground(true)
    return Triple(clock, executor, coordinator)
  }

  @Test
  fun `enforces session guard, foreground guard, offline public demo block, and fixture not-ready`() = runTest {
    val (clock, executor, coordinator) = setupCoordinator(connectedModeSupported = false)

    // Public demo blocked in offline flavor
    val demoResp = coordinator.executeCommand(makeReq(CommandAction.OPEN_PUBLIC_DEMO))
    assertEquals(CommandStatus.FAILED, demoResp.status)
    assertEquals(ErrorCode.UNSUPPORTED_ACTION, demoResp.error?.code)

    // READ_FIXTURE without fixture loaded -> NOT_READY
    val notReady = coordinator.executeCommand(
      makeReq(CommandAction.READ_FIXTURE, CommandArgs.ReadFixture(FixtureField.COUNTER))
    )
    assertEquals(CommandStatus.FAILED, notReady.status)
    assertEquals(ErrorCode.NOT_READY, notReady.error?.code)

    // Background -> NOT_FOREGROUND
    coordinator.setForeground(false)
    val bgResp = coordinator.executeCommand(makeReq(CommandAction.RUN_TEST))
    assertEquals(CommandStatus.CANCELLED, bgResp.status)
    assertEquals(ErrorCode.NOT_FOREGROUND, bgResp.error?.code)
    coordinator.setForeground(true)

    // Session expired after 15 min -> SESSION_REVOKED
    clock.elapsedMs += 16 * 60 * 1000L
    val expiredResp = coordinator.executeCommand(makeReq(CommandAction.RUN_TEST))
    assertEquals(CommandStatus.FAILED, expiredResp.status)
    assertEquals(ErrorCode.SESSION_REVOKED, expiredResp.error?.code)
  }

  @Test
  fun `owner deny and stale approval guard prevent unauthorized execution, while allow once runs and deduplicates`() = runTest {
    val (_, executor, coordinator) = setupCoordinator(connectedModeSupported = false)
    var currentUrl: String? = null
    var counterVal = 0

    executor.bindLocalBridge(object : LocalWebViewBridge {
      override val instanceId: Long = 1L
      override fun loadUrl(url: String) {
        currentUrl = url
        executor.onPageFinished(instanceId, url)
      }

      override fun evaluateJavascript(script: String, callback: (String?) -> Unit) {
        when {
          script.contains("fixture-increment") -> {
            counterVal += 1
            callback(
              JSONObject.quote(
                JSONObject()
                  .put("exists", true)
                  .put("counter", counterVal.toString())
                  .put("message", "Counter incremented to $counterVal.")
                  .toString()
              )
            )
          }
          script.contains("hasFixture") -> {
            callback(
              JSONObject.quote(
                JSONObject()
                  .put("title", "RevaBridge Automation Fixture")
                  .put("hasFixture", true)
                  .put("counter", counterVal.toString())
                  .toString()
              )
            )
          }
          else -> {
            callback(
              JSONObject.quote(
                JSONObject()
                  .put("title", "RevaBrowser Test")
                  .put("hasCodeElement", true)
                  .put("code", "EXEC9999")
                  .toString()
              )
            )
          }
        }
      }

      override fun stopLoading() {}
      override fun currentUrl(): String? = currentUrl
    })

    // 1. Open fixture with Allow once
    val openReq = makeReq(CommandAction.OPEN_FIXTURE)
    val openDeferred = async { coordinator.executeCommand(openReq) }
    runCurrent()
    val pendingOpen = coordinator.pendingApproval.value!!
    // Wrong hash / wrong requestId cannot approve
    assertFalse(coordinator.approvePending("wrong-id", pendingOpen.payloadHash))
    assertFalse(coordinator.approvePending(pendingOpen.requestId, "wrong-hash"))
    // Concurrent request while AWAITING_APPROVAL gets BUSY
    val busyResp = coordinator.executeCommand(makeReq(CommandAction.RUN_TEST))
    assertEquals(ErrorCode.BUSY, busyResp.error?.code)

    assertTrue(coordinator.approvePending(pendingOpen.requestId, pendingOpen.payloadHash))
    val openResp = openDeferred.await()
    assertEquals(CommandStatus.SUCCEEDED, openResp.status)
    assertTrue(executor.isFixtureLoaded())

    // 2. Deny increment -> leaves counter at 0
    val denyReq = makeReq(CommandAction.CLICK_FIXTURE, CommandArgs.ClickFixture(FixtureTarget.INCREMENT))
    val denyDeferred = async { coordinator.executeCommand(denyReq) }
    runCurrent()
    coordinator.denyPending(denyReq.requestId)
    val denyResp = denyDeferred.await()
    assertEquals(CommandStatus.DENIED, denyResp.status)
    assertEquals(ErrorCode.USER_DENIED, denyResp.error?.code)
    assertEquals(0, counterVal)

    // 3. Approve increment -> increments counter to 1, and duplicate requestId deduplicates without re-clicking
    val incReq = makeReq(CommandAction.CLICK_FIXTURE, CommandArgs.ClickFixture(FixtureTarget.INCREMENT))
    val incDeferred = async { coordinator.executeCommand(incReq) }
    runCurrent()
    coordinator.approvePending(incReq.requestId, incReq.payloadHash)
    val incResp = incDeferred.await()
    assertEquals(CommandStatus.SUCCEEDED, incResp.status)
    assertEquals(1, incResp.result?.getInt("counter"))

    val dupResp = coordinator.executeCommand(incReq)
    assertEquals(CommandStatus.SUCCEEDED, dupResp.status)
    assertEquals(1, counterVal) // Must NOT increment a second time!

    // Same requestId with different action -> CONFLICT
    val conflictReq = makeReq(CommandAction.RUN_TEST, requestId = incReq.requestId)
    val conflictResp = coordinator.executeCommand(conflictReq)
    assertEquals(CommandStatus.FAILED, conflictResp.status)
    assertEquals(ErrorCode.CONFLICT, conflictResp.error?.code)

    // 4. Approval timeout -> EXPIRED
    val slowCoordinator = setupCoordinator(approvalTimeoutMs = 100L).third
    val timeoutDeferred = async { slowCoordinator.executeCommand(makeReq(CommandAction.RUN_TEST)) }
    advanceTimeBy(150L)
    val timeoutResp = timeoutDeferred.await()
    assertEquals(CommandStatus.EXPIRED, timeoutResp.status)
    assertEquals(ErrorCode.TIMEOUT, timeoutResp.error?.code)
  }
  @Test
  fun `background immediately after approval cannot be resurrected by resume`() = runTest {
    val (_, _, coordinator) = setupCoordinator()
    val request = makeReq(CommandAction.RUN_TEST)
    val deferred = async { coordinator.executeCommand(request) }
    runCurrent()
    assertTrue(coordinator.approvePending(request.requestId, request.payloadHash))
    assertFalse(coordinator.approvePending(request.requestId, request.payloadHash))
    coordinator.setForeground(false)
    coordinator.setForeground(true)
    val response = deferred.await()
    assertEquals(CommandStatus.CANCELLED, response.status)
    assertEquals(ErrorCode.NOT_FOREGROUND, response.error?.code)
  }

  @Test
  fun `cancel invalidates pending JavaScript result even before a new generation starts`() = runTest {
    val (_, executor, _) = setupCoordinator()
    var jsCallback: ((String?) -> Unit)? = null
    executor.bindLocalBridge(object : LocalWebViewBridge {
      override val instanceId = 99L
      override fun currentUrl(): String? = UrlAllowlist.APPROVED_FIXTURE_URL
      override fun loadUrl(url: String) {}
      override fun stopLoading() {}
      override fun evaluateJavascript(script: String, callback: (String?) -> Unit) {
        jsCallback = callback
      }
    })
    val deferred = async {
      executor.execute(CommandAction.READ_FIXTURE, CommandArgs.ReadFixture(FixtureField.COUNTER), false)
    }
    runCurrent()
    assertTrue(jsCallback != null)
    executor.cancelCurrentWork()
    jsCallback?.invoke(JSONObject.quote(JSONObject().put("exists", true).put("value", "3").toString()))
    val result = deferred.await()
    assertTrue(result is com.example.engine.WebExecutionOutcome.Failed)
    assertEquals(ErrorCode.CANCELLED, (result as com.example.engine.WebExecutionOutcome.Failed).code)
  }
  @Test
  fun `pasted command uses explicit approval even without relay session`() = runTest {
    val (_, _, coordinator) = setupCoordinator()
    coordinator.onUserStoppedSession()
    val req = makeReq(CommandAction.RUN_TEST, source = CommandSource.CHAT_IMPORT)
    val response = async { coordinator.executeCommand(req, scopeForCountdown = this) }
    runCurrent()
    val pending = requireNotNull(coordinator.pendingApproval.value)
    assertEquals(req.requestId, pending.requestId)
    coordinator.denyPending(req.requestId)
    runCurrent()
    assertEquals(CommandStatus.DENIED, response.await().status)
  }

  @Test
  fun `pasted command cannot execute in background`() = runTest {
    val (_, _, coordinator) = setupCoordinator()
    coordinator.setForeground(false)
    val req = makeReq(CommandAction.RUN_TEST, source = CommandSource.CHAT_IMPORT)
    val response = coordinator.executeCommand(req)
    assertEquals(CommandStatus.CANCELLED, response.status)
    assertEquals(ErrorCode.NOT_FOREGROUND, response.error?.code)
  }

  @Test
  fun `pasted JSON rejects trailing payload`() {
    val json = CommandValidator.buildRequestJson(UUID.randomUUID().toString(), CommandAction.RUN_TEST)
    val invalid = CommandValidator.validateJson(json + "{}", CommandSource.CHAT_IMPORT, "test")
    assertTrue(invalid is CommandValidationResult.Invalid)
  }

}
