package com.example

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.browser.DomExtractionParseResult
import com.example.browser.DomExtractionParser
import com.example.browser.ExecutionState
import com.example.browser.UrlAllowlist
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Coordinates the isolated WebView load/test lifecycle, stale-callback isolation,
 * bounded execution timeouts, and native Compose UI state.
 */
class RevaBrowserViewModel(
  private val executionTimeoutMs: Long = DEFAULT_TIMEOUT_MS,
) : ViewModel() {

  private enum class LoadMode {
    NONE,
    INITIAL_LOAD,
    TEST_RUN,
  }

  private val _executionState = MutableStateFlow<ExecutionState>(ExecutionState.Loading)
  val executionState: StateFlow<ExecutionState> = _executionState.asStateFlow()

  private var currentExecutionId: Long = 0L
  private var loadMode: LoadMode = LoadMode.NONE
  private var mainFrameErrorForRun: String? = null
  private var timeoutJob: Job? = null

  private var loadUrlCallback: ((String) -> Unit)? = null
  private var evaluateJsCallback: ((String, (String?) -> Unit) -> Unit)? = null

  fun bindWebViewBridge(
    loadUrl: (String) -> Unit,
    evaluateJavascript: (String, (String?) -> Unit) -> Unit,
  ) {
    loadUrlCallback = loadUrl
    evaluateJsCallback = evaluateJavascript
    startInitialLoad()
  }

  fun unbindWebViewBridge() {
    cancelTimeout()
    loadUrlCallback = null
    evaluateJsCallback = null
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
    loader(UrlAllowlist.APPROVED_TEST_URL)
  }

  fun onRunTestClicked() {
    val current = _executionState.value
    if (current is ExecutionState.Running || current is ExecutionState.Loading) {
      return
    }
    val loader = loadUrlCallback ?: run {
      _executionState.value = ExecutionState.Error("WebView is not ready.")
      return
    }

    cancelTimeout()
    val executionId = ++currentExecutionId
    loadMode = LoadMode.TEST_RUN
    mainFrameErrorForRun = null
    _executionState.value = ExecutionState.Running

    startTimeout(executionId)
    loader(UrlAllowlist.APPROVED_TEST_URL)
  }

  fun onPageLoadStarted(url: String?) {
    if (!UrlAllowlist.isAllowedNavigation(url)) {
      onUnexpectedNavigation(url)
    }
  }

  fun onMainFrameLoadError(description: String) {
    if (loadMode == LoadMode.NONE) return
    mainFrameErrorForRun = description.ifBlank { "Failed to load local test page." }
    if (loadMode == LoadMode.INITIAL_LOAD) {
      loadMode = LoadMode.NONE
      _executionState.value = ExecutionState.Error(mainFrameErrorForRun!!)
    }
  }

  fun onUnexpectedNavigation(blockedUrl: String?) {
    val activeMode = loadMode
    if (activeMode == LoadMode.TEST_RUN || activeMode == LoadMode.INITIAL_LOAD) {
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
    }
  }

  fun onRendererFailure() {
    cancelTimeout()
    currentExecutionId += 1L
    loadMode = LoadMode.NONE
    _executionState.value = ExecutionState.Error("WebView renderer process failed.")
  }

  fun onPageLoadFinished(loadedUrl: String?) {
    val executionId = currentExecutionId
    val activeMode = loadMode

    if (activeMode == LoadMode.NONE) return

    if (!UrlAllowlist.isAllowedNavigation(loadedUrl)) {
      onUnexpectedNavigation(loadedUrl)
      return
    }

    val errorDescription = mainFrameErrorForRun
    if (errorDescription != null) {
      cancelTimeout()
      loadMode = LoadMode.NONE
      _executionState.value = ExecutionState.Error(errorDescription)
      return
    }

    when (activeMode) {
      LoadMode.INITIAL_LOAD -> {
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
      LoadMode.NONE -> Unit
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
      }
      is DomExtractionParseResult.Invalid -> {
        _executionState.value = ExecutionState.Error(parsed.reason)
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
          _executionState.value =
            ExecutionState.Error("Test execution timed out after ${executionTimeoutMs / 1000} seconds.")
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
  }

  companion object {
    const val DEFAULT_TIMEOUT_MS = 10_000L
  }
}
