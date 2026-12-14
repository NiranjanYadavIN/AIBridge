package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.engine.SessionSnapshot
import com.example.transport.ConnectionStatus
import com.example.transport.ConnectionUiState

@Composable
fun ConnectionScreen(
  sessionState: SessionSnapshot,
  connectionState: ConnectionUiState,
  isPairing: Boolean,
  pairingInlineError: String?,
  onToggleSession: (Boolean) -> Unit,
  onPairRelay: (origin: String, secret: String) -> Unit,
  onToggleRemotePolling: (Boolean) -> Unit,
  onStopAndRevoke: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var originInput by remember(connectionState.relayOrigin) {
    mutableStateOf(connectionState.relayOrigin)
  }
  var secretInput by remember { mutableStateOf("") }
  var pendingConfirmOrigin by remember { mutableStateOf<String?>(null) }

  if (pendingConfirmOrigin != null) {
    AlertDialog(
      onDismissRequest = { pendingConfirmOrigin = null },
      title = { Text("Confirm relay origin") },
      text = {
        Text(
          "Pair RevaBridge with this HTTPS relay origin?\n\n${pendingConfirmOrigin}\n\nYour device credential will be encrypted using Android Keystore and scoped solely to this relay."
        )
      },
      confirmButton = {
        Button(
          onClick = {
            val confirmed = pendingConfirmOrigin.orEmpty()
            pendingConfirmOrigin = null
            onPairRelay(confirmed, secretInput)
            secretInput = ""
          },
          modifier = Modifier.testTag("confirm_pair_origin_button"),
        ) {
          Text("Pair device")
        }
      },
      dismissButton = {
        TextButton(onClick = { pendingConfirmOrigin = null }) {
          Text("Cancel")
        }
      },
    )
  }

  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    // Session Control Card (Local Controller + Relay)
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
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "External Session (15 min)",
              style = MaterialTheme.typography.titleMedium,
            )
            Text(
              text = if (sessionState.active) {
                val mins = sessionState.remainingSeconds / 60
                val secs = sessionState.remainingSeconds % 60
                "Active • expires in ${mins}m ${secs}s"
              } else {
                "Off by default. Required for Local Controller or Relay commands."
              },
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Switch(
            checked = sessionState.active,
            onCheckedChange = onToggleSession,
            modifier = Modifier.testTag("session_toggle_switch"),
          )
        }

        if (sessionState.active) {
          OutlinedButton(
            onClick = { onToggleSession(false) },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(min = 48.dp)
              .testTag("stop_session_button"),
          ) {
            Icon(Icons.Filled.PowerSettingsNew, contentDescription = null)
            Text(" Stop session immediately")
          }
        }
      }
    }

    if (!connectionState.connectedFlavorSupported) {
      Surface(
        modifier = Modifier
          .fillMaxWidth()
          .testTag("offline_transport_notice"),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
      ) {
        Column(
          modifier = Modifier.padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              Icons.Filled.Lock,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
            )
            Text(
              text = "Offline Variant",
              style = MaterialTheme.typography.titleMedium,
            )
          }
          Text(
            text = "Remote relay transport is excluded from this offline build (no INTERNET permission in manifest). The signature-protected Local Controller test app remains fully usable while an External Session is enabled.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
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
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(
                Icons.Filled.Link,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
              )
              Text(
                text = "Relay Connection",
                style = MaterialTheme.typography.titleMedium,
              )
            }
            Surface(
              shape = RoundedCornerShape(50),
              color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
              Text(
                text = connectionState.status.label,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier
                  .padding(horizontal = 10.dp, vertical = 4.dp)
                  .testTag("relay_status_badge"),
              )
            }
          }

          if (connectionState.deviceId.isNotBlank()) {
            Text(
              text = "Device ID: ${connectionState.deviceId}",
              style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          if (connectionState.lastContactIso != null) {
            Text(
              text = "Last contact: ${connectionState.lastContactIso}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }

          HorizontalDivider(color = MaterialTheme.colorScheme.outline)

          OutlinedTextField(
            value = originInput,
            onValueChange = { originInput = it },
            label = { Text("Relay HTTPS Origin") },
            placeholder = { Text("https://relay.example.com") },
            singleLine = true,
            enabled = !isPairing,
            modifier = Modifier
              .fillMaxWidth()
              .testTag("relay_origin_input"),
          )

          OutlinedTextField(
            value = secretInput,
            onValueChange = { secretInput = it },
            label = { Text("One-time pairing secret") },
            singleLine = true,
            enabled = !isPairing,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("relay_secret_input"),
          )

          val inlineErr = pairingInlineError ?: connectionState.errorMessage
          if (!inlineErr.isNullOrBlank()) {
            Surface(
              modifier = Modifier.fillMaxWidth(),
              shape = RoundedCornerShape(10.dp),
              color = MaterialTheme.colorScheme.errorContainer,
            ) {
              Text(
                text = inlineErr,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier
                  .padding(10.dp)
                  .testTag("relay_inline_error"),
              )
            }
          }

          Button(
            onClick = { pendingConfirmOrigin = originInput.trim() },
            enabled = !isPairing && originInput.isNotBlank() && secretInput.isNotBlank(),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(min = 48.dp)
              .testTag("relay_connect_button"),
          ) {
            Text(if (isPairing) "Pairing…" else "Pair with relay")
          }

          HorizontalDivider(color = MaterialTheme.colorScheme.outline)

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Foreground Relay Polling",
                style = MaterialTheme.typography.labelLarge,
              )
              Text(
                text = if (connectionState.hasStoredCredentials) {
                  "Polls every ~2s only while app is in foreground."
                } else {
                  "Pair device first to enable polling."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = connectionState.pollingActive,
              enabled = connectionState.hasStoredCredentials,
              onCheckedChange = onToggleRemotePolling,
              modifier = Modifier.testTag("relay_polling_switch"),
            )
          }

          if (connectionState.hasStoredCredentials || connectionState.status == ConnectionStatus.EXPIRED) {
            OutlinedButton(
              onClick = onStopAndRevoke,
              shape = RoundedCornerShape(14.dp),
              colors = ButtonDefaults.outlinedButtonColors(
                contentColor = MaterialTheme.colorScheme.error,
              ),
              modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("stop_and_revoke_button"),
            ) {
              Text("Stop & revoke credentials")
            }
          }
        }
      }
    }
  }
}
