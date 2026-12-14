package com.example.ui

import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.RevaBrowserViewModel
import com.example.RevaTab
import com.example.browser.ExecutionState
import com.example.browser.ExecutionStatus
import com.example.browser.IsolatedWebViewConfigurator
import com.example.browser.RevaWebViewClient
import com.example.browser.UrlAllowlist
import com.example.protocol.CommandAction
import com.example.protocol.CommandArgs
import com.example.ui.components.ApprovalBottomSheet
import com.example.ui.screens.ActivityScreen
import com.example.ui.screens.AutomationScreen
import com.example.ui.screens.ChatCommandPanel
import com.example.ui.screens.PersonalTasksPanel
import com.example.ui.screens.ConnectionScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.StatusReadyBgDark
import com.example.ui.theme.StatusReadyBgLight
import com.example.ui.theme.StatusReadyFgDark
import com.example.ui.theme.StatusReadyFgLight
import com.example.ui.theme.StatusSuccessBgDark
import com.example.ui.theme.StatusSuccessBgLight
import com.example.ui.theme.StatusSuccessFgDark
import com.example.ui.theme.StatusSuccessFgLight
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RevaBrowserScreen(
  viewModel: RevaBrowserViewModel,
  modifier: Modifier = Modifier,
) {
  val executionState by viewModel.executionState.collectAsStateWithLifecycle()
  val currentTab by viewModel.currentTab.collectAsStateWithLifecycle()
  val themePreference by viewModel.themePreference.collectAsStateWithLifecycle()
  val localTarget by viewModel.localTarget.collectAsStateWithLifecycle()
  val fixtureInputText by viewModel.fixtureInputText.collectAsStateWithLifecycle()
  val selectedReadField by viewModel.selectedReadField.collectAsStateWithLifecycle()
  val isPairing by viewModel.isPairing.collectAsStateWithLifecycle()
  val pairingInlineError by viewModel.pairingInlineError.collectAsStateWithLifecycle()
  val isActionBusy by viewModel.isActionBusy.collectAsStateWithLifecycle()
  val phase by viewModel.coordinatorPhase.collectAsStateWithLifecycle()
  val chatResult by viewModel.chatResult.collectAsStateWithLifecycle()
  val chatError by viewModel.chatError.collectAsStateWithLifecycle()
  val chatDraft by viewModel.chatDraft.collectAsStateWithLifecycle()
  val planProgress by viewModel.planProgress.collectAsStateWithLifecycle()
  val savedWorkflows by viewModel.savedWorkflows.collectAsStateWithLifecycle()
  val engineBusy = isActionBusy || phase != com.example.engine.CoordinatorPhase.IDLE || executionState is ExecutionState.Running || executionState is ExecutionState.Loading
  val sessionState by viewModel.sessionState.collectAsStateWithLifecycle()
  val connectionState by viewModel.connectionState.collectAsStateWithLifecycle()
  val pendingApproval by viewModel.pendingApproval.collectAsStateWithLifecycle()
  val lastAutomationResult by viewModel.lastAutomationResult.collectAsStateWithLifecycle()
  val activityEntries by viewModel.activityEntries.collectAsStateWithLifecycle()

  val lifecycleOwner = LocalLifecycleOwner.current
  val snackbarHostState = remember { SnackbarHostState() }
  val uiScope = rememberCoroutineScope()
  var activeWebView by remember { mutableStateOf<WebView?>(null) }
  var webViewExpanded by remember { mutableStateOf(false) }

  BackHandler(enabled = currentTab != RevaTab.HOME) {
    viewModel.selectTab(RevaTab.HOME)
  }

  DisposableEffect(lifecycleOwner, activeWebView) {
    val observer = LifecycleEventObserver { _, event ->
      val webView = activeWebView ?: return@LifecycleEventObserver
      when (event) {
        Lifecycle.Event.ON_RESUME -> webView.onResume()
        Lifecycle.Event.ON_PAUSE -> webView.onPause()
        else -> Unit
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose {
      lifecycleOwner.lifecycle.removeObserver(observer)
    }
  }

  val sharedLocalWebView = remember {
    movableContentOf { expanded: Boolean, visible: Boolean ->
      val heightDp = if (!visible) 0.dp else if (expanded) 300.dp else 200.dp
      Surface(
        modifier = if (visible) {
          Modifier
            .fillMaxWidth()
            .height(heightDp)
            .testTag("webview_container")
        } else {
          Modifier.size(0.dp)
        },
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = if (visible) BorderStroke(1.dp, MaterialTheme.colorScheme.outline) else null,
      ) {
        AndroidView(
          modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(16.dp)),
          factory = { context ->
            val webView = WebView(context)
            val assetLoader = IsolatedWebViewConfigurator.createLocalAssetLoader(context)
            val client =
              RevaWebViewClient(
                assetLoader = assetLoader,
                isAllowedNavigationUrl = UrlAllowlist::isAllowedNavigation,
                isAllowedResourceUrl = UrlAllowlist::isAllowedResource,
                onPageLoadStarted = { _, url -> viewModel.onPageLoadStarted(url) },
                onPageLoadFinished = { _, url -> viewModel.onPageLoadFinished(url) },
                onMainFrameLoadError = { _, desc -> viewModel.onMainFrameLoadError(desc) },
                onBlockedNavigation = { _, blockedUrl ->
                  viewModel.onUnexpectedNavigation(blockedUrl)
                },
                onRendererFailure = { viewModel.onRendererFailure() },
              )
            IsolatedWebViewConfigurator.configure(webView, client, webDebuggingEnabled = false)
            activeWebView = webView
            viewModel.bindWebViewBridge(
              loadUrl = { targetUrl -> webView.loadUrl(targetUrl) },
              evaluateJavascript = { script, callback ->
                webView.evaluateJavascript(script, callback)
              },
              stopLoading = { webView.stopLoading() },
              currentUrl = { webView.url },
            )
            webView
          },
          update = { webView ->
            if (activeWebView !== webView) {
              activeWebView = webView
            }
          },
          onRelease = { webView ->
            if (activeWebView === webView) {
              activeWebView = null
            }
            viewModel.unbindWebViewBridge()
            IsolatedWebViewConfigurator.destroy(webView)
          },
        )
      }
    }
  }

  val activePending = pendingApproval
  if (activePending != null) {
    ApprovalBottomSheet(
      pending = activePending,
      onAllowOnce = {
        viewModel.onApprovePending(activePending.requestId, activePending.payloadHash)
      },
      onDeny = { viewModel.onDenyPending(activePending.requestId) },
    )
  }

  BoxWithConstraints(modifier = modifier.fillMaxSize()) {
    val useRail = maxWidth >= 600.dp

    Scaffold(
      modifier = Modifier.fillMaxSize(),
      contentWindowInsets = WindowInsets.safeDrawing,
      containerColor = MaterialTheme.colorScheme.background,
      snackbarHost = { SnackbarHost(snackbarHostState) },
      topBar = {
        TopAppBar(
          title = {
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Text(
                text = stringResource(R.string.top_bar_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.testTag("top_bar_title"),
              )
              Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
              ) {
                val modeLabel = if (BuildConfig.CONNECTED_MODE) {
                  stringResource(R.string.badge_connected)
                } else {
                  stringResource(R.string.badge_offline)
                }
                Text(
                  text = modeLabel,
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier
                    .padding(horizontal = 8.dp, vertical = 3.dp)
                    .testTag("poc_label"),
                )
              }
            }
          },
          actions = {
            ExecutionStatusBadge(
              status = executionState.status,
              modifier = Modifier.padding(end = 16.dp),
            )
          },
          colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            titleContentColor = MaterialTheme.colorScheme.onBackground,
          ),
        )
      },
      bottomBar = {
        if (!useRail) {
          RevaBottomNavigation(
            currentTab = currentTab,
            onSelectTab = viewModel::selectTab,
          )
        }
      },
    ) { innerPadding ->
      Row(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding),
      ) {
        if (useRail) {
          RevaSideRail(
            currentTab = currentTab,
            onSelectTab = viewModel::selectTab,
          )
        }

        Box(
          modifier = Modifier
            .weight(1f)
            .fillMaxHeight(),
          contentAlignment = Alignment.TopCenter,
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .widthIn(max = 600.dp)
              .verticalScroll(rememberScrollState())
              .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
          ) {
            if (currentTab != RevaTab.HOME && currentTab != RevaTab.AUTOMATION) {
              sharedLocalWebView(false, false)
            }

            when (currentTab) {
              RevaTab.HOME -> {
                Button(onClick = { viewModel.selectTab(RevaTab.AUTOMATION) }, modifier = Modifier.fillMaxWidth()) { Text("Use with ChatGPT") }
                DiagnosticHomeContent(
                  executionState = executionState,
                  webViewExpanded = webViewExpanded,
                  onToggleExpand = { webViewExpanded = !webViewExpanded },
                  onRunTest = { viewModel.onRunTestClicked() },
                  webViewSlot = { sharedLocalWebView(webViewExpanded, true) },
                )
              }
              RevaTab.AUTOMATION -> {
                PersonalTasksPanel(
                  busy = engineBusy,
                  saved = savedWorkflows,
                  onStage = viewModel::stageTemplate,
                  onSave = viewModel::saveWorkflow,
                  onRemove = viewModel::removeWorkflow,
                )
                ChatCommandPanel(
                  busy = engineBusy,
                  result = chatResult,
                  error = chatError,
                  draft = chatDraft,
                  progress = planProgress,
                  onDraftChange = viewModel::updateChatDraft,
                  onImport = viewModel::importChatDraft,
                  onExecute = viewModel::executeChatCommand,
                  onStop = viewModel::stopChatCommand,
                  onClear = viewModel::clearChatResult,
                )
                AutomationScreen(
                  localTarget = localTarget,
                  fixtureInputText = fixtureInputText,
                  selectedReadField = selectedReadField,
                  isBusy = engineBusy,
                  connectedFlavorSupported = BuildConfig.CONNECTED_MODE,
                  lastResult = lastAutomationResult,
                  webViewContent = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                      Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                      ) {
                        Text(
                          text = stringResource(R.string.webview_section_label),
                          style = MaterialTheme.typography.titleMedium,
                          color = MaterialTheme.colorScheme.onBackground,
                        )
                        IconButton(
                          onClick = { webViewExpanded = !webViewExpanded },
                          modifier = Modifier.size(48.dp),
                        ) {
                          Icon(
                            imageVector = if (webViewExpanded) {
                              Icons.Filled.UnfoldLess
                            } else {
                              Icons.Filled.UnfoldMore
                            },
                            contentDescription = if (webViewExpanded) {
                              "Collapse WebView"
                            } else {
                              "Expand WebView"
                            },
                          )
                        }
                      }
                      sharedLocalWebView(webViewExpanded, true)
                    }
                  },
                  onInputTextChanged = viewModel::updateFixtureInputText,
                  onSelectReadField = viewModel::selectReadField,
                  onOpenFixture = { viewModel.executeManualEngineAction(CommandAction.OPEN_FIXTURE) },
                  onReadFixture = { field ->
                    viewModel.executeManualEngineAction(
                      CommandAction.READ_FIXTURE,
                      CommandArgs.ReadFixture(field),
                    )
                  },
                  onClickFixture = { target ->
                    viewModel.executeManualEngineAction(
                      CommandAction.CLICK_FIXTURE,
                      CommandArgs.ClickFixture(target),
                    )
                  },
                  onFillFixture = { text ->
                    viewModel.executeManualEngineAction(
                      CommandAction.FILL_FIXTURE,
                      CommandArgs.FillFixture(text),
                    )
                  },
                  onOpenPublicDemo = {
                    viewModel.executeManualEngineAction(CommandAction.OPEN_PUBLIC_DEMO)
                  },
                )
              }
              RevaTab.CONNECTION -> {
                ConnectionScreen(
                  sessionState = sessionState,
                  connectionState = connectionState,
                  isPairing = isPairing,
                  pairingInlineError = pairingInlineError,
                  onToggleSession = viewModel::onToggleSession,
                  onPairRelay = viewModel::onPairRelay,
                  onToggleRemotePolling = viewModel::onToggleRemotePolling,
                  onStopAndRevoke = viewModel::onStopAndRevoke,
                )
              }
              RevaTab.ACTIVITY -> {
                ActivityScreen(
                  entries = activityEntries,
                  onExportRedactedJson = viewModel::exportRedactedHistoryJson,
                  onClearHistory = viewModel::onClearHistory,
                  onExportedMessage = { msg ->
                    uiScope.launch { snackbarHostState.showSnackbar(msg) }
                  },
                )
              }
              RevaTab.SETTINGS -> {
                SettingsScreen(
                  themePreference = themePreference,
                  onSelectTheme = viewModel::setThemePreference,
                )
              }
            }

            Spacer(modifier = Modifier.height(4.dp))
          }
        }
      }
    }
  }
}

