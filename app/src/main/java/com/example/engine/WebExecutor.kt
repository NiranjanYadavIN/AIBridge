package com.example.engine

import com.example.browser.DomExtractionParseResult
import com.example.browser.DomExtractionParser
import com.example.browser.StructuredDomResult
import com.example.browser.UrlAllowlist
import com.example.protocol.CommandAction
import com.example.protocol.CommandArgs
import com.example.protocol.CommandError
import com.example.protocol.ErrorCode
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

enum class LocalPageTarget {
  NONE,
  TEST_PAGE,
  AUTOMATION_FIXTURE,
}

interface LocalWebViewBridge {
  val instanceId: Long
  fun loadUrl(url: String)
  fun evaluateJavascript(script: String, callback: (String?) -> Unit)
  fun stopLoading()
  fun currentUrl(): String?
}

interface PublicDemoRunner {
  suspend fun fetchFixedPublicDemo(timeoutMs: Long): WebExecutionOutcome
}

sealed interface WebExecutionOutcome {
  data class Succeeded(val result: JSONObject) : WebExecutionOutcome
  data class Failed(val code: ErrorCode, val message: String) : WebExecutionOutcome
}

/**
 * Executes validated, typed browser commands against isolated local WebView bridges
 * (or the connected-only short-lived public demo runner) with strict generation ID,
 * WebView instance ID, expected URL, and monotonic timeout guards.
 */
