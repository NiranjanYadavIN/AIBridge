package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.engine.PendingApproval

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApprovalBottomSheet(
  pending: PendingApproval,
  onAllowOnce: () -> Unit,
  onDeny: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  ModalBottomSheet(
    onDismissRequest = onDeny,
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.surface,
  ) {
    ApprovalSheetContent(
      pending = pending,
      onAllowOnce = onAllowOnce,
      onDeny = onDeny,
      modifier = Modifier.padding(bottom = 16.dp),
    )
  }
}

@Composable
fun ApprovalSheetContent(
  pending: PendingApproval,
  onAllowOnce: () -> Unit,
  onDeny: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier
      .fillMaxWidth()
      .padding(horizontal = 20.dp, vertical = 16.dp)
      .testTag("approval_sheet"),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(
          imageVector = Icons.Filled.Security,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
        )
        Text(
          text = stringResource(R.string.approval_title),
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )
      }
      Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.errorContainer,
      ) {
        Text(
          text = "${pending.remainingSeconds}s",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onErrorContainer,
          modifier = Modifier
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag("approval_countdown"),
        )
      }
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outline)

    ApprovalDetailRow(label = "Source", value = pending.source.label)
    ApprovalDetailRow(label = "Origin", value = pending.sourceOrigin)
    ApprovalDetailRow(label = "Action", value = pending.action.wireName)
    ApprovalDetailRow(label = "Target", value = pending.targetSummary)
    ApprovalDetailRow(label = "Request ID", value = pending.requestId, monospace = true)

    if (pending.fillTextPreview != null) {
      Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
      ) {
        Column(
          modifier = Modifier.padding(12.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Text(
            text = "Text to enter (literal)",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text(
            text = pending.fillTextPreview,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.testTag("approval_fill_preview"),
          )
        }
      }
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      OutlinedButton(
        onClick = onDeny,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
          .weight(1f)
          .heightIn(min = 48.dp)
          .testTag("approval_deny_button"),
      ) {
        Text(stringResource(R.string.approval_deny))
      }

      Button(
        onClick = onAllowOnce,
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
          containerColor = MaterialTheme.colorScheme.primary,
          contentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        modifier = Modifier
          .weight(1f)
          .heightIn(min = 48.dp)
          .testTag("approval_allow_button"),
      ) {
        Text(stringResource(R.string.approval_allow_once))
      }
    }
  }
}

@Composable
private fun ApprovalDetailRow(
  label: String,
  value: String,
  monospace: Boolean = false,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.Top,
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.padding(end = 12.dp),
    )
    Text(
      text = value,
      style = if (monospace) {
        MaterialTheme.typography.bodySmall.copy(
          fontFamily = FontFamily.Monospace,
          fontWeight = FontWeight.Medium,
        )
      } else {
        MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
      },
      color = MaterialTheme.colorScheme.onSurface,
    )
  }
}