@Composable
private fun DiagnosticHomeContent(
  executionState: ExecutionState,
  webViewExpanded: Boolean,
  onToggleExpand: () -> Unit,
  onRunTest: () -> Unit,
  webViewSlot: @Composable () -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = stringResource(R.string.webview_section_label),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onBackground,
      )
      IconButton(
        onClick = onToggleExpand,
        modifier = Modifier
          .size(48.dp)
          .testTag("toggle_webview_height_button"),
      ) {
        Icon(
          imageVector = if (webViewExpanded) Icons.Filled.UnfoldLess else Icons.Filled.UnfoldMore,
          contentDescription = if (webViewExpanded) "Collapse WebView" else "Expand WebView",
        )
      }
    }
    webViewSlot()
  }

  val isBusy =
    executionState is ExecutionState.Loading || executionState is ExecutionState.Running
  Button(
    onClick = onRunTest,
    enabled = !isBusy,
    shape = RoundedCornerShape(16.dp),
    colors = ButtonDefaults.buttonColors(
      containerColor = MaterialTheme.colorScheme.primary,
      contentColor = MaterialTheme.colorScheme.onPrimary,
    ),
    modifier = Modifier
      .fillMaxWidth()
      .heightIn(min = 52.dp)
      .testTag("run_test_button"),
  ) {
    Text(
      text = if (executionState is ExecutionState.Running) {
        stringResource(R.string.running_test_button)
      } else {
        stringResource(R.string.run_test_button)
      },
      style = MaterialTheme.typography.labelLarge,
    )
  }

  NativeResultCard(
    state = executionState,
    modifier = Modifier.fillMaxWidth(),
  )
}

