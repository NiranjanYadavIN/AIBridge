package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.example.ui.RevaBrowserScreen
import com.example.ui.theme.RevaBrowserTheme

class MainActivity : ComponentActivity() {
  private val viewModel: RevaBrowserViewModel by viewModels()

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      RevaBrowserTheme {
        RevaBrowserScreen(viewModel = viewModel)
      }
    }
  }
}
