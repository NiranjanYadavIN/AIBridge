package com.example.engine

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SavedPersonalWorkflow(val template: PersonalTemplate, val lastAt: String? = null, val comparison: String? = null)

/** Stores only built-in read-only template IDs and bounded observations, never chat inputs or credentials. */
class PersonalWorkflowStore(context: Context) {
  private val prefs = context.applicationContext.getSharedPreferences("personal_workflows_v1", Context.MODE_PRIVATE)
  private val _saved = MutableStateFlow(load())
  val saved = _saved.asStateFlow()

  private fun load(): List<SavedPersonalWorkflow> = PersonalTemplate.entries.filter {
    it.readOnly && prefs.getBoolean("saved_${it.name}", false)
  }.map {
    SavedPersonalWorkflow(it, prefs.getString("at_${it.name}", null), prefs.getString("comparison_${it.name}", null))
  }

  fun save(template: PersonalTemplate) {
    if (!template.readOnly) return
    prefs.edit().putBoolean("saved_${template.name}", true).apply()
    _saved.value = load()
  }

  fun remove(template: PersonalTemplate) {
    prefs.edit().remove("saved_${template.name}").remove("value_${template.name}")
      .remove("at_${template.name}").remove("comparison_${template.name}").apply()
    _saved.value = load()
  }

  fun record(template: PersonalTemplate, response: com.example.protocol.CommandResponse) {
    if (!template.readOnly || !prefs.getBoolean("saved_${template.name}", false)) return
    val value = template.observedValue(response) ?: return
    val previous = prefs.getString("value_${template.name}", null)
    val comparison = if (previous == null) "First observation" else if (previous == value) "Unchanged" else "Changed"
    prefs.edit().putString("value_${template.name}", value).putString("at_${template.name}", response.finishedAt)
      .putString("comparison_${template.name}", comparison).apply()
    _saved.value = load()
  }
}