@Composable
private fun RevaBottomNavigation(
  currentTab: RevaTab,
  onSelectTab: (RevaTab) -> Unit,
) {
  NavigationBar(
    containerColor = MaterialTheme.colorScheme.surface,
    windowInsets = WindowInsets.navigationBars,
  ) {
    val items = listOf(
      Triple(RevaTab.HOME, stringResource(R.string.nav_home), Icons.Filled.PlayArrow),
      Triple(RevaTab.AUTOMATION, stringResource(R.string.nav_automation), Icons.Filled.Build),
      Triple(RevaTab.CONNECTION, stringResource(R.string.nav_connection), Icons.Filled.Link),
      Triple(RevaTab.ACTIVITY, stringResource(R.string.nav_activity), Icons.Filled.History),
      Triple(RevaTab.SETTINGS, stringResource(R.string.nav_settings), Icons.Filled.Settings),
    )
    items.forEach { (tab, label, icon) ->
      NavigationBarItem(
        selected = currentTab == tab,
        onClick = { onSelectTab(tab) },
        icon = { Icon(icon, contentDescription = label) },
        label = { Text(label, maxLines = 1) },
        modifier = Modifier.testTag("nav_tab_${tab.route}"),
      )
    }
  }
}

@Composable
private fun RevaSideRail(
  currentTab: RevaTab,
  onSelectTab: (RevaTab) -> Unit,
) {
  NavigationRail(
    containerColor = MaterialTheme.colorScheme.surface,
  ) {
    val items = listOf(
      Triple(RevaTab.HOME, stringResource(R.string.nav_home), Icons.Filled.PlayArrow),
      Triple(RevaTab.AUTOMATION, stringResource(R.string.nav_automation), Icons.Filled.Build),
      Triple(RevaTab.CONNECTION, stringResource(R.string.nav_connection), Icons.Filled.Link),
      Triple(RevaTab.ACTIVITY, stringResource(R.string.nav_activity), Icons.Filled.History),
      Triple(RevaTab.SETTINGS, stringResource(R.string.nav_settings), Icons.Filled.Settings),
    )
    items.forEach { (tab, label, icon) ->
      NavigationRailItem(
        selected = currentTab == tab,
        onClick = { onSelectTab(tab) },
        icon = { Icon(icon, contentDescription = label) },
        label = { Text(label, maxLines = 1) },
        modifier = Modifier.testTag("nav_rail_${tab.route}"),
      )
    }
  }
}

