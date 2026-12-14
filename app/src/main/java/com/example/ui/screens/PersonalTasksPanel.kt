package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import com.example.BuildConfig
import com.example.engine.PersonalTemplate
import com.example.engine.SavedPersonalWorkflow

@Composable
fun PersonalTasksPanel(
  busy: Boolean,
  saved: List<SavedPersonalWorkflow>,
  onStage: (PersonalTemplate) -> Unit,
  onSave: (PersonalTemplate) -> Unit,
  onRemove: (PersonalTemplate) -> Unit,
) {
  var expanded by rememberSaveable { mutableStateOf(false) }
  var showSaved by rememberSaveable { mutableStateOf(false) }
  Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text("On-device tasks", style = MaterialTheme.typography.titleLarge)
    Text("No account or AI key required. Choose a task to prepare its exact command plan.", style = MaterialTheme.typography.bodySmall)
    OutlinedButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
      Text(if (expanded) "Hide task templates" else "Task templates")
    }
    if (expanded) {
      PersonalTemplate.entries.filter { it != PersonalTemplate.PUBLIC_READ || BuildConfig.CONNECTED_MODE }.forEach { template ->
        Text(template.label, style = MaterialTheme.typography.titleMedium)
        Text(template.description, style = MaterialTheme.typography.bodySmall)
        Button(onClick = { onStage(template); expanded = false }, enabled = !busy,
          modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("template_${template.name}")) { Text("Prepare task") }
        if (template.readOnly && saved.none { it.template == template }) {
          OutlinedButton(onClick = { onSave(template) }, enabled = !busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Save read-only workflow") }
        }
      }
    }
    OutlinedButton(onClick = { showSaved = !showSaved }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
      Text(if (showSaved) "Hide saved workflows" else "Saved workflows (${saved.size})")
    }
    if (showSaved) {
      if (saved.isEmpty()) Text("Save a read-only template to reuse it.", style = MaterialTheme.typography.bodySmall)
      saved.forEach { workflow ->
        Text(workflow.template.label, style = MaterialTheme.typography.titleMedium)
        workflow.comparison?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        workflow.lastAt?.let { Text("Last successful observation: $it", style = MaterialTheme.typography.bodySmall) }
        Button(onClick = { onStage(workflow.template); showSaved = false },
          enabled = !busy && (workflow.template != PersonalTemplate.PUBLIC_READ || BuildConfig.CONNECTED_MODE),
          modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Prepare new run") }
        OutlinedButton(onClick = { onRemove(workflow.template) }, enabled = !busy,
          modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Remove saved workflow") }
      }
      Text("Saved on this device. Runs only when you start and approve; no scheduling.", style = MaterialTheme.typography.bodySmall)
    }
  }
}
