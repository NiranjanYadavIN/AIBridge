package com.example.debug

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.flow.first
import com.example.BuildConfig
import com.example.engine.CoordinatorPhase
import com.example.engine.RevaBridgeRuntime
import com.example.protocol.CommandAction
import com.example.protocol.CommandError
import com.example.protocol.CommandResponse
import com.example.protocol.CommandSource
import com.example.protocol.CommandStatus
import com.example.protocol.CommandValidationResult
import com.example.protocol.CommandValidator
import com.example.protocol.ErrorCode
import com.example.ui.components.ApprovalSheetContent
import com.example.ui.theme.RevaBrowserTheme
import kotlinx.coroutines.launch

/**
 * Debug-only signature-protected Activity for the separate local test controller.
 * Validates the explicit action and protocol v1 request JSON, obtains owner
 * approval via the native ApprovalSheet, executes through the shared
 * ExecutionCoordinator, and returns the terminal JSON response.
 */
class DebugCommandActivity : ComponentActivity() {

  private lateinit var runtime: RevaBridgeRuntime
  private var finishedWithResult = false

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    runtime = RevaBridgeRuntime.get(applicationContext)

    if (!BuildConfig.DEBUG) {
      finishWithProtocolError(
        requestId = ZERO_UUID,
        action = CommandAction.RUN_TEST,
        code = ErrorCode.UNAUTHORIZED,
        message = "Debug controller ingress is disabled in non-debug builds.",
      )
      return
    }

    val intentAction = intent?.action
    if (intentAction != ACTION_EXECUTE_DEBUG_COMMAND) {
      finishWithProtocolError(
        requestId = ZERO_UUID,
        action = CommandAction.RUN_TEST,
        code = ErrorCode.INVALID_REQUEST,
        message = "Invalid or missing debug command intent action.",
      )
      return
    }

    val callerPackage = callingActivity?.packageName
    if (callerPackage.isNullOrBlank()) {
      finishWithProtocolError(
        requestId = ZERO_UUID,
        action = CommandAction.RUN_TEST,
        code = ErrorCode.UNAUTHORIZED,
        message = "Controller must launch DebugCommandActivity via startActivityForResult.",
      )
      return
    }

    val rawRequestJson = intent?.getStringExtra(EXTRA_REQUEST_JSON)
    val validation = CommandValidator.validateJson(
      rawJson = rawRequestJson,
      source = CommandSource.LOCAL_CONTROLLER,
      sourceOrigin = callerPackage,
    )

    if (validation is CommandValidationResult.Invalid) {
      finishWithProtocolError(
        requestId = validation.requestId ?: ZERO_UUID,
        action = validation.action ?: CommandAction.RUN_TEST,
        code = validation.code,
        message = validation.message,
      )
      return
    }

    val request = (validation as CommandValidationResult.Valid).request

