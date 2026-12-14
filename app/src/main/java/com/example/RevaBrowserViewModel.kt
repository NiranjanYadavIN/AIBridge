package com.example

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.browser.DomExtractionParseResult
import com.example.browser.DomExtractionParser
import com.example.browser.ExecutionState
import com.example.browser.UrlAllowlist
import com.example.engine.ActivityEntry
import com.example.engine.AutomationResultSnapshot
import com.example.engine.CoordinatorPhase
import com.example.engine.LocalPageTarget
import com.example.engine.LocalWebViewBridge
import com.example.engine.PendingApproval
import com.example.engine.PersonalPlan
import com.example.engine.PersonalTemplate
import com.example.engine.SavedPersonalWorkflow
import com.example.engine.RevaBridgeRuntime
import com.example.engine.SessionSnapshot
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
import com.example.transport.ConnectionStatus
import com.example.transport.ConnectionUiState
import com.example.ui.theme.ThemePreference
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class RevaTab(val route: String) {
  HOME("home"),
  AUTOMATION("automation"),
  CONNECTION("connection"),
  ACTIVITY("activity"),
  SETTINGS("settings"),
}

/**
 * Coordinates the isolated WebView load/test lifecycle, stale-callback isolation,
 * bounded execution timeouts, shared CommandEngine delegation, and native Compose UI state.
 */
