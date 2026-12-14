package com.revamine.revabridge.controller

import android.content.ActivityNotFoundException
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import org.json.JSONObject

private val ControllerLightColors = lightColorScheme(
  primary = Color(0xFF2347A8),
  onPrimary = Color(0xFFFFFFFF),
  background = Color(0xFFF7F8FA),
  onBackground = Color(0xFF182230),
  surface = Color(0xFFFFFFFF),
  onSurface = Color(0xFF182230),
  onSurfaceVariant = Color(0xFF536171),
  outline = Color(0xFFCDD4DE),
  error = Color(0xFFB3261E),
)

class ControllerActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      MaterialTheme(colorScheme = ControllerLightColors) {
        ControllerScreen()
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ControllerScreen() {
  var lastRequestId by remember { mutableStateOf("") }
  var lastRequestJson by remember { mutableStateOf("") }
  var lastResponseJson by remember { mutableStateOf("") }
  var lastSummary by remember { mutableStateOf("No command dispatched yet.") }
  var lastStatus by remember { mutableStateOf("Idle") }
  var requestIdMatch by remember { mutableStateOf<Boolean?>(null) }
  var launchError by remember { mutableStateOf<String?>(null) }
  var selectedField by remember { mutableStateOf("counter") }
  var fillInput by remember { mutableStateOf("Hello from local controller") }

  val launcher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.StartActivityForResult()
  ) { activityResult ->
    val raw = activityResult.data?.getStringExtra(ControllerProtocol.EXTRA_RESPONSE_JSON)
    val parsed = ControllerProtocol.extractResponseSummary(lastRequestId, raw)
    lastStatus = parsed.status
    lastSummary = parsed.summary
    lastResponseJson = parsed.prettyJson
    requestIdMatch = parsed.requestIdMatches
  }

  fun dispatch(action: String, args: JSONObject = JSONObject()) {
    launchError = null
    val (reqId, json) = ControllerProtocol.buildRequestJson(action, args)
    lastRequestId = reqId
    lastRequestJson = json
    lastResponseJson = ""
    lastStatus = "Awaiting RevaBridge"
    lastSummary = "Waiting for owner approval on RevaBridge…"
    requestIdMatch = null

    try {
      launcher.launch(ControllerProtocol.buildCommandIntent(json))
    } catch (_: ActivityNotFoundException) {
      lastStatus = "Unavailable"
      launchError =
        "RevaBridge debug build (${ControllerProtocol.TARGET_PACKAGE}) is not installed on this device."
    } catch (_: SecurityException) {
      lastStatus = "Denied by OS"
      launchError =
        "Signature permission denied: controller and RevaBridge must share the same debug signing key."
    } catch (e: Exception) {
      lastStatus = "Launch Failed"
      launchError = e.message ?: "Failed to launch RevaBridge command Activity."
    }
  }

  Scaffold(
    modifier = Modifier.fillMaxSize(),
    contentWindowInsets = WindowInsets.safeDrawing,
    containerColor = MaterialTheme.colorScheme.background,
    topBar = {
      TopAppBar(
        title = {
          Text(
            text = "RevaBridge Local Controller",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.testTag("controller_title"),
          )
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
          .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        Surface(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(16.dp),
          color = MaterialTheme.colorScheme.surface,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
          Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Text(
              text = "Offline IPC Setup",
              style = MaterialTheme.typography.titleMedium,
            )
            Text(
              text = "1. Open RevaBridge -> Connection and turn External Session ON.\n2. Tap an action below to send an explicit Intent.\n3. Tap Allow once on RevaBridge to return the live DOM result.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }

        Surface(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(16.dp),
          color = MaterialTheme.colorScheme.surface,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
          Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Text(
              text = "Actions",
              style = MaterialTheme.typography.titleMedium,
            )

            Button(
              onClick = { dispatch("RUN_TEST") },
              shape = RoundedCornerShape(14.dp),
              colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
              ),
              modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .testTag("ctrl_run_test_button"),
            ) {
              Text("RUN_TEST")
            }

            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              OutlinedButton(
                onClick = { dispatch("OPEN_FIXTURE") },
                modifier = Modifier
                  .heightIn(min = 48.dp)
                  .testTag("ctrl_open_fixture_button"),
              ) { Text("Open fixture") }

              OutlinedButton(
                onClick = {
                  dispatch("CLICK_FIXTURE", JSONObject().put("target", "increment"))
                },
                modifier = Modifier
                  .heightIn(min = 48.dp)
                  .testTag("ctrl_increment_button"),
              ) { Text("Increment") }

              OutlinedButton(
                onClick = {
                  dispatch("CLICK_FIXTURE", JSONObject().put("target", "reset"))
                },
                modifier = Modifier
                  .heightIn(min = 48.dp)
                  .testTag("ctrl_reset_button"),
              ) { Text("Reset") }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline)

            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              listOf("heading", "message", "counter", "input").forEach { field ->
                FilterChip(
                  selected = selectedField == field,
                  onClick = { selectedField = field },
                  label = { Text(field) },
                  modifier = Modifier.heightIn(min = 48.dp),
                )
              }
              OutlinedButton(
                onClick = {
                  dispatch("READ_FIXTURE", JSONObject().put("field", selectedField))
                },
                modifier = Modifier
                  .heightIn(min = 48.dp)
                  .testTag("ctrl_read_button"),
              ) { Text("Read") }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline)

            OutlinedTextField(
              value = fillInput,
              onValueChange = { if (it.codePointCount(0, it.length) <= 120) fillInput = it },
              label = { Text("Fill text (${fillInput.codePointCount(0, fillInput.length)}/120)") },
              singleLine = true,
              modifier = Modifier
                .fillMaxWidth()
                .testTag("ctrl_fill_input"),
            )
            OutlinedButton(
              onClick = {
                dispatch("FILL_FIXTURE", JSONObject().put("text", fillInput))
              },
              modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("ctrl_fill_button"),
            ) { Text("Fill fixture") }
          }
        }

        if (launchError != null) {
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.errorContainer,
          ) {
            Text(
              text = launchError!!,
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onErrorContainer,
              modifier = Modifier
                .padding(14.dp)
                .testTag("ctrl_launch_error"),
            )
          }
        }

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
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = "Status: $lastStatus",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.testTag("ctrl_status"),
              )
              if (requestIdMatch != null) {
                Text(
                  text = if (requestIdMatch == true) "ID Match" else "ID Mismatch",
                  style = MaterialTheme.typography.labelMedium,
                  color = if (requestIdMatch == true) {
                    MaterialTheme.colorScheme.primary
                  } else {
                    MaterialTheme.colorScheme.error
                  },
                )
              }
            }
            Text(
              text = lastSummary,
              style = MaterialTheme.typography.bodyMedium,
              modifier = Modifier.testTag("ctrl_summary"),
            )
            if (lastRequestJson.isNotEmpty()) {
              Text("Request JSON", style = MaterialTheme.typography.labelMedium)
              Text(
                text = lastRequestJson,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.testTag("ctrl_request_json"),
              )
            }
            if (lastResponseJson.isNotEmpty()) {
              Text("Response JSON", style = MaterialTheme.typography.labelMedium)
              Text(
                text = lastResponseJson,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.testTag("ctrl_response_json"),
              )
            }
          }
        }
      }
    }
  }
}