@Composable
private fun ExecutionStatusBadge(
  status: ExecutionStatus,
  modifier: Modifier = Modifier,
) {
  val isDark = isSystemInDarkTheme()
  val (containerColor, contentColor, labelRes) =
    when (status) {
      ExecutionStatus.Loading ->
        Triple(
          MaterialTheme.colorScheme.surfaceVariant,
          MaterialTheme.colorScheme.onSurfaceVariant,
          R.string.status_loading,
        )
      ExecutionStatus.Ready ->
        Triple(
          if (isDark) StatusReadyBgDark else StatusReadyBgLight,
          if (isDark) StatusReadyFgDark else StatusReadyFgLight,
          R.string.status_ready,
        )
      ExecutionStatus.Running ->
        Triple(
          MaterialTheme.colorScheme.primaryContainer,
          MaterialTheme.colorScheme.onPrimaryContainer,
          R.string.status_running,
        )
      ExecutionStatus.Success ->
        Triple(
          if (isDark) StatusSuccessBgDark else StatusSuccessBgLight,
          if (isDark) StatusSuccessFgDark else StatusSuccessFgLight,
          R.string.status_success,
        )
      ExecutionStatus.Error ->
        Triple(
          MaterialTheme.colorScheme.errorContainer,
          MaterialTheme.colorScheme.onErrorContainer,
          R.string.status_error,
        )
    }

  Surface(
    modifier = modifier
      .semantics(mergeDescendants = true) {
        liveRegion = LiveRegionMode.Polite
      }
      .testTag("execution_status_indicator"),
    shape = RoundedCornerShape(50),
    color = containerColor,
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      if (status == ExecutionStatus.Loading || status == ExecutionStatus.Running) {
        CircularProgressIndicator(
          modifier = Modifier.size(10.dp),
          strokeWidth = 1.75.dp,
          color = contentColor,
        )
      } else {
        Box(
          modifier = Modifier
            .size(7.dp)
            .clip(CircleShape)
            .background(contentColor),
        )
      }
      Text(
        text = stringResource(labelRes),
        style = MaterialTheme.typography.labelMedium,
        color = contentColor,
      )
    }
  }
}

