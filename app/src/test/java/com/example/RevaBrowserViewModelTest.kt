package com.example

import com.example.browser.ExecutionState
import com.example.browser.UrlAllowlist
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RevaBrowserViewModelTest {

  private val testDispatcher = StandardTestDispatcher()

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  private fun jsResult(title: String, code: String): String {
    return JSONObject.quote(
      JSONObject()
        .put("title", title)
        .put("hasCodeElement", true)
        .put("code", code)
        .toString()
    )
  }

  @Test
  fun `initial load transitions Loading to Ready and Run test extracts DOM values`() = runTest {
    val vm = RevaBrowserViewModel(executionTimeoutMs = 10_000L)
    val loadedUrls = mutableListOf<String>()
    var pendingJsCallback: ((String?) -> Unit)? = null

    vm.bindWebViewBridge(
      loadUrl = { url -> loadedUrls.add(url) },
      evaluateJavascript = { _, cb -> pendingJsCallback = cb },
    )

    assertEquals(ExecutionState.Loading, vm.executionState.value)
    assertEquals(listOf(UrlAllowlist.APPROVED_TEST_URL), loadedUrls)

    vm.onPageLoadFinished(UrlAllowlist.APPROVED_TEST_URL)
    assertEquals(ExecutionState.Ready, vm.executionState.value)

    vm.onRunTestClicked()
    assertEquals(ExecutionState.Running, vm.executionState.value)
    assertEquals(2, loadedUrls.size)

    vm.onPageLoadFinished(UrlAllowlist.APPROVED_TEST_URL)
    pendingJsCallback?.invoke(jsResult("RevaBrowser Test", "ZX89PL12"))

    val state = vm.executionState.value
    assertTrue(state is ExecutionState.Success)
    assertEquals("RevaBrowser Test", (state as ExecutionState.Success).pageTitle)
    assertEquals("ZX89PL12", state.testCode)
  }

  @Test
  fun `rapid button presses do not trigger overlapping executions`() = runTest {
    val vm = RevaBrowserViewModel()
    var loadCount = 0

    vm.bindWebViewBridge(
      loadUrl = { loadCount++ },
      evaluateJavascript = { _, _ -> },
    )
    vm.onPageLoadFinished(UrlAllowlist.APPROVED_TEST_URL)
    assertEquals(1, loadCount)

    vm.onRunTestClicked()
    vm.onRunTestClicked()
    vm.onRunTestClicked()

    assertEquals(2, loadCount)
    assertEquals(ExecutionState.Running, vm.executionState.value)
  }

  @Test
  fun `unexpected navigation and renderer failure produce Error state`() = runTest {
    val vm = RevaBrowserViewModel()
    vm.bindWebViewBridge(loadUrl = {}, evaluateJavascript = { _, _ -> })
    vm.onPageLoadFinished(UrlAllowlist.APPROVED_TEST_URL)

    vm.onRunTestClicked()
    vm.onUnexpectedNavigation("https://example.com")
    assertTrue(vm.executionState.value is ExecutionState.Error)

    vm.onRunTestClicked()
    vm.onRendererFailure()
    assertTrue(vm.executionState.value is ExecutionState.Error)
  }

  @Test
  fun `execution timeout transitions Running to Error`() = runTest {
    val vm = RevaBrowserViewModel(executionTimeoutMs = 10_000L)
    vm.bindWebViewBridge(loadUrl = {}, evaluateJavascript = { _, _ -> })
    vm.onPageLoadFinished(UrlAllowlist.APPROVED_TEST_URL)

    vm.onRunTestClicked()
    assertEquals(ExecutionState.Running, vm.executionState.value)

    advanceTimeBy(10_001L)
    assertTrue(vm.executionState.value is ExecutionState.Error)
  }

  @Test
  fun `stale callback from previous execution cannot overwrite newer execution`() = runTest {
    val vm = RevaBrowserViewModel()
    val callbacks = mutableListOf<(String?) -> Unit>()

    vm.bindWebViewBridge(
      loadUrl = {},
      evaluateJavascript = { _, cb -> callbacks.add(cb) },
    )
    vm.onPageLoadFinished(UrlAllowlist.APPROVED_TEST_URL)

    // Execution 1 times out / gets superseded
    vm.onRunTestClicked()
    vm.onPageLoadFinished(UrlAllowlist.APPROVED_TEST_URL)
    assertEquals(1, callbacks.size)

    // Simulate interruption & fresh execution 2
    vm.onUnexpectedNavigation("https://blocked.test")
    vm.onRunTestClicked()
    vm.onPageLoadFinished(UrlAllowlist.APPROVED_TEST_URL)
    assertEquals(2, callbacks.size)

    // Stale callback 1 fires after execution 2 began
    callbacks[0].invoke(jsResult("Old Title", "OLD12345"))
    assertEquals(ExecutionState.Running, vm.executionState.value)

    // Current callback 2 fires
    callbacks[1].invoke(jsResult("RevaBrowser Test", "NEW98765"))
    val finalState = vm.executionState.value as ExecutionState.Success
    assertEquals("NEW98765", finalState.testCode)
  }

  @Test
  fun `lifecycle interruption while Running transitions safely to Error`() = runTest {
    val vm = RevaBrowserViewModel()
    vm.bindWebViewBridge(loadUrl = {}, evaluateJavascript = { _, _ -> })
    vm.onPageLoadFinished(UrlAllowlist.APPROVED_TEST_URL)

    vm.onRunTestClicked()
    assertEquals(ExecutionState.Running, vm.executionState.value)

    vm.unbindWebViewBridge()
    assertTrue(vm.executionState.value is ExecutionState.Error)
  }
  @Test
  fun `recreated WebView never shows stale successful code for freshly loaded DOM`() = runTest {
    val vm = RevaBrowserViewModel()
    var callback: ((String?) -> Unit)? = null
    vm.bindWebViewBridge(loadUrl = {}, evaluateJavascript = { _, cb -> callback = cb })
    vm.onPageLoadFinished(UrlAllowlist.APPROVED_TEST_URL)
    vm.onRunTestClicked()
    vm.onPageLoadFinished(UrlAllowlist.APPROVED_TEST_URL)
    callback?.invoke(jsResult("RevaBrowser Test", "ZX89PL12"))
    assertTrue(vm.executionState.value is ExecutionState.Success)
    vm.unbindWebViewBridge()
    vm.bindWebViewBridge(loadUrl = {}, evaluateJavascript = { _, _ -> })
    assertEquals(ExecutionState.Loading, vm.executionState.value)
    vm.onPageLoadFinished(UrlAllowlist.APPROVED_TEST_URL)
    assertEquals(ExecutionState.Ready, vm.executionState.value)
  }

  @Test
  fun `shared command stages a draft without executing and invalid import clears it`() = runTest {
    val vm = RevaBrowserViewModel()
    val raw = """{"protocolVersion":1,"requestId":"8a2f7c91-4d63-4b85-a129-6e3c70f842d1","action":"RUN_TEST","args":{}}"""
    vm.importChatDraft(raw)
    assertEquals(RevaTab.AUTOMATION, vm.currentTab.value)
    assertEquals(raw, vm.chatDraft.value)
    assertEquals(null, vm.chatResult.value)
    assertEquals(null, vm.pendingApproval.value)
    assertEquals(false, vm.isActionBusy.value)
    vm.importChatDraft(raw + " trailing")
    assertEquals("", vm.chatDraft.value)
    assertTrue(vm.chatError.value != null)
    vm.importChatDraft("X".repeat(16385))
    assertEquals("", vm.chatDraft.value)
    assertTrue(vm.chatError.value != null)
  }
}