class RevaBrowserViewModel(
  private val executionTimeoutMs: Long = DEFAULT_TIMEOUT_MS,
  private val runtime: RevaBridgeRuntime? = null,
) : ViewModel() {

  private enum class LoadMode {
    NONE,
    INITIAL_LOAD,
    TEST_RUN,
    ENGINE_MANAGED,
  }

  private val bridgeInstanceCounter = AtomicLong(1L)

  private val _executionState = MutableStateFlow<ExecutionState>(ExecutionState.Loading)
  val executionState: StateFlow<ExecutionState> = _executionState.asStateFlow()

  private val _currentTab = MutableStateFlow(RevaTab.HOME)
  val currentTab: StateFlow<RevaTab> = _currentTab.asStateFlow()

  private val _themePreference = MutableStateFlow(ThemePreference.LIGHT)
  val themePreference: StateFlow<ThemePreference> = _themePreference.asStateFlow()

  private val _localTarget = MutableStateFlow(LocalPageTarget.NONE)
  val localTarget: StateFlow<LocalPageTarget> = _localTarget.asStateFlow()

  private val _fixtureInputText = MutableStateFlow("")
  val fixtureInputText: StateFlow<String> = _fixtureInputText.asStateFlow()

  private val _selectedReadField = MutableStateFlow(FixtureField.COUNTER)
  val selectedReadField: StateFlow<FixtureField> = _selectedReadField.asStateFlow()

  private val _isPairing = MutableStateFlow(false)
  val isPairing: StateFlow<Boolean> = _isPairing.asStateFlow()

  private val _pairingInlineError = MutableStateFlow<String?>(null)
  val pairingInlineError: StateFlow<String?> = _pairingInlineError.asStateFlow()

  private val _chatResult = MutableStateFlow<String?>(null)
  val chatResult: StateFlow<String?> = _chatResult.asStateFlow()
  private val _chatError = MutableStateFlow<String?>(null)
  val chatError: StateFlow<String?> = _chatError.asStateFlow()
  private var chatRequestId: String? = null
  private var planStopRequested = false
  private var stagedWorkflow: PersonalTemplate? = null
  private val _planProgress = MutableStateFlow<String?>(null)
  val planProgress: StateFlow<String?> = _planProgress.asStateFlow()
  val savedWorkflows: StateFlow<List<SavedPersonalWorkflow>> =
    runtime?.personalWorkflows?.saved ?: MutableStateFlow(emptyList<SavedPersonalWorkflow>()).asStateFlow()

  fun stageTemplate(template: PersonalTemplate) {
    if (isChatImportBusy() || (template == PersonalTemplate.PUBLIC_READ && !BuildConfig.CONNECTED_MODE)) return
    importChatDraft(template.plan())
    stagedWorkflow = template
  }

  fun saveWorkflow(template: PersonalTemplate) {
    if (!isChatImportBusy() && (template != PersonalTemplate.PUBLIC_READ || BuildConfig.CONNECTED_MODE))
      runtime?.personalWorkflows?.save(template)
  }

  fun removeWorkflow(template: PersonalTemplate) {
    if (!isChatImportBusy()) runtime?.personalWorkflows?.remove(template)
  }
  private val _chatDraft = MutableStateFlow("")
  val chatDraft: StateFlow<String> = _chatDraft.asStateFlow()

  fun updateChatDraft(raw: String) {
    if (isChatImportBusy()) return
    if (raw.length <= PersonalPlan.MAX_PLAN_BYTES &&
      raw.toByteArray(Charsets.UTF_8).size <= PersonalPlan.MAX_PLAN_BYTES) {
      if (raw != _chatDraft.value) stagedWorkflow = null
      _chatDraft.value = raw
      _chatError.value = null
    } else {
      _chatError.value = "Command or plan exceeds 32 KiB."
    }
  }

  private fun isChatImportBusy(): Boolean =
    _isActionBusy.value || coordinatorPhase.value != CoordinatorPhase.IDLE

  fun importChatDraft(raw: String?) {
    if (isChatImportBusy()) {
      _chatError.value = "Finish or stop the current command before importing."
      return
    }
    selectTab(RevaTab.AUTOMATION)
    stagedWorkflow = null
    // Only stage validated JSON; never execute or approve from share/clipboard.
    when (val validated = PersonalPlan.validate(raw)) {
      is PersonalPlan.Validation.Valid -> {
        _chatDraft.value = raw.orEmpty()
        _chatError.value = null
      }
      is PersonalPlan.Validation.Invalid -> {
        _chatDraft.value = ""
        _chatError.value = validated.message
      }
    }
  }

  private val _isActionBusy = MutableStateFlow(false)
  val isActionBusy: StateFlow<Boolean> = _isActionBusy.asStateFlow()

  val sessionState: StateFlow<SessionSnapshot> =
    runtime?.sessionManager?.state ?: MutableStateFlow(SessionSnapshot()).asStateFlow()

  val connectionState: StateFlow<ConnectionUiState> =
    runtime?.relayTransport?.connectionState
      ?: MutableStateFlow(
        ConnectionUiState(
          connectedFlavorSupported = BuildConfig.CONNECTED_MODE,
          status = if (BuildConfig.CONNECTED_MODE) {
            ConnectionStatus.DISCONNECTED
          } else {
            ConnectionStatus.UNAVAILABLE_IN_OFFLINE
          },
        )
      ).asStateFlow()

  val pendingApproval: StateFlow<PendingApproval?> =
    runtime?.coordinator?.pendingApproval ?: MutableStateFlow<PendingApproval?>(null).asStateFlow()

  val lastAutomationResult: StateFlow<AutomationResultSnapshot?> =
    runtime?.coordinator?.lastAutomationResult
      ?: MutableStateFlow<AutomationResultSnapshot?>(null).asStateFlow()

  val activityEntries: StateFlow<List<ActivityEntry>> =
    runtime?.historyStore?.entries ?: MutableStateFlow<List<ActivityEntry>>(emptyList()).asStateFlow()

  val coordinatorPhase: StateFlow<CoordinatorPhase> =
    runtime?.coordinator?.phase ?: MutableStateFlow(CoordinatorPhase.IDLE).asStateFlow()

  private var currentExecutionId: Long = 0L
  private var activeRunStartedEpochMs: Long = 0L
  private var activeRunRequestId: String = ""
  private var loadMode: LoadMode = LoadMode.NONE
  private var mainFrameErrorForRun: String? = null
  private var timeoutJob: Job? = null
  private var sessionTickJob: Job? = null

  private var boundBridgeInstanceId: Long = 0L
  private var loadUrlCallback: ((String) -> Unit)? = null
  private var evaluateJsCallback: ((String, (String?) -> Unit) -> Unit)? = null
  private var stopLoadingCallback: (() -> Unit)? = null
  private var currentUrlProvider: (() -> String?)? = null

  fun selectTab(tab: RevaTab) {
    _currentTab.value = tab
  }

  fun setThemePreference(pref: ThemePreference) {
    _themePreference.value = pref
  }

  fun updateFixtureInputText(text: String) {
    if (text.codePointCount(0, text.length) <= CommandValidator.MAX_FILL_CODE_POINTS) {
      _fixtureInputText.value = text
    }
  }

  fun selectReadField(field: FixtureField) {
    _selectedReadField.value = field
  }

  fun bindWebViewBridge(
    loadUrl: (String) -> Unit,
    evaluateJavascript: (String, (String?) -> Unit) -> Unit,
    stopLoading: () -> Unit = {},
    currentUrl: () -> String? = { null },
  ) {
    loadUrlCallback = loadUrl
    evaluateJsCallback = evaluateJavascript
    stopLoadingCallback = stopLoading
    currentUrlProvider = currentUrl

    val instanceId = bridgeInstanceCounter.incrementAndGet()
    boundBridgeInstanceId = instanceId

    runtime?.setMainBridge(
      object : LocalWebViewBridge {
        override val instanceId: Long = instanceId
        override fun loadUrl(url: String) = loadUrl(url)
        override fun evaluateJavascript(script: String, callback: (String?) -> Unit) =
          evaluateJavascript(script, callback)
        override fun stopLoading() = stopLoading()
        override fun currentUrl(): String? = currentUrl()
      }
    )

    // A newly attached WebView creates a new random code. Never display the old
    // success result next to the new DOM. Require an explicit new test.
    startInitialLoad()
  }

  fun unbindWebViewBridge() {
    cancelTimeout()
    val prevId = boundBridgeInstanceId
    if (prevId != 0L) {
      runtime?.clearMainBridge(prevId)
    }
    loadUrlCallback = null
    evaluateJsCallback = null
    stopLoadingCallback = null
    currentUrlProvider = null
    currentExecutionId += 1L
    loadMode = LoadMode.NONE
    mainFrameErrorForRun = null
    if (_executionState.value is ExecutionState.Running) {
      _executionState.value = ExecutionState.Error("Test interrupted by screen lifecycle change.")
    }
  }

  fun startInitialLoad() {
    val loader = loadUrlCallback ?: return
    cancelTimeout()
    currentExecutionId += 1L
    loadMode = LoadMode.INITIAL_LOAD
    mainFrameErrorForRun = null
    _executionState.value = ExecutionState.Loading
    val id = currentExecutionId
    timeoutJob = viewModelScope.launch {
      delay(executionTimeoutMs)
      if (loadMode == LoadMode.INITIAL_LOAD && currentExecutionId == id) {
        loadMode = LoadMode.NONE
        currentExecutionId += 1
        _executionState.value = ExecutionState.Error("Local page did not load. Run test to retry.")
      }
    }
    loader(UrlAllowlist.APPROVED_TEST_URL)
  }

  fun onRunTestClicked() {
    val current = _executionState.value
    if (_isActionBusy.value || current is ExecutionState.Running || current is ExecutionState.Loading) {
      return
    }
    if (runtime?.coordinator?.phase?.value != null &&
      runtime.coordinator.phase.value != CoordinatorPhase.IDLE
    ) {
      _executionState.value = ExecutionState.Error("Another command is currently running.")
      return
    }
    val loader = loadUrlCallback ?: run {
      _executionState.value = ExecutionState.Error("WebView is not ready.")
      return
    }

    cancelTimeout()
    val executionId = ++currentExecutionId
    activeRunStartedEpochMs = runtime?.clock?.currentTimeMillis() ?: System.currentTimeMillis()
    activeRunRequestId = UUID.randomUUID().toString()
    loadMode = LoadMode.TEST_RUN
    mainFrameErrorForRun = null
    _executionState.value = ExecutionState.Running

    startTimeout(executionId)
    loader(UrlAllowlist.APPROVED_TEST_URL)
  }

  fun onPageLoadStarted(url: String?) {
    runtime?.webExecutor?.onPageStarted(boundBridgeInstanceId, url)
    if (!UrlAllowlist.isAllowedNavigation(url)) {
      onUnexpectedNavigation(url)
    }
  }

  fun onMainFrameLoadError(description: String) {
    runtime?.webExecutor?.onMainFrameError(boundBridgeInstanceId, description)
    if (loadMode == LoadMode.NONE || loadMode == LoadMode.ENGINE_MANAGED) return
    mainFrameErrorForRun = description.ifBlank { "Failed to load local test page." }
    if (loadMode == LoadMode.INITIAL_LOAD) {
      loadMode = LoadMode.NONE
      _executionState.value = ExecutionState.Error(mainFrameErrorForRun!!)
    }
  }

  fun onUnexpectedNavigation(blockedUrl: String?) {
    runtime?.webExecutor?.onBlockedNavigation(boundBridgeInstanceId, blockedUrl)
    val activeMode = loadMode
    if (
      activeMode == LoadMode.TEST_RUN ||
      activeMode == LoadMode.INITIAL_LOAD
    ) {
      cancelTimeout()
      currentExecutionId += 1L
      loadMode = LoadMode.NONE
      val target = blockedUrl?.take(64).orEmpty()
      val msg =
        if (target.isNotEmpty()) {
          "Blocked unexpected navigation to $target"
        } else {
          "Blocked unexpected navigation."
        }
      _executionState.value = ExecutionState.Error(msg)
      recordManualTestFailure(ErrorCode.BLOCKED_NAVIGATION, msg)
    }
  }

  fun onRendererFailure() {
    runtime?.webExecutor?.onRendererFailure(boundBridgeInstanceId)
    cancelTimeout()
    currentExecutionId += 1L
    loadMode = LoadMode.NONE
    _localTarget.value = LocalPageTarget.NONE
    _executionState.value = ExecutionState.Error("WebView renderer process failed.")
    recordManualTestFailure(ErrorCode.RENDERER_GONE, "WebView renderer process failed.")
  }

  fun onPageLoadFinished(loadedUrl: String?) {
    runtime?.webExecutor?.onPageFinished(boundBridgeInstanceId, loadedUrl)
    if (loadedUrl == UrlAllowlist.APPROVED_TEST_URL) {
      _localTarget.value = LocalPageTarget.TEST_PAGE
    } else if (loadedUrl == UrlAllowlist.APPROVED_FIXTURE_URL) {
      _localTarget.value = LocalPageTarget.AUTOMATION_FIXTURE
    }

    val executionId = currentExecutionId
    val activeMode = loadMode

    if (activeMode == LoadMode.NONE || activeMode == LoadMode.ENGINE_MANAGED) return

    if (!UrlAllowlist.isAllowedNavigation(loadedUrl)) {
      onUnexpectedNavigation(loadedUrl)
      return
    }

    val errorDescription = mainFrameErrorForRun
    if (errorDescription != null) {
      cancelTimeout()
      loadMode = LoadMode.NONE
      _executionState.value = ExecutionState.Error(errorDescription)
      recordManualTestFailure(ErrorCode.PAGE_LOAD_FAILED, errorDescription)
      return
    }

    when (activeMode) {
      LoadMode.INITIAL_LOAD -> {
        cancelTimeout()
        loadMode = LoadMode.NONE
        _executionState.value = ExecutionState.Ready
      }
      LoadMode.TEST_RUN -> {
        val evaluator = evaluateJsCallback
        if (evaluator == null) {
          cancelTimeout()
          loadMode = LoadMode.NONE
          _executionState.value = ExecutionState.Error("WebView bridge is unavailable.")
          return
        }
        evaluator(DomExtractionParser.EXTRACTION_SCRIPT) { rawResult ->
          onJavascriptEvaluated(executionId, rawResult)
        }
      }
      LoadMode.NONE, LoadMode.ENGINE_MANAGED -> Unit
    }
  }

  fun onJavascriptEvaluated(executionId: Long, rawJsResult: String?) {
    if (executionId != currentExecutionId || loadMode != LoadMode.TEST_RUN) {
      return
    }
    cancelTimeout()
    loadMode = LoadMode.NONE

    when (val parsed = DomExtractionParser.parseAndValidate(rawJsResult)) {
      is DomExtractionParseResult.Valid -> {
        _executionState.value =
          ExecutionState.Success(
            pageTitle = parsed.data.pageTitle,
            testCode = parsed.data.testCode,
          )
        recordManualTestSuccess(parsed.data.pageTitle, parsed.data.testCode)
      }
      is DomExtractionParseResult.Invalid -> {
        _executionState.value = ExecutionState.Error(parsed.reason)
        recordManualTestFailure(parsed.code, parsed.reason)
      }
    }
  }

  private fun recordManualTestSuccess(title: String, code: String) {
    val rt = runtime ?: return
    val now = rt.clock.currentTimeMillis()
    val duration = (now - activeRunStartedEpochMs).coerceAtLeast(0L)
    rt.historyStore.record(
      ActivityEntry(
        requestId = activeRunRequestId.ifBlank { UUID.randomUUID().toString() },
        action = CommandAction.RUN_TEST,
        status = CommandStatus.SUCCEEDED,
        source = CommandSource.MANUAL,
        timestampIso = rt.clock.isoUtcFromEpoch(now),
        epochMs = now,
        durationMs = duration,
        shortResult = "Code $code ($title)",
      )
    )
  }

  private fun recordManualTestFailure(errorCode: ErrorCode, reason: String) {
    val rt = runtime ?: return
    if (activeRunRequestId.isBlank()) return
    val now = rt.clock.currentTimeMillis()
    val duration = (now - activeRunStartedEpochMs).coerceAtLeast(0L)
    rt.historyStore.record(
      ActivityEntry(
        requestId = activeRunRequestId,
        action = CommandAction.RUN_TEST,
        status = CommandStatus.FAILED,
        source = CommandSource.MANUAL,
        timestampIso = rt.clock.isoUtcFromEpoch(now),
        epochMs = now,
        durationMs = duration,
        shortResult = "${errorCode.wireName}: $reason",
        errorCode = errorCode,
      )
    )
    activeRunRequestId = ""
  }

  // Pasted JSON is untrusted. Only the existing allowlisted command schema is accepted.
  // The coordinator shows its own exact-payload approval before touching the DOM.
  fun executeChatCommand(raw: String) {
    val rt = runtime ?: return
    if (_isActionBusy.value || rt.coordinator.phase.value != CoordinatorPhase.IDLE ||
      _executionState.value is ExecutionState.Running || _executionState.value is ExecutionState.Loading) return
    _chatResult.value = null
    _chatError.value = null
    val validated = PersonalPlan.validate(raw)
    if (validated is PersonalPlan.Validation.Invalid) {
      _chatError.value = validated.message
      return
    }
    val plan = validated as PersonalPlan.Validation.Valid
    val workflow = stagedWorkflow.takeIf { raw == _chatDraft.value }
    stagedWorkflow = null
    planStopRequested = false
    _isActionBusy.value = true
    loadMode = LoadMode.ENGINE_MANAGED
    viewModelScope.launch {
      try {
        val outcome = PersonalPlan.run(
          requests = plan.requests,
          shouldStop = { planStopRequested || !rt.coordinator.isForeground() },
          execute = { request ->
            rt.coordinator.executeCommand(request, requiresForeground = true, scopeForCountdown = viewModelScope)
          },
          onStep = { index, request ->
            chatRequestId = request.requestId
            _planProgress.value = "Step ${index + 1} of ${plan.requests.size}: ${request.action.wireName}"
          },
          onResponse = { response ->
            _localTarget.value = rt.webExecutor.currentTarget()
            if (response.action == CommandAction.RUN_TEST && response.status == CommandStatus.SUCCEEDED) {
              val title = response.result?.optString("title").orEmpty()
              val code = response.result?.optString("code").orEmpty()
              _executionState.value = if (title.isNotBlank() && code.matches(Regex("[A-Z0-9]{8}")))
                ExecutionState.Success(title, code) else ExecutionState.Ready
            } else {
              _executionState.value = ExecutionState.Ready
            }
          },
        )
        if (outcome.status == "EXPIRED") rt.webExecutor.cancelCurrentWork(ErrorCode.EXPIRED, "Plan deadline reached.")
        _chatResult.value = if (!plan.isPlan && outcome.responses.size == 1)
          outcome.responses.single().toJsonObject().toString(2) else outcome.json().toString(2)
        if (outcome.status == "SUCCEEDED" && workflow != null) {
          outcome.responses.lastOrNull()?.let { rt.personalWorkflows.record(workflow, it) }
        }
      } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
      } catch (e: Exception) {
        _chatError.value = "Execution interrupted. Check the page before retrying."
      } finally {
        chatRequestId = null
        _planProgress.value = null
        if (loadMode == LoadMode.ENGINE_MANAGED) loadMode = LoadMode.NONE
        _isActionBusy.value = false
      }
    }
  }

  fun stopChatCommand() {
    planStopRequested = true
    val id = chatRequestId ?: return
    runtime?.coordinator?.cancelRequestById(id, ErrorCode.CANCELLED, "Stopped by user.")
  }

  fun clearChatResult() {
    if (!_isActionBusy.value) {
      _chatResult.value = null
      _chatError.value = null
    }
  }

  fun executeManualEngineAction(action: CommandAction, args: CommandArgs = CommandArgs.Empty) {
    val rt = runtime ?: return
    if (_isActionBusy.value || rt.coordinator.phase.value != CoordinatorPhase.IDLE ||
      _executionState.value is ExecutionState.Running || _executionState.value is ExecutionState.Loading) return
    val reqId = UUID.randomUUID().toString()
    val rawJson = CommandValidator.buildRequestJson(reqId, action, args)
    val validation = CommandValidator.validateJson(
      rawJson = rawJson,
      source = CommandSource.MANUAL,
      sourceOrigin = "manual_ui",
    )
    if (validation is CommandValidationResult.Invalid) {
      _pairingInlineError.value = validation.message
      return
    }
    val req = (validation as CommandValidationResult.Valid).request
    viewModelScope.launch {
      _isActionBusy.value = true
      val prevMode = loadMode
      loadMode = LoadMode.ENGINE_MANAGED
      try {
        rt.coordinator.executeCommand(
          request = req,
          requiresForeground = false,
          scopeForCountdown = viewModelScope,
        )
        _localTarget.value = rt.webExecutor.currentTarget()
      } finally {
        if (loadMode == LoadMode.ENGINE_MANAGED) {
          loadMode = prevMode
        }
        _isActionBusy.value = false
      }
    }
  }

  fun onToggleSession(enable: Boolean) {
    if (!enable) stopChatCommand()
    val rt = runtime ?: return
    if (enable) {
      rt.sessionManager.enableSession()
      startSessionTicker()
    } else {
      sessionTickJob?.cancel()
      rt.stopSessionAndCleanup()
    }
  }

  fun onPairRelay(origin: String, pairingSecret: String) {
    val rt = runtime ?: return
    viewModelScope.launch {
      _isPairing.value = true
      _pairingInlineError.value = null
      val res = rt.relayTransport.pair(origin, pairingSecret)
      _pairingInlineError.value = res.exceptionOrNull()?.message
      _isPairing.value = false
    }
  }

  fun onToggleRemotePolling(enable: Boolean) {
    val rt = runtime ?: return
    if (enable) {
      if (!rt.sessionManager.refreshAndCheckActive()) {
        rt.sessionManager.enableSession()
        startSessionTicker()
      }
      rt.relayTransport.startForegroundPolling()
    } else {
      rt.relayTransport.stopPolling()
    }
  }

  fun onStopAndRevoke() {
    stopChatCommand()
    val rt = runtime ?: return
    sessionTickJob?.cancel()
    viewModelScope.launch {
      rt.stopSessionAndCleanup()
      rt.relayTransport.stopAndRevoke()
      _pairingInlineError.value = null
    }
  }

  fun onApprovePending(requestId: String, payloadHash: String) {
    runtime?.coordinator?.approvePending(requestId, payloadHash)
  }

  fun onDenyPending(requestId: String) {
    runtime?.coordinator?.denyPending(requestId)
  }

  fun onClearHistory() {
    runtime?.historyStore?.clear()
  }

  fun exportRedactedHistoryJson(): String {
    return runtime?.historyStore?.exportRedactedJson()
      ?: """{"scope":"current_session_in_memory","count":0,"entries":[]}"""
  }

  fun onAppForegrounded() {
    runtime?.coordinator?.setForeground(true)
    runtime?.relayTransport?.onAppForegrounded()
  }

  fun onAppBackgrounded() {
    planStopRequested = true
    runtime?.coordinator?.setForeground(false)
    runtime?.relayTransport?.onAppBackgrounded()
  }

  private fun startSessionTicker() {
    sessionTickJob?.cancel()
    val rt = runtime ?: return
    sessionTickJob = viewModelScope.launch {
      while (isActive) {
        if (!rt.sessionManager.refreshAndCheckActive()) {
          rt.stopSessionAndCleanup()
          break
        }
        delay(1_000L)
      }
    }
  }

  private fun startTimeout(executionId: Long) {
    timeoutJob =
      viewModelScope.launch {
        delay(executionTimeoutMs)
        if (executionId == currentExecutionId && loadMode == LoadMode.TEST_RUN) {
          currentExecutionId += 1L
          loadMode = LoadMode.NONE
          val msg = "Test execution timed out after ${executionTimeoutMs / 1000} seconds."
          _executionState.value = ExecutionState.Error(msg)
          recordManualTestFailure(ErrorCode.TIMEOUT, msg)
        }
      }
  }

  private fun cancelTimeout() {
    timeoutJob?.cancel()
    timeoutJob = null
  }

  override fun onCleared() {
    super.onCleared()
    cancelTimeout()
    sessionTickJob?.cancel()
  }

  class Factory(
    private val runtime: RevaBridgeRuntime,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
      return RevaBrowserViewModel(runtime = runtime) as T
    }
  }

  companion object {
    const val DEFAULT_TIMEOUT_MS = 10_000L
  }
}