    setContent {
      RevaBrowserTheme {
        DebugCommandScreen(
          runtime = runtime,
          request = request,
          callerPackage = callerPackage,
          onExecute = execute@{
            lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
            if (finishedWithResult) return@execute
            val response = runtime.coordinator.executeCommand(
              request = request,
              requiresForeground = true,
              scopeForCountdown = lifecycleScope,
            )
            finishWithResponse(response)
          },
          onCancel = {
            runtime.coordinator.denyPending(request.requestId)
          },
        )
      }
    }
  }

  override fun onResume() {
    super.onResume()
    if (::runtime.isInitialized) {
      runtime.coordinator.setForeground(true)
    }
  }

  override fun onPause() {
    super.onPause()
    if (::runtime.isInitialized) {
      runtime.coordinator.setForeground(false)
    }
  }

  override fun onDestroy() {
    super.onDestroy()
    if (::runtime.isInitialized) {
      runtime.releaseControllerWebViewFromScreen()
    }
  }

  private fun finishWithResponse(response: CommandResponse) {
    if (finishedWithResult) return
    finishedWithResult = true
    val data = Intent().putExtra(EXTRA_RESPONSE_JSON, response.toJsonString())
    setResult(Activity.RESULT_OK, data)
    finish()
  }

  private fun finishWithProtocolError(
    requestId: String,
    action: CommandAction,
    code: ErrorCode,
    message: String,
  ) {
    val now = runtime.clock.isoUtcNow()
    val resp = CommandResponse(
      requestId = requestId,
      action = action,
      status = CommandStatus.FAILED,
      startedAt = now,
      finishedAt = now,
      durationMs = 0L,
      result = null,
      error = CommandError(code, message),
    )
    finishedWithResult = true
    setResult(Activity.RESULT_CANCELED, Intent().putExtra(EXTRA_RESPONSE_JSON, resp.toJsonString()))
    finish()
  }

  companion object {
    const val ACTION_EXECUTE_DEBUG_COMMAND =
      "com.revamine.revabrowser.poc.action.EXECUTE_DEBUG_COMMAND"
    const val EXTRA_REQUEST_JSON = "request_json"
    const val EXTRA_RESPONSE_JSON = "response_json"
    private const val ZERO_UUID = "00000000-0000-0000-0000-000000000000"
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DebugCommandScreen(
  runtime: RevaBridgeRuntime,
  request: com.example.protocol.CommandRequest,
  callerPackage: String,
  onExecute: suspend () -> Unit,
  onCancel: () -> Unit,
) {
  val pendingApproval by runtime.coordinator.pendingApproval.collectAsStateWithLifecycle()
  val phase by runtime.coordinator.phase.collectAsStateWithLifecycle()
  var sessionActive by remember { mutableStateOf(runtime.sessionManager.refreshAndCheckActive()) }

  BackHandler {
    onCancel()
  }

  val controllerPair = remember(sessionActive) {
    if (sessionActive) runtime.acquireControllerWebView() else null
  }

  DisposableEffect(Unit) {
    onDispose {
      runtime.releaseControllerWebViewFromScreen()
    }
  }

  LaunchedEffect(request.requestId) {
    sessionActive = runtime.sessionManager.refreshAndCheckActive()
    onExecute()
  }

  Scaffold(
    modifier = Modifier.fillMaxSize(),
    contentWindowInsets = WindowInsets.safeDrawing,
    containerColor = MaterialTheme.colorScheme.background,
    topBar = {
      TopAppBar(
        title = {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(
              text = "AIBridge",
              style = MaterialTheme.typography.titleLarge,
            )
            Surface(
              shape = RoundedCornerShape(8.dp),
              color = MaterialTheme.colorScheme.surfaceVariant,
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
              Text(
                text = "Controller Request",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
              )
            }
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(
          containerColor = MaterialTheme.colorScheme.background,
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
          .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        if (controllerPair != null) {
          Surface(
            modifier = Modifier
              .fillMaxWidth()
              .height(190.dp)
              .testTag("debug_controller_webview"),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
          ) {
            AndroidView(
              modifier = Modifier.fillMaxSize(),
              factory = { ctx ->
                FrameLayout(ctx).apply {
                  val wv = controllerPair.first
                  (wv.parent as? android.view.ViewGroup)?.removeView(wv)
                  addView(
                    wv,
                    FrameLayout.LayoutParams(
                      FrameLayout.LayoutParams.MATCH_PARENT,
                      FrameLayout.LayoutParams.MATCH_PARENT,
                    ),
                  )
                }
              },
              onRelease = { container ->
                container.removeAllViews()
              },
            )
          }
        }

        val currentPending = pendingApproval
        if (currentPending != null) {
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
          ) {
            ApprovalSheetContent(
              pending = currentPending,
              onAllowOnce = {
                runtime.coordinator.approvePending(
                  currentPending.requestId,
                  currentPending.payloadHash,
                )
              },
              onDeny = {
                runtime.coordinator.denyPending(currentPending.requestId)
              },
            )
          }
        } else {
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
          ) {
            Column(
              modifier = Modifier.padding(16.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Text(
                text = if (phase == CoordinatorPhase.RUNNING) {
                  "Executing ${request.action.wireName}…"
                } else {
                  "Processing request from $callerPackage"
                },
                style = MaterialTheme.typography.titleMedium,
              )
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
              ) {
                CircularProgressIndicator(strokeWidth = 2.dp)
                Text(
                  text = "Request ID: ${request.requestId}",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Spacer(modifier = Modifier.height(4.dp))
              OutlinedButton(
                onClick = { onCancel() },
                modifier = Modifier
                  .fillMaxWidth()
                  .heightIn(min = 48.dp),
              ) {
                Text("Cancel")
              }
            }
          }
        }
      }
    }
  }
}
