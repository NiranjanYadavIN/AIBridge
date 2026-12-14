package com.example.ui

import android.webkit.WebView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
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
import com.example.R
import com.example.RevaBrowserViewModel
import com.example.browser.ExecutionState
import com.example.browser.ExecutionStatus
import com.example.browser.IsolatedWebViewConfigurator
import com.example.browser.RevaWebViewClient
import com.example.ui.theme.StatusReadyBgDark
import com.example.ui.theme.StatusReadyBgLight
import com.example.ui.theme.StatusReadyFgDark
import com.example.ui.theme.StatusReadyFgLight
import com.example.ui.theme.StatusSuccessBgDark
import com.example.ui.theme.StatusSuccessBgLight
import com.example.ui.theme.StatusSuccessFgDark
import com.example.ui.theme.StatusSuccessFgLight

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RevaBrowserScreen(
  viewModel: RevaBrowserViewModel,
  modifier: Modifier = Modifier,
) {
  val executionState by viewModel.executionState.collectAsStateWithLifecycle()
  val lifecycleOwner = LocalLifecycleOwner.current
  var activeWebView by remember { mutableStateOf<WebView?>(null) }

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

  Scaffold(
    modifier = modifier.fillMaxSize(),
    contentWindowInsets = WindowInsets.safeDrawing,
    containerColor = MaterialTheme.colorScheme.background,
    topBar = {
      TopAppBar(
        title = {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Text(
              text = stringResource(R.string.top_bar_title),
              style = MaterialTheme.typography.titleLarge,
              modifier = Modifier.testTag("top_bar_title"),
            )
            Surface(
              shape = RoundedCornerShape(8.dp),
              color = MaterialTheme.colorScheme.surfaceVariant,
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
              Text(
                text = stringResource(R.string.poc_badge_label),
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
  ) { innerPadding ->
    Box(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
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
        // Section 1: Compact Embedded WebView Container
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            text = stringResource(R.string.webview_section_label),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Surface(
            modifier = Modifier
              .fillMaxWidth()
              .height(200.dp)
              .testTag("webview_container"),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          ) {
            AndroidView(
              modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(16.dp)),
              factory = { context ->
                val webView = WebView(context)
                val client =
                  RevaWebViewClient(
                    onPageLoadStarted = { url -> viewModel.onPageLoadStarted(url) },
                    onPageLoadFinished = { _, url -> viewModel.onPageLoadFinished(url) },
                    onMainFrameLoadError = { desc -> viewModel.onMainFrameLoadError(desc) },
                    onBlockedNavigation = { blockedUrl ->
                      viewModel.onUnexpectedNavigation(blockedUrl)
                    },
                    onRendererFailure = { viewModel.onRendererFailure() },
                  )
                IsolatedWebViewConfigurator.configure(webView, client)
                activeWebView = webView
                viewModel.bindWebViewBridge(
                  loadUrl = { targetUrl -> webView.loadUrl(targetUrl) },
                  evaluateJavascript = { script, callback ->
                    webView.evaluateJavascript(script, callback)
                  },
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

        // Section 2: Prominent Run Test Action
        val isBusy =
          executionState is ExecutionState.Loading || executionState is ExecutionState.Running
        Button(
          onClick = { viewModel.onRunTestClicked() },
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

        // Section 3: Native Compose Result Card
        NativeResultCard(
          state = executionState,
          modifier = Modifier.fillMaxWidth(),
        )

        Spacer(modifier = Modifier.height(4.dp))
      }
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
      .semantics(mergeDescendants = true) {}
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
      is ExecutionState.Error -> MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
      is ExecutionState.Success ->
        (if (isDark) StatusSuccessFgDark else StatusSuccessFgLight).copy(alpha = 0.35f)
      else -> MaterialTheme.colorScheme.outlineVariant
    }

  Surface(
    modifier = modifier.testTag("native_result_card"),
    shape = RoundedCornerShape(16.dp),
    color = MaterialTheme.colorScheme.surfaceContainer,
    tonalElevation = 2.dp,
    border = BorderStroke(1.dp, borderColor),
  ) {
    Column(
      modifier = Modifier.padding(20.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text(
        text = stringResource(R.string.result_card_title),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )

      HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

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
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
                )
                Text(
                  text = state.pageTitle,
                  style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                  color = MaterialTheme.colorScheme.onSurface,
                  modifier = Modifier.testTag("result_page_title_value"),
                )
              }

              HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = stringResource(R.string.result_test_code_label),
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                  text = state.testCode,
                  style = MaterialTheme.typography.titleMedium.copy(
                    fontFamily = FontFamily.Monospace,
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
