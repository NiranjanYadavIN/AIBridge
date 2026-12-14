package com.example.engine

import android.content.Context
import android.view.ViewGroup
import android.webkit.WebView
import com.example.BuildConfig
import com.example.browser.IsolatedWebViewConfigurator
import com.example.browser.RevaWebViewClient
import com.example.browser.UrlAllowlist
import com.example.transport.PlatformTransportFactory
import com.example.transport.RelayTransport
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Application-scoped runtime container for RevaBridge V2.
 * Never holds any Activity reference; WebViews hosted for active controller sessions
 * use ApplicationContext only and are destroyed immediately when the session stops.
 */
class RevaBridgeRuntime private constructor(
  private val appContext: Context,
) {
  val clock: ClockProvider = SystemClockProvider
  val runtimeScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  val sessionManager: SessionManager = SessionManager(clock)
  val historyStore: ActivityHistoryStore = ActivityHistoryStore(clock)
  val personalWorkflows = PersonalWorkflowStore(appContext)
  val webExecutor: WebExecutor = WebExecutor()
  val coordinator: ExecutionCoordinator = ExecutionCoordinator(
    webExecutor = webExecutor,
    sessionManager = sessionManager,
    historyStore = historyStore,
    clock = clock,
    connectedModeSupported = BuildConfig.CONNECTED_MODE,
  )
  val relayTransport: RelayTransport

  private val bridgeIdGen = AtomicLong(100L)
  private var controllerWebView: WebView? = null
  private var controllerBridge: LocalWebViewBridge? = null
  private var savedMainBridge: LocalWebViewBridge? = null

  init {
    PlatformTransportFactory.configurePublicDemoRunner(appContext, webExecutor)
    relayTransport = PlatformTransportFactory.createRelayTransport(
      context = appContext,
      coordinator = coordinator,
      clock = clock,
      scope = runtimeScope,
    )
  }

  fun nextBridgeInstanceId(): Long = bridgeIdGen.incrementAndGet()

  @Synchronized
  fun setMainBridge(bridge: LocalWebViewBridge?) {
    savedMainBridge = bridge
    if (controllerWebView == null && bridge != null) {
      webExecutor.bindLocalBridge(bridge)
    }
  }

  @Synchronized
  fun clearMainBridge(bridgeInstanceId: Long) {
    if (savedMainBridge?.instanceId == bridgeInstanceId) {
      savedMainBridge = null
    }
    webExecutor.unbindLocalBridge(bridgeInstanceId)
  }

  @Synchronized
  fun acquireControllerWebView(): Pair<WebView, LocalWebViewBridge> {
    val existingWv = controllerWebView
    val existingBridge = controllerBridge
    if (existingWv != null && existingBridge != null) {
      (existingWv.parent as? ViewGroup)?.removeView(existingWv)
      existingWv.onResume()
      webExecutor.bindLocalBridge(existingBridge)
      return existingWv to existingBridge
    }

    val instanceId = nextBridgeInstanceId()
    val wv = WebView(appContext)
    val assetLoader = IsolatedWebViewConfigurator.createLocalAssetLoader(appContext)
    val client = RevaWebViewClient(
      assetLoader = assetLoader,
      isAllowedNavigationUrl = UrlAllowlist::isAllowedNavigation,
      isAllowedResourceUrl = UrlAllowlist::isAllowedResource,
      onPageLoadStarted = { _, url -> webExecutor.onPageStarted(instanceId, url) },
      onPageLoadFinished = { _, url -> webExecutor.onPageFinished(instanceId, url) },
      onMainFrameLoadError = { _, desc -> webExecutor.onMainFrameError(instanceId, desc) },
      onBlockedNavigation = { _, blocked -> webExecutor.onBlockedNavigation(instanceId, blocked) },
      onRendererFailure = { webExecutor.onRendererFailure(instanceId) },
    )
    IsolatedWebViewConfigurator.configure(wv, client, webDebuggingEnabled = false)

    val bridge = object : LocalWebViewBridge {
      override val instanceId: Long = instanceId
      override fun loadUrl(url: String) = wv.loadUrl(url)
      override fun evaluateJavascript(script: String, callback: (String?) -> Unit) =
        wv.evaluateJavascript(script, callback)
      override fun stopLoading() = wv.stopLoading()
      override fun currentUrl(): String? = wv.url
    }
    controllerWebView = wv
    controllerBridge = bridge
    webExecutor.bindLocalBridge(bridge)
    return wv to bridge
  }

  @Synchronized
  fun releaseControllerWebViewFromScreen() {
    val wv = controllerWebView
    if (wv != null) {
      (wv.parent as? ViewGroup)?.removeView(wv)
      wv.onPause()
    }
    if (!sessionManager.refreshAndCheckActive()) {
      destroyControllerWebView()
    }
    savedMainBridge?.let { webExecutor.bindLocalBridge(it) }
  }

  @Synchronized
  fun destroyControllerWebView() {
    val bridge = controllerBridge
    if (bridge != null) {
      webExecutor.unbindLocalBridge(bridge.instanceId)
    }
    controllerWebView?.let { wv ->
      (wv.parent as? ViewGroup)?.removeView(wv)
      IsolatedWebViewConfigurator.destroy(wv)
    }
    controllerWebView = null
    controllerBridge = null
  }

  fun stopSessionAndCleanup() {
    coordinator.onUserStoppedSession()
    relayTransport.stopPolling()
    destroyControllerWebView()
    savedMainBridge?.let { webExecutor.bindLocalBridge(it) }
  }

  companion object {
    @Volatile private var instance: RevaBridgeRuntime? = null

    fun get(context: Context): RevaBridgeRuntime {
      return instance ?: synchronized(this) {
        instance ?: RevaBridgeRuntime(context.applicationContext).also { instance = it }
      }
    }
  }
}
