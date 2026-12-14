package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.example.engine.AutomationResultSnapshot
import com.example.engine.LocalPageTarget
import com.example.protocol.CommandAction
import com.example.protocol.CommandArgs
import com.example.protocol.CommandStatus
import com.example.protocol.CommandValidator
import com.example.protocol.FixtureField
import com.example.protocol.FixtureTarget

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AutomationScreen(
  localTarget: LocalPageTarget,
  fixtureInputText: String,
  selectedReadField: FixtureField,
  isBusy: Boolean,
  connectedFlavorSupported: Boolean,
  lastResult: AutomationResultSnapshot?,
  webViewContent: @Composable () -> Unit,
  onInputTextChanged: (String) -> Unit,
  onSelectReadField: (FixtureField) -> Unit,
  onOpenFixture: () -> Unit,
  onReadFixture: (FixtureField) -> Unit,
  onClickFixture: (FixtureTarget) -> Unit,
  onFillFixture: (String) -> Unit,
  onOpenPublicDemo: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var showPublicDemoConfirm by remember { mutableStateOf(false) }

  if (showPublicDemoConfirm) {
    AlertDialog(
      onDismissRequest = { showPublicDemoConfirm = false },
      title = { Text("Open read-only public demo?") },
      text = {
        Text(
          "AIBridge will open a separate, short-lived WebView strictly to https://example.com/ and extract the document title and a heading, or a paragraph if no heading is present. No writes or third-party resources are allowed."
        )
      },
      confirmButton = {
        Button(
          onClick = {
            showPublicDemoConfirm = false
            onOpenPublicDemo()
          },
          modifier = Modifier.testTag("confirm_public_demo_button"),
        ) {
          Text("Open https://example.com/")
        }
      },
      dismissButton = {
        TextButton(onClick = { showPublicDemoConfirm = false }) {
          Text("Cancel")
        }
      },
    )
  }

  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = "Automation Fixture",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onBackground,
      )
      Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
      ) {
        val targetLabel = when (localTarget) {
          LocalPageTarget.TEST_PAGE -> "test.html"
          LocalPageTarget.AUTOMATION_FIXTURE -> "automation_fixture.html"
          LocalPageTarget.NONE -> "Not loaded"
        }
        Text(
          text = targetLabel,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .testTag("automation_target_badge"),
        )
      }
    }

    webViewContent()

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
          text = "Fixture Controls",
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )

        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Button(
            onClick = onOpenFixture,
            enabled = !isBusy,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
              .heightIn(min = 48.dp)
              .testTag("open_fixture_button"),
          ) {
            Icon(Icons.Filled.OpenInBrowser, contentDescription = null)
            Text(" Open fixture", style = MaterialTheme.typography.labelLarge)
          }

          OutlinedButton(
            onClick = { onClickFixture(FixtureTarget.INCREMENT) },
            enabled = !isBusy,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
              .heightIn(min = 48.dp)
              .testTag("increment_fixture_button"),
          ) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Text(" Increment")
          }

          OutlinedButton(
            onClick = { onClickFixture(FixtureTarget.RESET) },
            enabled = !isBusy,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
              .heightIn(min = 48.dp)
              .testTag("reset_fixture_button"),
          ) {
            Icon(Icons.Filled.Refresh, contentDescription = null)
            Text(" Reset")
          }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        Text(
          text = "Read mapped field",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          FixtureField.entries.forEach { field ->
            FilterChip(
              selected = selectedReadField == field,
              onClick = { onSelectReadField(field) },
              label = { Text(field.wireName) },
              modifier = Modifier.heightIn(min = 48.dp),
            )
          }
          OutlinedButton(
            onClick = { onReadFixture(selectedReadField) },
            enabled = !isBusy,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
              .heightIn(min = 48.dp)
              .testTag("read_fixture_button"),
          ) {
            Icon(Icons.Filled.Visibility, contentDescription = null)
            Text(" Read")
          }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        val charCount = fixtureInputText.codePointCount(0, fixtureInputText.length)
        OutlinedTextField(
          value = fixtureInputText,
          onValueChange = onInputTextChanged,
          label = { Text("Fill fixture input ($charCount/${CommandValidator.MAX_FILL_CODE_POINTS})") },
          singleLine = true,
          modifier = Modifier
            .fillMaxWidth()
            .testTag("fill_fixture_input"),
        )
        Button(
          onClick = { onFillFixture(fixtureInputText) },
          enabled = !isBusy,
          shape = RoundedCornerShape(12.dp),
          colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
          ),
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag("fill_fixture_button"),
        ) {
          Icon(Icons.Filled.Edit, contentDescription = null)
          Text(" Fill input")
        }
      }
    }

    if (connectedFlavorSupported) {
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
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              Icons.Filled.Public,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
            )
            Text(
              text = "Public Demo (Read-only)",
              style = MaterialTheme.typography.titleMedium,
            )
          }
          Text(
            text = "Fixed origin: https://example.com/ (separate isolated WebView, no writes).",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          OutlinedButton(
            onClick = { showPublicDemoConfirm = true },
            enabled = !isBusy,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(min = 48.dp)
              .testTag("open_public_demo_button"),
          ) {
            Text("Open https://example.com/")
          }
        }
      }
    }

    Surface(
      modifier = Modifier
        .fillMaxWidth()
        .testTag("automation_result_card"),
      shape = RoundedCornerShape(16.dp),
      color = MaterialTheme.colorScheme.surface,
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
      Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          text = "Last Automation Result",
          style = MaterialTheme.typography.titleMedium,
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        if (lastResult == null) {
          Text(
            text = "Open the bundled fixture to inspect live DOM controls and extraction results.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        } else {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "${lastResult.action.wireName} • ${lastResult.status.wireName}",
              style = MaterialTheme.typography.labelLarge,
              color = if (lastResult.status == CommandStatus.SUCCEEDED) {
                MaterialTheme.colorScheme.primary
              } else {
                MaterialTheme.colorScheme.error
              },
            )
            Surface(
              shape = RoundedCornerShape(8.dp),
              color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
              Text(
                text = lastResult.source.label,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
              )
            }
          }
          Text(
            text = lastResult.summary,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag("automation_result_summary"),
          )
          Text(
            text = "Request: ${lastResult.requestId} • ${lastResult.timestampIso} (${lastResult.durationMs}ms)",
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}
