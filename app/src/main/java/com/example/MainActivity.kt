package com.example

import android.os.Bundle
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
    setContent {
      val themePreference by viewModel.themePreference.collectAsStateWithLifecycle()
      RevaBrowserTheme(themePreference = themePreference) {
        RevaBrowserScreen(viewModel = viewModel)
      }
    }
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