@Composable
private fun NativeResultCard(
  state: ExecutionState,
  modifier: Modifier = Modifier,
) {
  val isDark = isSystemInDarkTheme()
  val borderColor =
    when (state) {
      is ExecutionState.Error -> MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
      is ExecutionState.Success ->
        (if (isDark) StatusSuccessFgDark else StatusSuccessFgLight).copy(alpha = 0.4f)
      else -> MaterialTheme.colorScheme.outline
    }

  Surface(
    modifier = modifier.testTag("native_result_card"),
    shape = RoundedCornerShape(16.dp),
    color = MaterialTheme.colorScheme.surface,
    tonalElevation = 1.dp,
    border = BorderStroke(1.dp, borderColor),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text(
        text = stringResource(R.string.result_card_title),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )

      HorizontalDivider(color = MaterialTheme.colorScheme.outline)

      when (state) {
        is ExecutionState.Loading -> {
          Text(
            text = "Loading bundled local HTML asset…",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        is ExecutionState.Ready -> {
          Text(
            text = stringResource(R.string.result_placeholder_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        is ExecutionState.Running -> {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            CircularProgressIndicator(
              modifier = Modifier.size(16.dp),
              strokeWidth = 2.dp,
              color = MaterialTheme.colorScheme.primary,
            )
            Text(
              text = "Reloading page and extracting live DOM values…",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        is ExecutionState.Success -> {
          val successColor = if (isDark) StatusSuccessFgDark else StatusSuccessFgLight
          Text(
            text = stringResource(R.string.result_success_heading),
            style = MaterialTheme.typography.titleMedium,
            color = successColor,
            modifier = Modifier.testTag("result_success_heading"),
          )

          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
          ) {
            Column(
              modifier = Modifier.padding(14.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = stringResource(R.string.result_page_title_label),
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.padding(end = 12.dp),
                )
                Text(
                  text = state.pageTitle,
                  style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                  color = MaterialTheme.colorScheme.onSurface,
                  modifier = Modifier.testTag("result_page_title_value"),
                )
              }

              HorizontalDivider(color = MaterialTheme.colorScheme.outline)

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = stringResource(R.string.result_test_code_label),
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.padding(end = 12.dp),
                )
                Text(
                  text = state.testCode,
                  style = MaterialTheme.typography.titleMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp,
                  ),
                  color = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.testTag("result_test_code_value"),
                )
              }
            }
          }
        }
        is ExecutionState.Error -> {
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.errorContainer,
          ) {
            Text(
              text = state.message,
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onErrorContainer,
              modifier = Modifier
                .padding(14.dp)
                .testTag("result_error_message"),
            )
          }
        }
      }
    }
  }
}
