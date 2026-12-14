package com.example

import android.os.Bundle
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.engine.RevaBridgeRuntime
import com.example.ui.RevaBrowserScreen
import com.example.ui.theme.RevaBrowserTheme

class MainActivity : ComponentActivity() {
  private val runtime: RevaBridgeRuntime by lazy { RevaBridgeRuntime.get(applicationContext) }
  private val viewModel: RevaBrowserViewModel by viewModels {
    RevaBrowserViewModel.Factory(runtime)
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    if (savedInstanceState == null) receiveSharedCommand(intent)
    setContent {
      val themePreference by viewModel.themePreference.collectAsStateWithLifecycle()
      RevaBrowserTheme(themePreference = themePreference) {
        RevaBrowserScreen(viewModel = viewModel)
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    receiveSharedCommand(intent)
  }

  private fun receiveSharedCommand(incoming: Intent?) {
    if (incoming?.action != Intent.ACTION_SEND || incoming.type != "text/plain") return
    // A share sender is not authenticated. Stage only; never execute an intent.
    val raw = runCatching { incoming.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() }.getOrNull()
    viewModel.importChatDraft(raw)
    // Do not retain external payloads in the activity's current intent.
    setIntent(Intent(this, MainActivity::class.java))
  }

  override fun onResume() {
    super.onResume()
    viewModel.onAppForegrounded()
  }

  override fun onPause() {
    super.onPause()
    viewModel.onAppBackgrounded()
  }
}