class WebExecutor(
  private val localTimeoutMs: Long = DEFAULT_LOCAL_TIMEOUT_MS,
  private val publicDemoTimeoutMs: Long = DEFAULT_PUBLIC_DEMO_TIMEOUT_MS,
) {
  private val generationCounter = AtomicLong(0L)

  @Volatile private var activeBridge: LocalWebViewBridge? = null
  @Volatile private var publicDemoRunner: PublicDemoRunner? = null
  @Volatile private var activePublicJob: Deferred<WebExecutionOutcome>? = null

  @Volatile private var activeGenerationId: Long = 0L
  @Volatile private var activeBridgeInstanceId: Long = 0L
  @Volatile private var activeExpectedUrl: String? = null
  @Volatile private var activePageLoadDeferred: CompletableDeferred<PageLoadSignal>? = null
  @Volatile private var currentLocalTarget: LocalPageTarget = LocalPageTarget.NONE

  sealed interface PageLoadSignal {
    data object Loaded : PageLoadSignal
    data class Failed(val code: ErrorCode, val message: String) : PageLoadSignal
  }

  @Synchronized
  fun bindLocalBridge(bridge: LocalWebViewBridge) {
    activeBridge = bridge
    activeBridgeInstanceId = bridge.instanceId
    currentLocalTarget = when (bridge.currentUrl()) {
      UrlAllowlist.APPROVED_TEST_URL -> LocalPageTarget.TEST_PAGE
      UrlAllowlist.APPROVED_FIXTURE_URL -> LocalPageTarget.AUTOMATION_FIXTURE
      else -> LocalPageTarget.NONE
    }
  }

  @Synchronized
  fun unbindLocalBridge(bridgeInstanceId: Long) {
    val current = activeBridge ?: return
    if (current.instanceId != bridgeInstanceId) return
    invalidateActiveLoad(ErrorCode.CANCELLED, "WebView detached during lifecycle change.")
    activeBridge = null
    activeBridgeInstanceId = 0L
    currentLocalTarget = LocalPageTarget.NONE
  }

  fun setPublicDemoRunner(runner: PublicDemoRunner?) {
    publicDemoRunner = runner
  }

  fun currentTarget(): LocalPageTarget = currentLocalTarget

  fun isFixtureLoaded(): Boolean = currentLocalTarget == LocalPageTarget.AUTOMATION_FIXTURE

  fun onPageStarted(bridgeInstanceId: Long, url: String?) {
    if (bridgeInstanceId != activeBridgeInstanceId) return
    val expected = activeExpectedUrl
    if (expected != null && url != expected) {
      onBlockedNavigation(bridgeInstanceId, url)
    } else if (!UrlAllowlist.isAllowedNavigation(url)) {
      onBlockedNavigation(bridgeInstanceId, url)
    }
  }

  fun onPageFinished(bridgeInstanceId: Long, url: String?) {
    if (bridgeInstanceId != activeBridgeInstanceId) return
    val expected = activeExpectedUrl
    if (!UrlAllowlist.isAllowedNavigation(url) || (expected != null && url != expected)) {
      onBlockedNavigation(bridgeInstanceId, url)
      return
    }
    currentLocalTarget = when (url) {
      UrlAllowlist.APPROVED_TEST_URL -> LocalPageTarget.TEST_PAGE
      UrlAllowlist.APPROVED_FIXTURE_URL -> LocalPageTarget.AUTOMATION_FIXTURE
      else -> LocalPageTarget.NONE
    }
    activePageLoadDeferred?.complete(PageLoadSignal.Loaded)
  }

  fun onMainFrameError(bridgeInstanceId: Long, description: String) {
    if (bridgeInstanceId != activeBridgeInstanceId) return
    activePageLoadDeferred?.complete(
      PageLoadSignal.Failed(
        ErrorCode.PAGE_LOAD_FAILED,
        description.ifBlank { "Local page load failed." },
      )
    )
  }

  fun onBlockedNavigation(bridgeInstanceId: Long, blockedUrl: String?) {
    if (bridgeInstanceId != activeBridgeInstanceId) return
    val target = blockedUrl?.take(64).orEmpty()
    val msg = if (target.isNotEmpty()) {
      "Blocked unexpected navigation to $target"
    } else {
      "Blocked unexpected navigation."
    }
    activePageLoadDeferred?.complete(PageLoadSignal.Failed(ErrorCode.BLOCKED_NAVIGATION, msg))
  }

  fun onRendererFailure(bridgeInstanceId: Long) {
    if (bridgeInstanceId != activeBridgeInstanceId) return
    currentLocalTarget = LocalPageTarget.NONE
    activePageLoadDeferred?.complete(
      PageLoadSignal.Failed(ErrorCode.RENDERER_GONE, "WebView renderer process failed.")
    )
  }

  fun cancelCurrentWork(code: ErrorCode = ErrorCode.CANCELLED, message: String = "Execution cancelled.") {
    activePublicJob?.cancel()
    invalidateActiveLoad(code, message)
    runCatching { activeBridge?.stopLoading() }
  }

  suspend fun loadInitialTestPage(): WebExecutionOutcome {
    val bridge = activeBridge
      ?: return WebExecutionOutcome.Failed(ErrorCode.NOT_READY, "Local WebView is not attached.")
    return loadUrlAndAwait(bridge, UrlAllowlist.APPROVED_TEST_URL)
  }

  suspend fun execute(
    action: CommandAction,
    args: CommandArgs,
    connectedModeSupported: Boolean,
  ): WebExecutionOutcome {
    if (action == CommandAction.OPEN_PUBLIC_DEMO) {
      if (!connectedModeSupported) {
        return WebExecutionOutcome.Failed(
          ErrorCode.UNSUPPORTED_ACTION,
          "Public demo is unavailable in the offline build.",
        )
      }
      val runner = publicDemoRunner
        ?: return WebExecutionOutcome.Failed(
          ErrorCode.NETWORK_UNAVAILABLE,
          "Public demo WebView runner is unavailable.",
        )
      return coroutineScope {
        val job = async { runner.fetchFixedPublicDemo(publicDemoTimeoutMs) }
        activePublicJob = job
        try {
          job.await()
        } catch (e: CancellationException) {
          if (!job.isCancelled || !kotlin.coroutines.coroutineContext[kotlinx.coroutines.Job]!!.isActive) throw e
          WebExecutionOutcome.Failed(ErrorCode.CANCELLED, "Public read cancelled.")
        } finally {
          if (activePublicJob === job) activePublicJob = null
        }
      }
    }

    val bridge = activeBridge
      ?: return WebExecutionOutcome.Failed(ErrorCode.NOT_READY, "Local WebView is not ready.")

    return when (action) {
      CommandAction.RUN_TEST -> executeRunTest(bridge)
      CommandAction.OPEN_FIXTURE -> executeOpenFixture(bridge)
      CommandAction.READ_FIXTURE -> {
        val field = (args as CommandArgs.ReadFixture).field
        executeReadFixture(bridge, field)
      }
      CommandAction.CLICK_FIXTURE -> {
        val target = (args as CommandArgs.ClickFixture).target
        executeClickFixture(bridge, target)
      }
      CommandAction.FILL_FIXTURE -> {
        val text = (args as CommandArgs.FillFixture).text
        executeFillFixture(bridge, text)
      }
      CommandAction.OPEN_PUBLIC_DEMO ->
        WebExecutionOutcome.Failed(ErrorCode.UNSUPPORTED_ACTION, "Unsupported action.")
    }
  }

  private suspend fun executeRunTest(bridge: LocalWebViewBridge): WebExecutionOutcome {
    return try {
      withTimeout(localTimeoutMs) {
        val loadOutcome = loadUrlAndAwait(bridge, UrlAllowlist.APPROVED_TEST_URL)
        if (loadOutcome is WebExecutionOutcome.Failed) {
          return@withTimeout loadOutcome
        }
        val gen = activeGenerationId
        var lastOutcome: WebExecutionOutcome =
          WebExecutionOutcome.Failed(ErrorCode.DOM_MISSING, "Diagnostic code not ready.")
        for (attempt in 0 until DOM_POLL_ATTEMPTS) {
          val raw = evaluateJs(bridge, gen, DomExtractionParser.EXTRACTION_SCRIPT)
            ?: return@withTimeout WebExecutionOutcome.Failed(
              ErrorCode.CANCELLED,
              "Stale or cancelled WebView evaluation.",
            )
          when (val parsed = DomExtractionParser.parseAndValidate(raw)) {
            is DomExtractionParseResult.Valid -> {
              return@withTimeout WebExecutionOutcome.Succeeded(
                JSONObject()
                  .put("title", parsed.data.pageTitle)
                  .put("code", parsed.data.testCode)
              )
            }
            is DomExtractionParseResult.Invalid -> {
              lastOutcome = WebExecutionOutcome.Failed(parsed.code, parsed.reason)
              if (attempt < DOM_POLL_ATTEMPTS - 1) delay(DOM_POLL_INTERVAL_MS)
            }
          }
        }
        lastOutcome
      }
    } catch (_: TimeoutCancellationException) {
      invalidateActiveLoad(ErrorCode.TIMEOUT, "The page did not finish in time.")
      WebExecutionOutcome.Failed(ErrorCode.TIMEOUT, "The page did not finish in time.")
    }
  }

  private suspend fun executeOpenFixture(bridge: LocalWebViewBridge): WebExecutionOutcome {
    return try {
      withTimeout(localTimeoutMs) {
        val loadOutcome = loadUrlAndAwait(bridge, UrlAllowlist.APPROVED_FIXTURE_URL)
        if (loadOutcome is WebExecutionOutcome.Failed) {
          return@withTimeout loadOutcome
        }
        val gen = activeGenerationId
        var lastOutcome: WebExecutionOutcome =
          WebExecutionOutcome.Failed(ErrorCode.DOM_MISSING, "Automation fixture elements missing.")
        for (attempt in 0 until DOM_POLL_ATTEMPTS) {
          val raw = evaluateJs(bridge, gen, DomExtractionParser.OPEN_FIXTURE_SCRIPT)
            ?: return@withTimeout WebExecutionOutcome.Failed(
              ErrorCode.CANCELLED,
              "Stale or cancelled WebView evaluation.",
            )
          when (val parsed = DomExtractionParser.parseOpenFixture(raw)) {
            is StructuredDomResult.Valid -> return@withTimeout WebExecutionOutcome.Succeeded(parsed.json)
            is StructuredDomResult.Invalid -> {
              lastOutcome = WebExecutionOutcome.Failed(parsed.code, parsed.reason)
              if (attempt < DOM_POLL_ATTEMPTS - 1) delay(DOM_POLL_INTERVAL_MS)
            }
          }
        }
        lastOutcome
      }
    } catch (_: TimeoutCancellationException) {
      invalidateActiveLoad(ErrorCode.TIMEOUT, "The automation fixture did not finish in time.")
      WebExecutionOutcome.Failed(ErrorCode.TIMEOUT, "The automation fixture did not finish in time.")
    }
  }

  private suspend fun executeReadFixture(
    bridge: LocalWebViewBridge,
    field: com.example.protocol.FixtureField,
  ): WebExecutionOutcome {
    if (currentLocalTarget != LocalPageTarget.AUTOMATION_FIXTURE) {
      return WebExecutionOutcome.Failed(
        ErrorCode.NOT_READY,
        "Automation fixture is not loaded. Run OPEN_FIXTURE first.",
      )
    }
    return try {
      withTimeout(localTimeoutMs) {
        val gen = generationCounter.incrementAndGet()
        activeGenerationId = gen
        val raw = evaluateJs(bridge, gen, DomExtractionParser.readFixtureScript(field))
          ?: return@withTimeout WebExecutionOutcome.Failed(ErrorCode.CANCELLED, "Evaluation cancelled.")
        when (val parsed = DomExtractionParser.parseReadFixture(field, raw)) {
          is StructuredDomResult.Valid -> WebExecutionOutcome.Succeeded(parsed.json)
          is StructuredDomResult.Invalid -> WebExecutionOutcome.Failed(parsed.code, parsed.reason)
        }
      }
    } catch (_: TimeoutCancellationException) {
      WebExecutionOutcome.Failed(ErrorCode.TIMEOUT, "Reading fixture timed out.")
    }
  }

  private suspend fun executeClickFixture(
    bridge: LocalWebViewBridge,
    target: com.example.protocol.FixtureTarget,
  ): WebExecutionOutcome {
    if (currentLocalTarget != LocalPageTarget.AUTOMATION_FIXTURE) {
      return WebExecutionOutcome.Failed(
        ErrorCode.NOT_READY,
        "Automation fixture is not loaded. Run OPEN_FIXTURE first.",
      )
    }
    return try {
      withTimeout(localTimeoutMs) {
        val gen = generationCounter.incrementAndGet()
        activeGenerationId = gen
        val raw = evaluateJs(bridge, gen, DomExtractionParser.clickFixtureScript(target))
          ?: return@withTimeout WebExecutionOutcome.Failed(ErrorCode.CANCELLED, "Evaluation cancelled.")
        when (val parsed = DomExtractionParser.parseClickFixture(target, raw)) {
          is StructuredDomResult.Valid -> WebExecutionOutcome.Succeeded(parsed.json)
          is StructuredDomResult.Invalid -> WebExecutionOutcome.Failed(parsed.code, parsed.reason)
        }
      }
    } catch (_: TimeoutCancellationException) {
      WebExecutionOutcome.Failed(ErrorCode.TIMEOUT, "Clicking fixture timed out.")
    }
  }

  private suspend fun executeFillFixture(
    bridge: LocalWebViewBridge,
    text: String,
  ): WebExecutionOutcome {
    if (currentLocalTarget != LocalPageTarget.AUTOMATION_FIXTURE) {
      return WebExecutionOutcome.Failed(
        ErrorCode.NOT_READY,
        "Automation fixture is not loaded. Run OPEN_FIXTURE first.",
      )
    }
    return try {
      withTimeout(localTimeoutMs) {
        val gen = generationCounter.incrementAndGet()
        activeGenerationId = gen
        val raw = evaluateJs(bridge, gen, DomExtractionParser.fillFixtureScript(text))
          ?: return@withTimeout WebExecutionOutcome.Failed(ErrorCode.CANCELLED, "Evaluation cancelled.")
        when (val parsed = DomExtractionParser.parseFillFixture(text, raw)) {
          is StructuredDomResult.Valid -> WebExecutionOutcome.Succeeded(parsed.json)
          is StructuredDomResult.Invalid -> WebExecutionOutcome.Failed(parsed.code, parsed.reason)
        }
      }
    } catch (_: TimeoutCancellationException) {
      WebExecutionOutcome.Failed(ErrorCode.TIMEOUT, "Filling fixture timed out.")
    }
  }

  private suspend fun loadUrlAndAwait(
    bridge: LocalWebViewBridge,
    targetUrl: String,
  ): WebExecutionOutcome {
    val gen = generationCounter.incrementAndGet()
    val deferred = CompletableDeferred<PageLoadSignal>()
    activeGenerationId = gen
    activeBridgeInstanceId = bridge.instanceId
    activeExpectedUrl = targetUrl
    activePageLoadDeferred = deferred

    withContext(Dispatchers.Main.immediate) {
      bridge.loadUrl(targetUrl)
    }

    return when (val signal = deferred.await()) {
      is PageLoadSignal.Loaded -> WebExecutionOutcome.Succeeded(JSONObject())
      is PageLoadSignal.Failed -> WebExecutionOutcome.Failed(signal.code, signal.message)
    }
  }

  private suspend fun evaluateJs(
    bridge: LocalWebViewBridge,
    expectedGenerationId: Long,
    script: String,
  ): String? {
    val deferred = CompletableDeferred<String?>()
    withContext(Dispatchers.Main.immediate) {
      if (expectedGenerationId != activeGenerationId || bridge.instanceId != activeBridgeInstanceId) {
        deferred.complete(null)
      } else {
        bridge.evaluateJavascript(script) { raw ->
          if (expectedGenerationId != activeGenerationId || bridge.instanceId != activeBridgeInstanceId) {
            deferred.complete(null)
          } else {
            deferred.complete(raw)
          }
        }
      }
    }
    return deferred.await()
  }

  private fun invalidateActiveLoad(code: ErrorCode, message: String) {
    activeGenerationId = generationCounter.incrementAndGet()
    activeExpectedUrl = null
    activePageLoadDeferred?.complete(PageLoadSignal.Failed(code, message))
    activePageLoadDeferred = null
  }

  companion object {
    const val DEFAULT_LOCAL_TIMEOUT_MS = 10_000L
    const val DEFAULT_PUBLIC_DEMO_TIMEOUT_MS = 20_000L
    private const val DOM_POLL_ATTEMPTS = 5
    private const val DOM_POLL_INTERVAL_MS = 40L
  }
}
